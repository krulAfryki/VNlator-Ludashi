#!/usr/bin/env python3
"""Print, count and validate the device testing queue in docs/test-queue.json.

Stdlib only, no network. Usage:
  python3 tools/agent/test_queue.py check [queue.json]
  python3 tools/agent/test_queue.py summary [queue.json]
  python3 tools/agent/test_queue.py batch <id> [queue.json]
  python3 tools/agent/test_queue.py list [queue.json]
  python3 tools/agent/test_queue.py check --tested <tested.json> [queue.json]
"""
import json
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_JSON = ROOT / "docs" / "test-queue.json"
REQUIRED = ("title", "vndb", "engine", "priority", "why", "watch", "source")
PRIORITIES = ("P1", "P2", "P3")


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def _norm(s):
    return " ".join(s.casefold().split())


def all_games(data):
    for batch in data.get("batches", []):
        for game in batch.get("games", []):
            yield batch, game


def check(data, tested=None):
    """Return a list of error strings (empty means valid)."""
    errors = []
    if not isinstance(data, dict):
        return ["top level must be an object"]
    if data.get("schema") != 1:
        errors.append("schema must be 1")
    if not isinstance(data.get("generated"), str) or not data.get("generated"):
        errors.append("generated must be a date string")
    batches = data.get("batches")
    if not isinstance(batches, list) or not batches:
        return errors + ["batches must be a non-empty list"]

    ids = set()
    titles = set()
    vndbs = set()
    total = 0
    for bi, batch in enumerate(batches):
        if not isinstance(batch, dict):
            errors.append(f"batch[{bi}] is not an object")
            continue
        bid = batch.get("id")
        if not isinstance(bid, int) or isinstance(bid, bool):
            errors.append(f"batch[{bi}].id must be an integer")
        elif bid in ids:
            errors.append(f"duplicate batch id {bid}")
        else:
            ids.add(bid)
        if not isinstance(batch.get("theme"), str) or not batch["theme"].strip():
            errors.append(f"batch[{bid}] theme must be a non-empty string")
        games = batch.get("games")
        if not isinstance(games, list) or not games:
            errors.append(f"batch[{bid}] games must be a non-empty list")
            continue
        for gi, game in enumerate(games):
            total += 1
            where = f"batch {bid} game[{gi}]"
            if not isinstance(game, dict):
                errors.append(f"{where} is not an object")
                continue
            for key in REQUIRED:
                if key not in game:
                    errors.append(f"{where}: missing {key}")
            for key in REQUIRED:
                if key in game and not isinstance(game[key], str):
                    errors.append(f"{where}: {key} must be a string")
            if "alt" in game and not isinstance(game["alt"], str):
                errors.append(f"{where}: alt must be a string")
            for key in ("title", "engine", "why", "watch", "source"):
                if isinstance(game.get(key), str) and not game[key].strip():
                    errors.append(f"{where}: {key} is empty")
            if game.get("priority") not in PRIORITIES:
                errors.append(f"{where}: priority must be P1/P2/P3")
            title = game.get("title", "")
            if title:
                t = _norm(title)
                if t in titles:
                    errors.append(f"duplicate title: {title}")
                titles.add(t)
            vndb = game.get("vndb", "")
            if vndb:
                if not isinstance(vndb, str):
                    errors.append(f"{where}: vndb must be a string")
                elif not vndb.startswith("v") or not vndb[1:].isdigit():
                    errors.append(f"{where}: vndb '{vndb}' does not look like vNNN")
                else:
                    if vndb in vndbs:
                        errors.append(f"duplicate vndb: {vndb}")
                    vndbs.add(vndb)

    if total < 100:
        errors.append(f"queue has only {total} games (need at least 100)")

    if tested is not None:
        ex_titles = set()
        ex_vndbs = set()
        for g in tested.get("games", []):
            if g.get("title"):
                ex_titles.add(_norm(g["title"]))
            for alias in g.get("aliases", []) or []:
                if alias:
                    ex_titles.add(_norm(alias))
            if g.get("vndb"):
                ex_vndbs.add(g["vndb"])
        for _batch, game in all_games(data):
            names = [_norm(game.get("title", ""))]
            if game.get("alt"):
                names.append(_norm(game["alt"]))
            hit = [n for n in names if n and n in ex_titles]
            if hit:
                errors.append(f"already in tested.json (title/alias): {game.get('title')} -> {hit[0]}")
            if game.get("vndb") and game["vndb"] in ex_vndbs:
                errors.append(f"already in tested.json (vndb): {game.get('title')} -> {game['vndb']}")
    return errors


