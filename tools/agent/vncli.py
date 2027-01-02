#!/usr/bin/env python3
"""Termux-side client for VNlator's local Termux automation API.

Stdlib only. Talks HTTP/1.1 to the app's loopback service (127.0.0.1) using the
token and port from cli.json in shared Download/VNlator (or --info/--url/--token).
"""
import argparse
import errno
import http.client
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path
from urllib.parse import urlsplit

DEFAULT_PORT = 47653
REQUEST_PATH = "/v1/command"
APP_COMPONENT = "com.winlator.cmod/.MainActivity"
DEFAULT_TIMEOUT = 30
LONG_TIMEOUT = 180
DEFAULT_POLL = 5.0
DEFAULT_WAIT_TIMEOUT = 3600.0
DEFAULT_MINUTES = 10
DEFAULT_TRIES = 3
LOOPBACK_HOSTS = ("127.0.0.1", "localhost", "::1")
ENABLE_HINT = ("Enable Settings \u2192 Logs \u2192 Termux automation CLI and keep the "
               "app open once; check cli.json.")
TOKEN_HINT = ("Enable Settings \u2192 Logs \u2192 Termux automation CLI, keep the app open once, "
              "and check cli.json (the token persists; toggle the switch off/on if cli.json is "
              "stale or missing).")
PATH_KEYS = {
    "path", "paths", "file", "files", "zip", "zipPath", "report", "reportJson",
    "reportTxt", "dir", "directory", "out", "destination", "saved", "copied",
    "target", "log", "logs",
}


class VncliError(Exception):
    code = 2

    def __init__(self, message, code=None):
        super().__init__(message)
        if code is not None:
            self.code = code


class ConfigError(VncliError):
    code = 2


class ConnectionFailure(VncliError):
    code = 2


class ProtocolError(VncliError):
    code = 2


class UsageError(VncliError):
    code = 2


class ApiError(VncliError):
    code = 1


def redact(text, token):
    if token:
        text = str(text).replace(token, "***")
    return str(text)


class Output:
    def __init__(self, json_mode=False, quiet=False, token=None):
        self.json_mode = json_mode
        self.quiet = quiet
        self.token = token

    def text(self, value=""):
        print(redact(value, self.token))

    def print_json(self, value):
        print(redact(json.dumps(value, ensure_ascii=False, indent=2), self.token))

    def note(self, value, force=False):
        if self.quiet and not force:
            return
        stream = sys.stderr if self.json_mode else sys.stdout
        print(redact(value, self.token), file=stream)

    def progress(self, value):
        if self.quiet or self.json_mode:
            return
        print(redact(value, self.token), file=sys.stderr)


def _info_candidates():
    home = os.path.expanduser("~")
    return [
        os.path.join(home, "storage", "shared", "Download", "VNlator", "cli.json"),
        "/sdcard/Download/VNlator/cli.json",
    ]


def load_info(path):
    try:
        with open(path, "r", encoding="utf-8") as f:
            text = f.read()
    except OSError as e:
        raise ConfigError(
            "cannot read CLI info file %s: %s. %s" % (path, e.strerror or e, ENABLE_HINT)
        )
    try:
        data = json.loads(text)
    except ValueError as e:
        raise ConfigError(
            "invalid CLI info file %s: not valid JSON (%s). %s" % (path, e, ENABLE_HINT)
        )
    if not isinstance(data, dict):
        raise ConfigError(
            "invalid CLI info file %s: expected a JSON object. %s" % (path, ENABLE_HINT)
        )
    schema = data.get("schema")
    if schema is not None and schema != 1:
        raise ConfigError(
            "unsupported CLI info schema %r in %s (this client expects schema 1). %s"
            % (schema, path, ENABLE_HINT)
        )
    port = data.get("port")
    if isinstance(port, bool) or not isinstance(port, int) or not (1 <= port <= 65535):
        raise ConfigError(
            "invalid CLI info file %s: bad or missing \"port\". %s" % (path, ENABLE_HINT)
        )
    token = data.get("token")
    if not isinstance(token, str) or not token.strip():
        raise ConfigError(
            "invalid CLI info file %s: bad or missing \"token\". %s" % (path, ENABLE_HINT)
        )
    return data


def resolve_config(args):
    explicit_path = getattr(args, "info", None)
    env_path = os.environ.get("VNCLI_INFO") or None
    url_override = getattr(args, "url", None)
    token_override = getattr(args, "token", None)

    info = None
    info_path = None
    if explicit_path:
        info_path = explicit_path
        info = load_info(explicit_path)
    elif env_path:
        info_path = env_path
        info = load_info(env_path)
    elif not (url_override and token_override):
        for candidate in _info_candidates():
            if os.path.isfile(candidate):
                info_path = candidate
                info = load_info(candidate)
                break

    if info is None:
        if url_override and token_override:
            base_url = url_override
            token = token_override
        else:
            looked = ", ".join(_info_candidates())
            raise ConfigError(
                "no CLI info file found (looked in: %s). %s" % (looked, ENABLE_HINT)
            )
    else:
        port = info["port"]
        base_url = url_override or ("http://127.0.0.1:%d" % port)
        token = token_override if token_override is not None else info["token"]

    if not isinstance(token, str) or not token:
        raise ConfigError("empty CLI token. %s" % ENABLE_HINT)
    return base_url, token, info_path


