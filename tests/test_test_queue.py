#!/usr/bin/env python3
"""Host test for tools/agent/test_queue.py and docs/test-queue.json."""
import copy
import json
import os
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(ROOT, "tools", "agent", "test_queue.py")
QUEUE = os.path.join(ROOT, "docs", "test-queue.json")


def run(*args):
    return subprocess.run([sys.executable, SCRIPT, *args], capture_output=True, text=True)


def main():
    fails = 0

    def expect(cond, msg):
        nonlocal fails
        if not cond:
            fails += 1
            print("FAIL:", msg)

    r = run("check", QUEUE)
    expect(r.returncode == 0, f"check failed: {r.stderr.strip()}")
    expect("5 batches, 125 games" in r.stdout, f"unexpected check output: {r.stdout.strip()}")

    r = run("summary", QUEUE)
    expect(r.returncode == 0 and "games: 125" in r.stdout, f"summary failed: {r.stdout} {r.stderr}")
    expect("batch 1: 25 games" in r.stdout, "batch 1 size missing in summary")

    r = run("batch", "1", QUEUE)
    expect(r.returncode == 0 and r.stdout.count("[ ] ") == 25, "batch 1 should print 25 checkbox lines")

    r = run("batch", "99", QUEUE)
    expect(r.returncode != 0, "unknown batch should fail")

    data = json.load(open(QUEUE, encoding="utf-8"))
    total = sum(len(b["games"]) for b in data["batches"])
    expect(total >= 100, f"only {total} games")
    titles = [g["title"].strip().lower() for b in data["batches"] for g in b["games"]]
    expect(len(titles) == len(set(titles)), "duplicate titles")

    with tempfile.TemporaryDirectory() as d:
        bad = copy.deepcopy(data)
        bad["batches"][0]["games"][0]["priority"] = "P9"
        p = os.path.join(d, "bad.json")
        json.dump(bad, open(p, "w", encoding="utf-8"))
        r = run("check", p)
        expect(r.returncode != 0 and "priority" in r.stderr, "bad priority should fail check")

        bad = copy.deepcopy(data)
        del bad["batches"][0]["games"][0]["why"]
        json.dump(bad, open(p, "w", encoding="utf-8"))
        r = run("check", p)
        expect(r.returncode != 0 and "missing why" in r.stderr, "missing required field should fail check")

        tested = {"games": [{"title": "Sakura no Uta", "aliases": [], "vndb": "v562"}]}
        tp = os.path.join(d, "tested.json")
        json.dump(tested, open(tp, "w", encoding="utf-8"))
        r = run("check", "--tested", tp, QUEUE)
        expect(r.returncode != 0 and "already in tested.json" in r.stderr, "--tested should reject overlap")

    if fails:
        return 1
    print("ok")
    return 0


if __name__ == "__main__":
    sys.exit(main())