def cmd_check(args):
    data = load(args.queue)
    tested = load(args.tested) if args.tested else None
    errors = check(data, tested)
    if errors:
        for e in errors:
            print("FAIL:", e, file=sys.stderr)
        return 1
    total = sum(len(b.get("games", [])) for b in data["batches"])
    print(f"ok: {len(data['batches'])} batches, {total} games")
    return 0


def cmd_summary(args):
    data = load(args.queue)
    batches = data.get("batches", [])
    games = [g for b in batches for g in b.get("games", [])]
    prio = Counter(g.get("priority") for g in games)
    print(f"batches: {len(batches)}  games: {len(games)}  P1/P2/P3: {prio.get('P1', 0)}/{prio.get('P2', 0)}/{prio.get('P3', 0)}")
    for b in batches:
        c = Counter(g.get("priority") for g in b.get("games", []))
        print(f"  batch {b.get('id')}: {len(b.get('games', []))} games (P1 {c.get('P1', 0)}, P2 {c.get('P2', 0)}, P3 {c.get('P3', 0)}) - {b.get('theme')}")
    return 0


def cmd_batch(args):
    data = load(args.queue)
    for b in data.get("batches", []):
        if b.get("id") != args.id:
            continue
        print(f"# Batch {b['id']} - {b['theme']}")
        for g in b.get("games", []):
            alt = f" / {g['alt']}" if g.get("alt") else ""
            vndb = g.get("vndb") or "-"
            print(f"[ ] {g['priority']} | {g['title']}{alt} | {vndb} | {g['engine']}")
            print(f"      why: {g['why']}")
            print(f"      watch: {g['watch']}")
            print(f"      source: {g['source']}")
        return 0
    print(f"batch {args.id} not found", file=sys.stderr)
    return 1


def cmd_list(args):
    data = load(args.queue)
    for b in data.get("batches", []):
        for g in b.get("games", []):
            print(f"{b.get('id')}\t{g.get('priority')}\t{g.get('title')}\t{g.get('vndb')}\t{g.get('engine')}")
    return 0


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    tested = None
    if "--tested" in argv:
        i = argv.index("--tested")
        if i + 1 >= len(argv):
            print("--tested needs a path", file=sys.stderr)
            return 2
        tested = argv[i + 1]
        del argv[i:i + 2]
    if not argv or argv[0] in ("-h", "--help"):
        print(__doc__.strip())
        return 0
    cmd = argv[0]
    rest = argv[1:]
    if cmd == "check":
        class A:
            pass
        a = A()
        a.queue = Path(rest[0]) if rest else DEFAULT_JSON
        a.tested = Path(tested) if tested else None
        return cmd_check(a)
    if cmd == "summary":
        a = type("A", (), {"queue": Path(rest[0]) if rest else DEFAULT_JSON})
        return cmd_summary(a)
    if cmd == "batch":
        if not rest:
            print("batch needs an id", file=sys.stderr)
            return 2
        try:
            bid = int(rest[0])
        except ValueError:
            print("batch id must be an integer", file=sys.stderr)
            return 2
        a = type("A", (), {"id": bid, "queue": Path(rest[1]) if len(rest) > 1 else DEFAULT_JSON})
        return cmd_batch(a)
    if cmd == "list":
        a = type("A", (), {"queue": Path(rest[0]) if rest else DEFAULT_JSON})
        return cmd_list(a)
    print(f"unknown command: {cmd}", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