def timeout_for(cmd):
    if cmd.startswith("updates."):
        return LONG_TIMEOUT
    if cmd in ("suite.pull", "logs.pull", "app.restart", "logs.list"):
        return LONG_TIMEOUT
    return DEFAULT_TIMEOUT


class ApiClient:
    def __init__(self, base_url, token, info_path=None):
        parts = urlsplit(base_url)
        if parts.scheme != "http":
            raise ConfigError("only http:// loopback URLs are supported (got %r)" % base_url)
        if parts.username or parts.password:
            raise ConfigError("URL must not contain credentials; use --token or cli.json")
        host = parts.hostname
        if not host or host.lower() not in LOOPBACK_HOSTS:
            raise ConfigError(
                "refusing non-loopback URL %r: the VNlator CLI only listens on 127.0.0.1" % base_url
            )
        try:
            port = parts.port or 80
        except ValueError:
            raise ConfigError("invalid port in URL %r" % base_url)
        path = parts.path.rstrip("/")
        if not path.endswith(REQUEST_PATH):
            path = path + REQUEST_PATH if path else REQUEST_PATH
        self.host = host
        self.port = port
        self.path = path
        self.token = token
        self.info_path = info_path
        host_disp = "[%s]" % host if ":" in host else host
        self.endpoint = "http://%s:%d%s" % (host_disp, port, path)

    def call(self, cmd, args=None, timeout=None):
        if args is None:
            args = {}
        if not isinstance(args, dict):
            raise UsageError("command args must be a JSON object")
        payload = json.dumps({"cmd": cmd, "args": args}, ensure_ascii=False).encode("utf-8")
        headers = {
            "X-VNCLI-Token": self.token,
            "Content-Type": "application/json",
            "Accept": "application/json",
            "User-Agent": "vncli/1",
            "Connection": "close",
        }
        wait = timeout if timeout is not None else timeout_for(cmd)
        conn = http.client.HTTPConnection(self.host, self.port, timeout=wait)
        try:
            conn.request("POST", self.path, body=payload, headers=headers)
            resp = conn.getresponse()
            status = resp.status
            reason = resp.reason
            raw = resp.read()
        except (OSError, http.client.HTTPException, socket.timeout) as e:
            raise self._connection_error(e, wait)
        finally:
            conn.close()
        return self._parse_response(status, reason, raw)

    def _connection_error(self, e, wait):
        if isinstance(e, (TimeoutError, socket.timeout)) or getattr(e, "errno", None) == errno.ETIMEDOUT:
            what = "timed out after %gs calling %s" % (wait, self.endpoint)
        elif isinstance(e, ConnectionRefusedError) or getattr(e, "errno", None) == errno.ECONNREFUSED:
            what = ("connection refused at %s (is the app open and the CLI switch on?)"
                    % self.endpoint)
        else:
            what = "cannot reach VNlator at %s: %s" % (self.endpoint, e)
        where = " (%s)" % self.info_path if self.info_path else ""
        return ConnectionFailure("%s. %s%s" % (what, ENABLE_HINT, where))

    def _parse_response(self, status, reason, raw):
        text = raw.decode("utf-8", errors="replace").strip()
        data = None
        if text:
            try:
                data = json.loads(text)
            except ValueError:
                data = None
        if isinstance(data, dict):
            ok = data.get("ok")
            if ok is True:
                return data.get("result")
            if ok is False:
                err = data.get("error")
                msg = str(err) if err not in (None, "") else "app returned an error"
                msg = redact(msg, self.token)
                if self._is_auth_error(status, msg):
                    msg = "%s\n%s" % (msg, TOKEN_HINT)
                raise ApiError(msg)
        if status >= 400:
            detail = text[:300] if text else (reason or "")
            msg = "HTTP %d %s" % (status, reason or "")
            if detail:
                msg += ": " + detail
            msg = redact(msg, self.token)
            if status in (401, 403):
                msg = "%s\n%s" % (msg, TOKEN_HINT)
            raise ApiError(msg)
        snippet = text[:200] if text else "(empty response)"
        raise ProtocolError(
            "unexpected response from %s: HTTP %d, expected JSON with ok/result (%s)"
            % (self.endpoint, status, snippet)
        )

    def _is_auth_error(self, status, message):
        if status in (401, 403):
            return True
        return bool(re.search(r"token|auth|unauthor|forbidden", message, re.I))


# ---- formatting helpers ----

def fmt_value(value):
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (dict, list)):
        return json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    return str(value)


def fmt_time(value):
    if value in (None, 0, ""):
        return "-"
    try:
        sec = float(value)
        if sec > 1e11:
            sec /= 1000.0
        return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(sec))
    except (TypeError, ValueError, OSError, OverflowError):
        return str(value)


def truncate(value, width):
    s = fmt_value(value).replace("\n", "\\n").replace("\r", "").replace("\t", " ")
    if width and len(s) > width:
        if width <= 3:
            return s[:width]
        return s[:width - 3] + "..."
    return s


def print_table(out, headers, rows, max_width=44):
    if not rows:
        return
    cells = [[truncate(c, max_width) for c in row] for row in rows]
    widths = []
    for i, header in enumerate(headers):
        w = len(str(header))
        for row in cells:
            if i < len(row):
                w = max(w, len(row[i]))
        widths.append(min(w, max_width))
    def line(values):
        return "  ".join(str(v).ljust(widths[i]) for i, v in enumerate(values)).rstrip()
    out.text(line(headers))
    out.text("  ".join("-" * w for w in widths))
    for row in cells:
        out.text(line(row))


