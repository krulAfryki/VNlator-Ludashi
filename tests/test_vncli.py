#!/usr/bin/env python3
"""Host test for tools/agent/vncli.py using a local stub of the app's loopback API.

Only stdlib and 127.0.0.1. No real app/device/network is touched.
"""
import json
import os
import socket
import subprocess
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(ROOT, "tools", "agent", "vncli.py")
TOKEN = "secret-token-123"

GAMES = [
    {
        "name": "Game A", "shortcutPath": "/a.lnk", "containerId": 1,
        "containerName": "Container 1", "exe": "gameA.exe", "gameDir": "D:/GameA",
        "engineId": "kirikiri", "engineName": "KiriKiri", "vndb": "v1", "status": "works",
        "protection": "", "extras": {"emulator": "wowbox64"},
    },
    {
        "name": "Game B", "shortcutPath": "/b.lnk", "containerId": 2,
        "containerName": "Container 2", "exe": "gameB.exe", "gameDir": "D:/GameB",
        "engineId": "bgi", "engineName": "BGI", "vndb": "v2", "status": "untested",
        "protection": "", "extras": {},
    },
]
PING = {
    "build": "test-build", "commit": "abc123", "patches": "patches-1",
    "wowbox": "0.4.5-vn", "suiteEnabled": True, "suiteInstalled": True,
    "termuxCli": True, "port": 47653,
}


class StubState:
    def __init__(self, token=TOKEN):
        self.token = token
        self.requests = []
        self.lock = threading.Lock()
        self.suite_status = None
        self.suite_calls = 0
        self.settings = {"termux_cli": True, "test_lab": False}
        self.responses = {
            "ping": dict(PING),
            "games.list": list(GAMES),
            "games.get": dict(GAMES[0]),
            "games.set": {"name": "Game A", "extras": {"emulator": "wowbox64_045vn"}},
            "games.launch": {"launched": True},
            "containers.list": [{"id": 1, "name": "Container 1", "screenSize": "1280x720"}],
            "containers.get": {"id": 1, "name": "Container 1", "screenSize": "1280x720"},
            "containers.set": {"id": 1, "values": {"screenSize": "1600x900"}},
            "suite.start": {
                "requestId": "req-1", "games": ["Game A"],
                "options": {"minutes": 10, "tries": 3, "afterMovie": "NEXT_GAME",
                            "dimScreen": False},
                "launched": True,
            },
            "suite.stop": {"stopped": True},
            "suite.runs": [{"id": "run-old", "finished": True}],
            "suite.pull": {"path": "/placeholder/report.json"},
            "logs.list": {
                "root": "/placeholder/logs",
                "folders": [{"name": "Game A", "path": "/placeholder/logs/Game A",
                             "files": [{"name": "a.txt", "size": 1024, "mtime": 1}]}],
            },
            "logs.pull": {"path": "/placeholder/logs"},
            "updates.all": {"result": "updated all"},
            "updates.wine": {"result": "updated wine"},
            "updates.wowbox": {"result": "updated wowbox"},
            "app.restart": {"restarting": True},
            "help": ["ping", "settings.get", "games.list"],
        }

    def result_for(self, cmd, args):
        if cmd == "settings.get":
            keys = args.get("keys")
            with self.lock:
                if not keys:
                    return dict(self.settings)
                return {k: self.settings.get(k, False) for k in keys}
        if cmd == "settings.set":
            values = args.get("values", {})
            for key, value in values.items():
                if value is not None and not isinstance(value, bool):
                    return {"__invalid__": key}
            with self.lock:
                for key, value in values.items():
                    if value is None:
                        self.settings.pop(key, None)
                    else:
                        self.settings[key] = value
                return dict(self.settings)
        if cmd == "suite.status":
            with self.lock:
                idx = self.suite_calls
                self.suite_calls += 1
            sequence = self.suite_status
            if sequence is None:
                return {"run": None}
            if isinstance(sequence, list):
                return sequence[min(idx, len(sequence) - 1)]
            return sequence
        if cmd in self.responses:
            return self.responses[cmd]
        return {"echo": {"cmd": cmd, "args": args}}


class StubHandler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def _respond(self, status, payload):
        data = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        state = self.server.state
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length)
        if self.path != "/v1/command":
            self._respond(404, {"ok": False, "error": "not found"})
            return
        if self.headers.get("X-VNCLI-Token") != state.token:
            self._respond(401, {"ok": False, "error": "bad token"})
            return
        if self.headers.get("Content-Type") != "application/json":
            self._respond(400, {"ok": False, "error": "bad content type"})
            return
        try:
            body = json.loads(raw.decode("utf-8"))
        except ValueError:
            self._respond(400, {"ok": False, "error": "bad json"})
            return
        if (not isinstance(body, dict) or not isinstance(body.get("cmd"), str)
                or not isinstance(body.get("args"), dict)):
            self._respond(400, {"ok": False, "error": "bad request body"})
            return
        cmd = body["cmd"]
        args = body["args"]
        with state.lock:
            state.requests.append({"cmd": cmd, "args": args, "token": state.token})
        result = state.result_for(cmd, args)
        self._respond(200, {"ok": True, "result": result})