def print_kv(out, data):
    if not isinstance(data, dict):
        out.text(fmt_value(data))
        return
    if not data:
        out.text("ok")
        return
    keys = [str(k) for k in data.keys()]
    width = max(len(k) for k in keys)
    for k, v in data.items():
        out.text("%s: %s" % (str(k).ljust(width), fmt_value(v)))


def print_generic(out, value):
    if isinstance(value, dict):
        if not value:
            out.text("(empty)")
        else:
            print_kv(out, value)
    elif isinstance(value, list):
        if not value:
            out.text("(empty)")
        elif all(isinstance(x, dict) for x in value):
            headers = []
            for item in value:
                for key in item.keys():
                    if key not in headers:
                        headers.append(key)
            rows = [[item.get(key) for key in headers] for item in value]
            print_table(out, headers, rows, max_width=36)
        else:
            for item in value:
                out.text(fmt_value(item))
    elif value is None:
        out.text("ok")
    else:
        out.text(fmt_value(value))


def table_from_records(out, records):
    if not records:
        out.text("(none)")
        return
    if not all(isinstance(r, dict) for r in records):
        for r in records:
            out.text(fmt_value(r))
        return
    headers = []
    for item in records:
        for key in item.keys():
            if key not in headers:
                headers.append(str(key))
    rows = [[item.get(key) for key in headers] for item in records]
    print_table(out, headers, rows, max_width=36)


def extract_list(result, key):
    if isinstance(result, list):
        return result
    if isinstance(result, dict):
        for k in (key, "items", "list"):
            if isinstance(result.get(k), list):
                return result[k]
    return None


def parse_scalar(raw):
    low = raw.lower()
    if low == "true":
        return True
    if low == "false":
        return False
    if low == "null":
        return None
    if re.fullmatch(r"-?[0-9]+", raw):
        try:
            return int(raw)
        except ValueError:
            pass
    return raw


def parse_extra(raw):
    if raw.lower() == "null":
        return None
    return raw


def parse_pairs(pairs, what, value_parser):
    if not pairs or len(pairs) % 2 != 0:
        raise UsageError("%s needs KEY VALUE pairs (got %d argument(s))" % (what, len(pairs or [])))
    values = {}
    for i in range(0, len(pairs), 2):
        key = pairs[i]
        if not key:
            raise UsageError("%s: empty key" % what)
        values[key] = value_parser(pairs[i + 1])
    return values


# ---- output formatting for commands ----

def format_settings_result(out, result):
    values = None
    if isinstance(result, dict):
        if isinstance(result.get("values"), dict):
            values = result["values"]
        else:
            values = result
    if values is not None:
        if not values:
            out.text("(no settings returned)")
            return
        for key, value in values.items():
            out.text("%s: %s" % (key, fmt_value(value)))
        return
    print_generic(out, result)


def print_games(out, records):
    if not records:
        out.text("No games.")
        return
    headers = ["NAME", "ENGINE", "CONTAINER", "STATUS", "EXTRAS"]
    rows = []
    for g in records:
        if not isinstance(g, dict):
            rows.append([fmt_value(g), "", "", "", ""])
            continue
        engine = g.get("engineName") or g.get("engineId") or ""
        container = g.get("containerName")
        if container in (None, ""):
            container = g.get("containerId")
        extras = g.get("extras")
        if isinstance(extras, dict) and extras:
            extras_text = ", ".join(
                "%s=%s" % (k, "null" if v is None else v) for k, v in sorted(extras.items())
            )
        else:
            extras_text = ""
        rows.append([g.get("name", ""), engine, container if container is not None else "",
                     g.get("status", ""), extras_text])
    print_table(out, headers, rows, max_width=40)


def print_run_summary(out, result):
    if not isinstance(result, dict):
        print_generic(out, result)
        return
    if "run" in result:
        run = result.get("run")
    elif "id" in result and ("active" in result or "games" in result):
        run = result
    else:
        run = None
    cli_request = result.get("cliRequest") if isinstance(result.get("cliRequest"), dict) else {}
    if run is None:
        out.text("No suite run.")
        for key in ("requestId", "requestError", "requestDone"):
            if key in result and result.get(key) not in (None, ""):
                out.text("%s: %s" % (key, fmt_value(result[key])))
        if cli_request.get("error"):
            out.text("last CLI request error: %s" % fmt_value(cli_request.get("error")))
        if cli_request.get("done"):
            out.text("last CLI request done: %s" % fmt_value(cli_request.get("done")))
        return
    if not isinstance(run, dict):
        print_generic(out, run)
        return
    state_bits = []
    if run.get("finished"):
        state_bits.append("finished")
    if run.get("stopped"):
        state_bits.append("stopped")
    if run.get("active"):
        state_bits.append("active")
    status = "/".join(state_bits) if state_bits else "inactive"
    out.text("run: %s (%s)" % (run.get("id", "?"), status))
    if run.get("stopped") and run.get("stopReason"):
        out.text("stopReason: %s" % run.get("stopReason"))
    if run.get("startedAt"):
        out.text("startedAt: %s" % fmt_time(run.get("startedAt")))
    if run.get("endedAt"):
        out.text("endedAt: %s" % fmt_time(run.get("endedAt")))
    options = run.get("options")
    if isinstance(options, dict):
        out.text("options: " + ", ".join("%s=%s" % (k, fmt_value(v)) for k, v in options.items()))
    games = run.get("games") if isinstance(run.get("games"), list) else []
    done = run.get("done")
    if done is None:
        done = sum(1 for g in games if isinstance(g, dict) and
                   str(g.get("state", "")).upper() == "DONE")
    total = run.get("total")
    if total is None:
        total = len(games)
    out.text("progress: %s/%s" % (fmt_value(done), fmt_value(total)))
    if run.get("current") not in (None, ""):
        cur = run.get("current")
        if isinstance(cur, dict):
            cur = cur.get("name") or fmt_value(cur)
        out.text("current: %s" % fmt_value(cur))
    for key in ("requestId", "requestError", "requestDone"):
        value = run.get(key)
        if value in (None, "") and key in result:
            value = result.get(key)
        if value not in (None, ""):
            out.text("%s: %s" % (key, fmt_value(value)))
    if cli_request.get("error"):
        out.text("last CLI request error: %s" % fmt_value(cli_request.get("error")))
    if games:
        headers = ["NAME", "STATE", "ATTEMPTS", "OUTCOME", "SETUP", "REASON"]
        rows = []
        for g in games:
            if not isinstance(g, dict):
                rows.append([fmt_value(g), "", "", "", "", ""])
                continue
            best = g.get("best") if isinstance(g.get("best"), dict) else {}
            outcome = g.get("outcome")
            if outcome is None:
                outcome = best.get("outcome", "")
            reason = g.get("reason")
            if reason is None:
                reason = best.get("reason", "")
            rows.append([
                g.get("name", ""), g.get("state", ""), g.get("attempts", ""),
                outcome, g.get("setup", ""), reason,
            ])
        print_table(out, headers, rows, max_width=40)


# ---- path extraction / copying for pull commands ----

def _looks_like_path(value):
    if not isinstance(value, str):
        return False
    if not value or value.startswith("http://") or value.startswith("https://"):
        return False
    return (value.startswith("/") or value.startswith("~/") or
            value.startswith("./") or value.startswith("../"))


def extract_paths(value):
    paths = []

    def add(s):
        if isinstance(s, str) and s and s not in paths:
            paths.append(s)

    def walk(item, under_path_key=False):
        if isinstance(item, str):
            if under_path_key or _looks_like_path(item):
                add(item)
        elif isinstance(item, list):
            for entry in item:
                walk(entry, under_path_key)
        elif isinstance(item, dict):
            for key, val in item.items():
                k = str(key)
                kl = k.lower()
                is_path_key = kl in {x.lower() for x in PATH_KEYS} or kl.endswith("path") \
                    or kl.endswith("file") or kl.endswith("dir")
                if isinstance(val, (dict, list)):
                    walk(val, is_path_key)
                elif isinstance(val, str):
                    if is_path_key or _looks_like_path(val):
                        add(val)

    walk(value)
    return paths


def copy_to_dir(paths, out_dir):
    root = Path(os.path.expanduser(out_dir))
    try:
        root.mkdir(parents=True, exist_ok=True)
    except OSError as e:
        raise ApiError("cannot create --out directory %s: %s" % (out_dir, e))
    copied = []
    for p in paths:
        src = Path(os.path.expanduser(p))
        if not src.exists():
            raise ApiError("reported path does not exist: %s" % p)
        dest = root / src.name
        src_r, dest_r = src.resolve(), dest.resolve()
        if src_r == dest_r:
            copied.append(str(dest))
            continue
        if src_r in dest_r.parents:
            raise ApiError("--out directory is inside the source path %s; choose another directory" % p)
        if dest_r in src_r.parents:
            raise ApiError("--out destination %s is inside its source %s; choose another directory" % (dest, p))
        try:
            if src.is_dir():
                shutil.copytree(src, dest, dirs_exist_ok=True)
            else:
                shutil.copy2(src, dest)
        except OSError as e:
            raise ApiError("cannot copy %s to %s: %s" % (p, out_dir, e))
        copied.append(str(dest))
    return copied


def pull_command(client, out, cmd, payload, out_dir):
    result = client.call(cmd, payload, timeout=LONG_TIMEOUT)
    paths = extract_paths(result)
    copied = []
    if out_dir:
        if not paths:
            raise ApiError("%s did not return a path to copy: %s" % (cmd, fmt_value(result)))
        copied = copy_to_dir(paths, out_dir)
    if out.json_mode:
        out.print_json(result)
        for c in copied:
            out.note("copied: %s" % c)
        return 0
    if paths:
        for p in paths:
            out.text(p)
        for c in copied:
            out.text("copied: %s" % c)
    else:
        print_generic(out, result)
    return 0


# ---- command handlers ----

def cmd_ping(client, out, args):
    result = client.call("ping")
    if out.json_mode:
        out.print_json(result)
    else:
        print_generic(out, result)
    return 0


def parse_setting_value(raw):
    low = raw.lower()
    if low == "true":
        return True
    if low == "false":
        return False
    if low == "null":
        return None
    raise UsageError("settings values must be true, false or null (got %r)" % raw)


def cmd_settings(client, out, args):
    action = args.settings_action
    if action == "get":
        keys = list(args.keys)
        payload = {"keys": keys} if keys else {}
        result = client.call("settings.get", payload)
        if out.json_mode:
            out.print_json(result)
        else:
            format_settings_result(out, result)
        return 0
    values = parse_pairs(args.pairs, "settings set", parse_setting_value)
    result = client.call("settings.set", {"values": values})
    if out.json_mode:
        out.print_json(result)
    else:
        format_settings_result(out, result)
    return 0