class StubServer:
    def __init__(self, token=TOKEN):
        self.state = StubState(token)
        self.port = None
        self.server = None
        self.thread = None

    def __enter__(self):
        self.server = HTTPServer(("127.0.0.1", 0), StubHandler)
        self.server.state = self.state
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(
            target=self.server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True
        )
        self.thread.start()
        return self

    def __exit__(self, exc_type, exc, tb):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)


def write_info(directory, port, token=TOKEN):
    path = os.path.join(directory, "cli.json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump({
            "schema": 1, "port": port, "token": token,
            "package": "com.winlator.cmod", "build": "test-build",
            "commit": "abc123", "patches": "patches-1",
            "startedAt": 1700000000000,
        }, f)
    return path


def run_cli(args, env_extra=None):
    env = os.environ.copy()
    env.pop("VNCLI_INFO", None)
    env.pop("VNCLI_POLL", None)
    if env_extra:
        env.update(env_extra)
    return subprocess.run(
        [sys.executable, SCRIPT] + list(args),
        capture_output=True, text=True, env=env, timeout=20,
    )


class VncliTest(unittest.TestCase):
    def test_ping_and_token_not_printed(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["--info", info, "ping"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertIn("build", r.stdout)
            self.assertIn("test-build", r.stdout)
            self.assertNotIn(TOKEN, r.stdout + r.stderr)
            self.assertEqual(stub.state.requests[-1]["cmd"], "ping")
            self.assertEqual(stub.state.requests[-1]["args"], {})
            r = run_cli(["--info", info, "ping", "--json"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(json.loads(r.stdout), PING)

    def test_games_list_json_and_filter(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["--info", info, "games", "--json"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(json.loads(r.stdout), GAMES)
            self.assertEqual(stub.state.requests[-1]["cmd"], "games.list")
            r = run_cli(["--info", info, "games", "--filter", "game b"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertIn("Game B", r.stdout)
            self.assertNotIn("Game A", r.stdout)

    def test_game_set_keeps_strings_and_null(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli([
                "--info", info, "game", "set", "Game A",
                "emulator", "wowbox64_045vn", "cpuOwn", "null", "flag", "true",
            ])
            self.assertEqual(r.returncode, 0, r.stderr)
            req = stub.state.requests[-1]
            self.assertEqual(req["cmd"], "games.set")
            self.assertEqual(req["args"], {
                "name": "Game A",
                "extras": {"emulator": "wowbox64_045vn", "cpuOwn": None, "flag": "true"},
            })

    def test_settings_set_bool_null_and_get(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli([
                "--info", info, "settings", "set",
                "termux_cli", "true", "test_lab", "false",
                "enable_vn_full_debug", "null",
            ])
            self.assertEqual(r.returncode, 0, r.stderr)
            req = stub.state.requests[-1]
            self.assertEqual(req["cmd"], "settings.set")
            self.assertEqual(req["args"], {"values": {
                "termux_cli": True, "test_lab": False,
                "enable_vn_full_debug": None,
            }})
            self.assertIn("termux_cli: true", r.stdout)
            self.assertNotIn("__invalid__", r.stdout)
            r = run_cli(["--info", info, "settings", "get", "termux_cli", "test_lab"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(stub.state.requests[-1]["args"], {"keys": ["termux_cli", "test_lab"]})
            self.assertIn("termux_cli: true", r.stdout)
            self.assertIn("test_lab: false", r.stdout)
            # No keys: send {} so the app returns all whitelisted switches.
            r = run_cli(["--info", info, "settings", "get"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(stub.state.requests[-1]["args"], {})
            self.assertIn("termux_cli: true", r.stdout)
            # The app only accepts booleans or null for settings.
            for bad in ("7", "some string"):
                count = len(stub.state.requests)
                r = run_cli(["--info", info, "settings", "set", "enable_box64_logs", bad])
                self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                self.assertEqual(count, len(stub.state.requests))
                self.assertIn("true, false or null", r.stderr)

    def test_suite_start_arg_mapping(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            stub.state.responses["suite.start"] = {
                "requestId": "req-42", "games": ["Game A", "Game B"],
                "options": {"minutes": 15, "tries": 2, "afterMovie": "GO_ON",
                            "dimScreen": True},
                "launched": True,
            }
            r = run_cli([
                "--info", info, "suite", "start",
                "--minutes", "15", "--tries", "2", "--go-on", "--dim", "--no-open",
                "--games", "Game A", "Game B",
            ])
            self.assertEqual(r.returncode, 0, r.stderr)
            req = stub.state.requests[-1]
            self.assertEqual(req["cmd"], "suite.start")
            self.assertEqual(req["args"], {
                "games": ["Game A", "Game B"],
                "options": {"minutes": 15, "tries": 2, "afterMovie": "GO_ON",
                            "dimScreen": True},
            })
            self.assertIn("req-42", r.stdout)

    def test_suite_start_defaults(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["--info", info, "suite", "start", "--no-open", "--games", "Game A"])
            self.assertEqual(r.returncode, 0, r.stderr)
            req = stub.state.requests[-1]
            self.assertEqual(req["args"]["options"], {
                "minutes": 10, "tries": 3, "afterMovie": "NEXT_GAME", "dimScreen": False,
            })

    def test_suite_start_prints_am_command_when_am_missing(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            stub.state.responses["suite.start"] = {
                "requestId": "req-am", "games": ["Game A"], "options": {}, "launched": False,
            }
            empty_bin = os.path.join(d, "nobin")
            os.mkdir(empty_bin)
            r = run_cli(
                ["--info", info, "suite", "start", "--games", "Game A"],
                env_extra={"PATH": empty_bin},
            )
            self.assertEqual(r.returncode, 0, r.stderr)
            combined = r.stdout + r.stderr
            self.assertIn(
                "am start -n com.winlator.cmod/.MainActivity --ez vncli_open_suite true",
                combined,
            )

    def test_suite_wait_polls_until_finished(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            stub.state.suite_status = [
                {"run": {
                    "id": "run-w1", "active": True, "finished": False, "stopped": False,
                    "stopReason": "", "startedAt": 1700000000000, "endedAt": 0,
                    "options": {"minutes": 1, "tries": 1, "afterMovie": "NEXT_GAME",
                                "dimScreen": False},
                    "done": 0, "total": 2, "current": "Game A",
                    "games": [
                        {"name": "Game A", "state": "RUNNING", "attempts": 1,
                         "setup": "", "outcome": "NOT_TESTED", "reason": ""},
                        {"name": "Game B", "state": "PENDING", "attempts": 0,
                         "setup": "", "outcome": "NOT_TESTED", "reason": ""},
                    ],
                }},
                {"run": {
                    "id": "run-w1", "active": False, "finished": True, "stopped": False,
                    "stopReason": "", "startedAt": 1700000000000, "endedAt": 1700000060000,
                    "options": {"minutes": 1, "tries": 1, "afterMovie": "NEXT_GAME",
                                "dimScreen": False},
                    "done": 2, "total": 2,
                    "games": [
                        {"name": "Game A", "state": "DONE", "attempts": 1,
                         "setup": "", "outcome": "PLAYS", "reason": ""},
                        {"name": "Game B", "state": "DONE", "attempts": 1,
                         "setup": "", "outcome": "REACHES_TITLE", "reason": "no story"},
                    ],
                }},
            ]
            r = run_cli(
                ["--info", info, "suite", "wait", "--timeout", "5"],
                env_extra={"VNCLI_POLL": "0.01"},
            )
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertGreaterEqual(stub.state.suite_calls, 2)
            self.assertIn("run: run-w1 (finished)", r.stdout)
            self.assertIn("PLAYS", r.stdout)
            self.assertIn("REACHES_TITLE", r.stdout)

    def test_suite_wait_ignores_old_terminal_run_while_request_pending(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            old_run = {
                "id": "run-old", "active": False, "finished": True, "stopped": False,
                "stopReason": "", "startedAt": 1700000000000, "endedAt": 1700000001000,
                "options": {}, "done": 1, "total": 1,
                "games": [{"name": "Old", "state": "DONE", "attempts": 1, "outcome": "PLAYS"}],
            }
            new_active = dict(old_run, id="run-new", active=True, finished=False, endedAt=0,
                              done=0, total=2,
                              games=[{"name": "New", "state": "RUNNING", "attempts": 1}])
            new_done = dict(old_run, id="run-new", active=False, finished=True, done=1, total=2,
                            games=[{"name": "New", "state": "DONE", "attempts": 1,
                                    "outcome": "PLAYS"}])
            stub.state.suite_status = [
                {"run": old_run, "cliRequest": {"pending": True, "error": None}},
                {"run": old_run, "cliRequest": {"pending": False, "doneRunId": "run-new",
                                                "error": None}},
                {"run": new_active, "cliRequest": {"pending": False, "doneRunId": "run-new",
                                                   "error": None}},
                {"run": new_done, "cliRequest": {"pending": False, "doneRunId": "run-new",
                                                 "error": None}},
            ]
            r = run_cli(["--info", info, "suite", "wait", "--timeout", "5"],
                        env_extra={"VNCLI_POLL": "0.01"})
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertGreaterEqual(stub.state.suite_calls, 4)
            self.assertIn("run: run-new (finished)", r.stdout)
            self.assertNotIn("run: run-old (finished)", r.stdout)

    def test_suite_wait_reports_request_error(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            stub.state.suite_status = [
                {"run": None, "cliRequest": {"error": "unknown game: Nope"}},
            ]
            r = run_cli(["--info", info, "suite", "wait", "--timeout", "5"],
                        env_extra={"VNCLI_POLL": "0.01"})
            self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
            self.assertIn("unknown game: Nope", r.stderr)

    def test_logs_list_formats_folders(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["--info", info, "logs", "list"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertIn("root: /placeholder/logs", r.stdout)
            self.assertIn("Game A", r.stdout)
            self.assertIn("1 file(s)", r.stdout)

    def test_pull_out_inside_source_is_rejected(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            source = os.path.join(d, "logs", "Game A")
            os.makedirs(source)
            with open(os.path.join(source, "a.txt"), "w", encoding="utf-8") as f:
                f.write("log\n")
            stub.state.responses["logs.pull"] = source
            r = run_cli(["--info", info, "logs", "pull", "--out", source])
            self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
            self.assertIn("inside", r.stderr)

    def test_raw_command(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["--info", info, "raw", "games.list", '{"name":"Game A"}'])
            self.assertEqual(r.returncode, 0, r.stderr)
            req = stub.state.requests[-1]
            self.assertEqual(req["cmd"], "games.list")
            self.assertEqual(req["args"], {"name": "Game A"})
            self.assertEqual(json.loads(r.stdout), GAMES)
            r = run_cli(["--info", info, "raw", "ping"])
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(stub.state.requests[-1]["args"], {})

    def test_error_bad_token(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            bad_token = "wrong-token-abc"
            info = write_info(d, stub.port, token=bad_token)
            r = run_cli(["--info", info, "ping"])
            self.assertEqual(r.returncode, 1, r.stderr)
            combined = r.stdout + r.stderr
            self.assertIn("token", combined.lower())
            self.assertIn("Settings", combined)
            self.assertNotIn(bad_token, combined)
            self.assertNotIn(TOKEN, combined)

    def test_error_connection_refused(self):
        sock = socket.socket()
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
        sock.close()
        with tempfile.TemporaryDirectory() as d:
            info = write_info(d, port)
            r = run_cli(["--info", info, "ping"])
            self.assertEqual(r.returncode, 2, r.stderr)
            combined = (r.stdout + r.stderr).lower()
            self.assertTrue("connection refused" in combined or "cannot reach" in combined)
            self.assertIn("cli.json", combined)
            self.assertIn("settings", combined)

    def test_error_missing_and_invalid_info(self):
        with tempfile.TemporaryDirectory() as d:
            missing = os.path.join(d, "missing.json")
            r = run_cli(["--info", missing, "ping"])
            self.assertEqual(r.returncode, 2, r.stderr)
            self.assertIn("cli.json", r.stderr)
            self.assertIn("Settings", r.stderr)
            bad = os.path.join(d, "bad.json")
            with open(bad, "w", encoding="utf-8") as f:
                f.write("{not json")
            r = run_cli(["--info", bad, "ping"])
            self.assertEqual(r.returncode, 2, r.stderr)
            self.assertIn("invalid CLI info", r.stderr)

    def test_info_discovery_via_env_and_home(self):
        with StubServer() as stub, tempfile.TemporaryDirectory() as d:
            info = write_info(d, stub.port)
            r = run_cli(["ping"], env_extra={"VNCLI_INFO": info})
            self.assertEqual(r.returncode, 0, r.stderr)
            home = os.path.join(d, "home")
            target_dir = os.path.join(home, "storage", "shared", "Download", "VNlator")
            os.makedirs(target_dir)
            with open(os.path.join(d, "cli.json"), encoding="utf-8") as f:
                text = f.read()
            with open(os.path.join(target_dir, "cli.json"), "w", encoding="utf-8") as f:
                f.write(text)
            r = run_cli(["ping", "--json"], env_extra={"HOME": home})
            self.assertEqual(r.returncode, 0, r.stderr)
            self.assertEqual(json.loads(r.stdout)["build"], "test-build")

    def test_refuses_non_loopback_url(self):
        r = run_cli(["--url", "http://192.0.2.1:47653", "--token", "x", "ping"])
        self.assertEqual(r.returncode, 2, r.stderr)
        self.assertIn("non-loopback", r.stderr)


if __name__ == "__main__":
    unittest.main()