def cmd_updates(client, out, args):
    target = args.target or "all"
    mapping = {"all": "updates.all", "wine": "updates.wine", "wowbox": "updates.wowbox"}
    cmd = mapping[target]
    out.progress("Running %s (this may take 30-60 s)..." % cmd)
    result = client.call(cmd, {}, timeout=LONG_TIMEOUT)
    if out.json_mode:
        out.print_json(result)
        return 0
    if isinstance(result, dict) and "result" in result:
        out.text(fmt_value(result["result"]))
        rest = {k: v for k, v in result.items() if k != "result"}
        if rest:
            print_kv(out, rest)
    elif isinstance(result, str):
        out.text(result)
    else:
        print_generic(out, result)
    return 0


def _game_matches(game, query):
    if not isinstance(game, dict):
        return False
    for key in ("name", "engineName", "engineId", "vndb", "containerName",
                "shortcutPath", "status"):
        value = game.get(key)
        if value is not None and query in str(value).lower():
            return True
    return False


def cmd_games(client, out, args):
    result = client.call("games.list", {})
    records = extract_list(result, "games")
    if records is None:
        if out.json_mode:
            out.print_json(result)
        else:
            print_generic(out, result)
        return 0
    if args.filter:
        query = args.filter.lower()
        records = [g for g in records if _game_matches(g, query)]
    if out.json_mode:
        out.print_json(records if args.filter else result)
    else:
        print_games(out, records)
        if args.filter and not records:
            out.text("No games match %r." % args.filter)
    return 0


def cmd_game(client, out, args):
    action = args.game_action
    if action == "get":
        result = client.call("games.get", {"name": args.name})
        if isinstance(result, dict) and isinstance(result.get("game"), dict) and len(result) == 1:
            result = result["game"]
        if out.json_mode:
            out.print_json(result)
        else:
            print_generic(out, result)
    elif action == "set":
        extras = parse_pairs(args.pairs, "game set", parse_extra)
        result = client.call("games.set", {"name": args.name, "extras": extras})
        if out.json_mode:
            out.print_json(result)
        else:
            print_generic(out, result)
    elif action == "launch":
        result = client.call("game.launch", {"name": args.name})
        if out.json_mode:
            out.print_json(result)
        elif result in (None, {}, True):
            out.text("Launch requested.")
        else:
            print_generic(out, result)
    return 0


def cmd_containers(client, out, args):
    result = client.call("containers.list", {})
    records = extract_list(result, "containers")
    if out.json_mode:
        out.print_json(result)
    elif records is not None:
        table_from_records(out, records)
    else:
        print_generic(out, result)
    return 0


def cmd_container(client, out, args):
    action = args.container_action
    if action == "get":
        result = client.call("containers.get", {"id": args.id})
        if isinstance(result, dict) and isinstance(result.get("container"), dict) and len(result) == 1:
            result = result["container"]
        if out.json_mode:
            out.print_json(result)
        else:
            print_generic(out, result)
    elif action == "set":
        values = parse_pairs(args.pairs, "container set", parse_scalar)
        result = client.call("containers.set", {"id": args.id, "values": values})
        if out.json_mode:
            out.print_json(result)
        else:
            print_generic(out, result)
    return 0


def _suite_run_from(result):
    if isinstance(result, dict):
        if "run" in result:
            return result.get("run")
        if "id" in result and ("active" in result or "finished" in result or "games" in result):
            return result
    return None


def _run_is_terminal(run):
    if not isinstance(run, dict):
        return False
    if run.get("finished") is True or run.get("stopped") is True:
        return True
    if "active" in run:
        return run.get("active") is False
    return False


def _cli_markers(result):
    if not isinstance(result, dict):
        return {}
    markers = result.get("cliRequest")
    return markers if isinstance(markers, dict) else {}


def _done_run_id(markers):
    if not isinstance(markers, dict):
        return None
    value = markers.get("doneRunId")
    if isinstance(value, str) and value.strip():
        return value.strip()
    raw = markers.get("done")
    if isinstance(raw, str) and raw.strip().startswith("{"):
        try:
            data = json.loads(raw)
        except ValueError:
            return None
        run_id = data.get("runId") if isinstance(data, dict) else None
        if isinstance(run_id, str) and run_id.strip():
            return run_id.strip()
    return None


def _open_suite_screen():
    command = ["am", "start", "-n", APP_COMPONENT, "--ez", "vncli_open_suite", "true"]
    command_text = " ".join(command)
    am_path = shutil.which("am")
    if not am_path:
        return False, "am not found in PATH", command_text
    try:
        completed = subprocess.run(
            [am_path] + command[1:], capture_output=True, text=True, timeout=20
        )
    except Exception as e:
        return False, "am failed: %s" % e, command_text
    if completed.returncode != 0:
        detail = (completed.stderr or completed.stdout or "").strip()
        msg = "am exited %d" % completed.returncode
        if detail:
            msg += ": " + detail
        return False, msg, command_text
    return True, "", command_text


def cmd_suite(client, out, args):
    action = args.suite_action
    if action == "status":
        result = client.call("suite.status", {})
        if out.json_mode:
            out.print_json(result)
        else:
            print_run_summary(out, result)
        return 0

    if action == "start":
        if args.minutes <= 0:
            raise UsageError("--minutes must be a positive integer")
        if args.tries <= 0:
            raise UsageError("--tries must be a positive integer")
        if not args.games:
            raise UsageError("--games needs at least one game name")
        for name in args.games:
            if not name:
                raise UsageError("--games contains an empty game name")
        options = {
            "minutes": args.minutes,
            "tries": args.tries,
            "afterMovie": "GO_ON" if args.go_on else "NEXT_GAME",
            "dimScreen": bool(args.dim),
        }
        payload = {"games": list(args.games), "options": options}
        result = client.call("suite.start", payload)
        launched = result.get("launched") if isinstance(result, dict) else None
        open_mode = args.open_mode
        should_try_am = False
        if open_mode is True:
            should_try_am = True
        elif open_mode is None:
            should_try_am = launched is False
        # open_mode is False (--no-open): never invoke am
        manual_cmd = "am start -n %s --ez vncli_open_suite true" % APP_COMPONENT
        open_note = None
        if should_try_am:
            opened, error, command_text = _open_suite_screen()
            if opened:
                open_note = "Opened the suite screen with am."
            else:
                open_note = ("Could not open the suite screen with am (%s).\n"
                             "Run this command from Termux:\n  %s" % (error, command_text))
        elif open_mode is False and launched is False:
            open_note = ("--no-open: open the suite screen manually:\n  %s" % manual_cmd)

        if out.json_mode:
            out.print_json(result)
            if open_note:
                out.note(open_note)
            return 0
        if isinstance(result, dict):
            if "requestId" in result:
                out.text("requestId: %s" % fmt_value(result.get("requestId")))
            games = result.get("games")
            if isinstance(games, list):
                out.text("games: %d" % len(games))
            if "launched" in result:
                out.text("launched: %s" % fmt_value(result.get("launched")))
            opts = result.get("options")
            if isinstance(opts, dict) and opts:
                out.text("options: " + ", ".join(
                    "%s=%s" % (k, fmt_value(v)) for k, v in opts.items()))
            if not any(k in result for k in ("requestId", "games", "launched", "options")):
                print_generic(out, result)
        else:
            print_generic(out, result)
        if open_note:
            out.note(open_note, force=True)
        return 0

    if action == "wait":
        timeout = args.timeout
        if timeout is not None and timeout < 0:
            raise UsageError("--timeout must be >= 0 (0 = no timeout)")
        interval = args.interval
        if interval is None:
            raw_interval = os.environ.get("VNCLI_POLL", "")
            if raw_interval.strip():
                try:
                    interval = float(raw_interval)
                except ValueError:
                    raise ConfigError("VNCLI_POLL is not a number: %r" % raw_interval)
            else:
                interval = DEFAULT_POLL
        if interval <= 0:
            raise UsageError("poll interval must be > 0")
        start = time.monotonic()
        while True:
            result = client.call("suite.status", {})
            run = _suite_run_from(result)
            markers = _cli_markers(result)
            if markers.get("error"):
                raise ApiError("the suite did not start the request: %s" % markers.get("error"))
            target_id = _done_run_id(markers)
            pending = bool(markers.get("pending"))
            if pending and not target_id:
                # A new request is waiting for the suite screen; ignore an old finished run.
                out.progress("waiting: CLI request pending (not started yet)")
            elif target_id:
                if isinstance(run, dict) and run.get("id") == target_id:
                    if _run_is_terminal(run):
                        if out.json_mode:
                            out.print_json(result)
                        else:
                            print_run_summary(out, result)
                        return 0
                    _print_wait_progress(out, run)
                else:
                    current = run.get("id") if isinstance(run, dict) else None
                    out.progress("waiting: request run %s not started yet (current run: %s)"
                                 % (target_id, fmt_value(current) if current else "none"))
            elif isinstance(run, dict) and _run_is_terminal(run):
                if out.json_mode:
                    out.print_json(result)
                else:
                    print_run_summary(out, result)
                return 0
            elif run is None:
                out.progress("waiting: no suite run yet")
            elif isinstance(run, dict):
                _print_wait_progress(out, run)
            elapsed = time.monotonic() - start
            if timeout and elapsed >= timeout:
                if run is None:
                    detail = "no suite run was created"
                else:
                    detail = "last status: run %s active=%s" % (
                        run.get("id", "?") if isinstance(run, dict) else "?",
                        fmt_value(run.get("active")) if isinstance(run, dict) else "?",
                    )
                raise ApiError("timed out after %gs waiting for the suite run to finish (%s)"
                               % (timeout, detail))
            sleep_for = interval
            if timeout:
                sleep_for = min(sleep_for, max(0.0, timeout - elapsed))
            if sleep_for > 0:
                time.sleep(sleep_for)

    if action == "stop":
        result = client.call("suite.stop", {})
        if out.json_mode:
            out.print_json(result)
        elif result in (None, {}, True):
            out.text("Stop requested.")
        else:
            print_generic(out, result)
        return 0

    if action == "runs":
        result = client.call("suite.runs", {})
        if out.json_mode:
            out.print_json(result)
            return 0
        records = extract_list(result, "runs")
        if records is not None:
            table_from_records(out, records)
        else:
            print_generic(out, result)
        return 0

    if action == "pull":
        payload = {"id": args.id} if args.id else {}
        return pull_command(client, out, "suite.pull", payload, args.out)

    raise UsageError("unknown suite action")


def _print_wait_progress(out, run):
    games = run.get("games") if isinstance(run.get("games"), list) else []
    done = run.get("done")
    if done is None:
        done = sum(1 for g in games if isinstance(g, dict) and
                   str(g.get("state", "")).upper() == "DONE")
    total = run.get("total")
    if total is None:
        total = len(games)
    current = run.get("current")
    if isinstance(current, dict):
        current = current.get("name") or fmt_value(current)
    msg = "waiting: run %s %s/%s done" % (run.get("id", "?"), fmt_value(done), fmt_value(total))
    if current not in (None, ""):
        msg += ", current %s" % fmt_value(current)
    out.progress(msg)


def cmd_logs(client, out, args):
    action = args.logs_action
    if action == "list":
        payload = {"game": args.game} if args.game else {}
        result = client.call("logs.list", payload)
        if out.json_mode:
            out.print_json(result)
            return 0
        folders = result.get("folders") if isinstance(result, dict) else None
        if isinstance(folders, list):
            root = result.get("root")
            if root:
                out.text("root: %s" % root)
            if not folders:
                out.text("No log folders.")
            for folder in folders:
                if not isinstance(folder, dict):
                    out.text(fmt_value(folder))
                    continue
                files = folder.get("files") if isinstance(folder.get("files"), list) else []
                size = sum(int(f.get("size", 0) or 0) for f in files if isinstance(f, dict))
                out.text("%s  (%d file(s), %.1f MB)  %s" % (
                    folder.get("name", "?"), len(files), size / (1024.0 * 1024.0),
                    folder.get("path", "")))
            return 0
        records = extract_list(result, "logs")
        if records is not None:
            table_from_records(out, records)
        else:
            print_generic(out, result)
        return 0
    if action == "pull":
        payload = {"game": args.game} if args.game else {}
        return pull_command(client, out, "logs.pull", payload, args.out)
    raise UsageError("unknown logs action")


def cmd_raw(client, out, args):
    if args.json_args is None:
        payload = {}
    else:
        try:
            payload = json.loads(args.json_args)
        except ValueError as e:
            raise UsageError("invalid JSON args for raw: %s" % e)
        if not isinstance(payload, dict):
            raise UsageError("JSON_ARGS must be a JSON object")
    result = client.call(args.cmd, payload)
    if out.json_mode:
        out.print_json(result)
    elif isinstance(result, str):
        out.text(result)
    else:
        out.text(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


def cmd_app(client, out, args):
    if args.app_action == "restart":
        result = client.call("app.restart", {})
        if out.json_mode:
            out.print_json(result)
        elif result in (None, {}, True):
            out.text("App restart requested.")
        elif isinstance(result, str):
            out.text(result)
        else:
            print_generic(out, result)
        return 0
    raise UsageError("unknown app action")


def cmd_help_command(client, out, args):
    result = client.call("help", {})
    if out.json_mode:
        out.print_json(result)
    else:
        print_generic(out, result)
    return 0


# ---- argparse ----

def add_common(parser):
    parser.add_argument("--json", action="store_true", default=argparse.SUPPRESS,
                        help="print raw result JSON")
    parser.add_argument("--quiet", action="store_true", default=argparse.SUPPRESS,
                        help="suppress hints and progress output")
    parser.add_argument("--info", metavar="PATH", default=argparse.SUPPRESS,
                        help="path to cli.json (default: $VNCLI_INFO or shared Download/VNlator/cli.json)")
    parser.add_argument("--url", metavar="URL", default=argparse.SUPPRESS,
                        help="override base URL (loopback only, e.g. http://127.0.0.1:47653)")
    parser.add_argument("--token", metavar="TOKEN", default=argparse.SUPPRESS,
                        help="override API token (prefer cli.json or --url/--token for one-off calls)")


def add_sub(container, name, **kwargs):
    parser = container.add_parser(name, **kwargs)
    add_common(parser)
    return parser


def build_parser():
    parser = argparse.ArgumentParser(
        prog="vncli.py",
        description="Control VNlator from Termux through the app's local automation API.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=("Run `vncli.py help` to ask the app for its command list, or `--help` for this usage.\n"
                "Enable Settings \u2192 Logs \u2192 Termux automation CLI in the app first."),
    )
    add_common(parser)
    sub = parser.add_subparsers(dest="command", metavar="COMMAND")

    p = add_sub(sub, "ping", help="check connection and report app/patch/suite state")
    p.set_defaults(func=cmd_ping)

    p = add_sub(sub, "help", help="ask the app for its command list")
    p.set_defaults(func=cmd_help_command)

    p = add_sub(sub, "settings", help="get or set app settings")
    ssub = p.add_subparsers(dest="settings_action", metavar="ACTION")
    ssub.required = True
    sp = add_sub(ssub, "get", help="read settings (all if no keys given)")
    sp.add_argument("keys", nargs="*", metavar="KEY")
    sp.set_defaults(func=cmd_settings)
    sp = add_sub(ssub, "set", help="set KEY VALUE pairs (values: true, false or null)")
    sp.add_argument("pairs", nargs="+", metavar="ARG")
    sp.set_defaults(func=cmd_settings)

    p = add_sub(sub, "updates", help="download updates from GitHub (explicit network action)")
    p.add_argument("target", nargs="?", choices=["all", "wine", "wowbox"], default="all")
    p.set_defaults(func=cmd_updates)

    p = add_sub(sub, "games", help="list games")
    p.add_argument("--filter", metavar="TEXT", help="case-insensitive substring filter")
    p.set_defaults(func=cmd_games)

    p = add_sub(sub, "game", help="inspect or change one game")
    gsub = p.add_subparsers(dest="game_action", metavar="ACTION")
    gsub.required = True
    sp = add_sub(gsub, "get", help="show one game")
    sp.add_argument("name", metavar="NAME")
    sp.set_defaults(func=cmd_game)
    sp = add_sub(gsub, "set", help="set shortcut extras KEY VALUE pairs (string or null)")
    sp.add_argument("name", metavar="NAME")
    sp.add_argument("pairs", nargs="+", metavar="ARG")
    sp.set_defaults(func=cmd_game)
    sp = add_sub(gsub, "launch", help="launch one game")
    sp.add_argument("name", metavar="NAME")
    sp.set_defaults(func=cmd_game)

    p = add_sub(sub, "containers", help="list containers")
    p.set_defaults(func=cmd_containers)

    p = add_sub(sub, "container", help="inspect or change one container")
    csub = p.add_subparsers(dest="container_action", metavar="ACTION")
    csub.required = True
    sp = add_sub(csub, "get", help="show one container")
    sp.add_argument("id", metavar="ID", type=int)
    sp.set_defaults(func=cmd_container)
    sp = add_sub(csub, "set", help="set container values KEY VALUE pairs")
    sp.add_argument("id", metavar="ID", type=int)
    sp.add_argument("pairs", nargs="+", metavar="ARG")
    sp.set_defaults(func=cmd_container)

    p = add_sub(sub, "suite", help="control compatibility test-suite runs")
    susub = p.add_subparsers(dest="suite_action", metavar="ACTION")
    susub.required = True
    sp = add_sub(susub, "status", help="show the current/latest suite run")
    sp.set_defaults(func=cmd_suite)
    sp = add_sub(susub, "start", help="queue a suite run and open the suite screen")
    sp.add_argument("--minutes", type=int, default=DEFAULT_MINUTES, metavar="N")
    sp.add_argument("--tries", type=int, default=DEFAULT_TRIES, metavar="N")
    sp.add_argument("--go-on", action="store_true", help="continue after the first story movie")
    sp.add_argument("--dim", action="store_true", help="dim the screen during the run")
    og = sp.add_mutually_exclusive_group()
    og.add_argument("--open", dest="open_mode", action="store_const", const=True, default=None,
                    help="always try to open the suite screen with am")
    og.add_argument("--no-open", dest="open_mode", action="store_const", const=False,
                    help="never invoke am, even if the app did not launch the suite screen")
    sp.add_argument("--games", nargs="+", required=True, metavar="NAME")
    sp.set_defaults(func=cmd_suite)
    sp = add_sub(susub, "wait", help="poll until the suite run is no longer active")
    sp.add_argument("--timeout", type=float, default=DEFAULT_WAIT_TIMEOUT, metavar="SECONDS",
                    help="give up after SECONDS (0 = no timeout; default %g)" % DEFAULT_WAIT_TIMEOUT)
    sp.add_argument("--interval", type=float, default=None, metavar="SECONDS",
                    help="poll interval (default: $VNCLI_POLL or %g)" % DEFAULT_POLL)
    sp.set_defaults(func=cmd_suite)
    sp = add_sub(susub, "stop", help="stop the active suite run")
    sp.set_defaults(func=cmd_suite)
    sp = add_sub(susub, "runs", help="list past suite runs")
    sp.set_defaults(func=cmd_suite)
    sp = add_sub(susub, "pull", help="ask the app to copy a run's artifacts and print the path")
    sp.add_argument("id", nargs="?", metavar="ID")
    sp.add_argument("--out", metavar="DIR", help="copy the downloaded path(s) into DIR")
    sp.set_defaults(func=cmd_suite)

    p = add_sub(sub, "logs", help="list or pull game logs")
    lsub = p.add_subparsers(dest="logs_action", metavar="ACTION")
    lsub.required = True
    sp = add_sub(lsub, "list", help="list available logs")
    sp.add_argument("game", nargs="?", metavar="GAME")
    sp.set_defaults(func=cmd_logs)
    sp = add_sub(lsub, "pull", help="ask the app to copy logs and print the path")
    sp.add_argument("game", nargs="?", metavar="GAME")
    sp.add_argument("--out", metavar="DIR", help="copy the downloaded path(s) into DIR")
    sp.set_defaults(func=cmd_logs)

    p = add_sub(sub, "raw", help="call any protocol command directly")
    p.add_argument("cmd", metavar="CMD")
    p.add_argument("json_args", nargs="?", metavar="JSON_ARGS")
    p.set_defaults(func=cmd_raw)

    p = add_sub(sub, "app", help="app-level actions")
    asub = p.add_subparsers(dest="app_action", metavar="ACTION")
    asub.required = True
    sp = add_sub(asub, "restart", help="ask the app to restart")
    sp.set_defaults(func=cmd_app)

    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if not hasattr(args, "func"):
        parser.print_help()
        return 2
    json_mode = bool(getattr(args, "json", False))
    quiet = bool(getattr(args, "quiet", False))
    token_for_redact = getattr(args, "token", None)
    try:
        base_url, token, info_path = resolve_config(args)
        token_for_redact = token
        client = ApiClient(base_url, token, info_path)
        out = Output(json_mode=json_mode, quiet=quiet, token=token)
        return args.func(client, out, args)
    except VncliError as e:
        msg = redact(str(e), token_for_redact)
        print("vncli: error: %s" % msg, file=sys.stderr)
        return e.code
    except KeyboardInterrupt:
        print("vncli: interrupted", file=sys.stderr)
        return 130
    except BrokenPipeError:
        return 1


if __name__ == "__main__":
    sys.exit(main())
