# Termux automation CLI (`tools/agent/vncli.py`)

`vncli.py` is the Termux-side client for VNlator's local automation API. It lets scripts on the
phone ask the app to update Wine patches/WoWBox64, inspect or change shortcuts and containers,
start and monitor compatibility test-suite runs, and pull logs/run artifacts, without tapping the
UI.

> **Requires an APK containing the app-side CLI service.** The server is shipped with the app
> (Settings → Logs → "Termux automation CLI"); an older APK will show connection refused or no
> `cli.json`. Builds happen in GitHub Actions only, never on the phone. The client itself is
> stdlib-only Python 3 and works in Termux today.

## Enabling the app side

1. Install an APK build that includes the CLI service and open the app once.
2. In the app: **Settings → Logs → "Termux automation CLI"** → ON. The switch is **off by
   default** and stored as the `termux_cli` setting.
3. While ON, a foreground service listens on `127.0.0.1:47653` (or the port in `cli.json`) and
   writes the info file:

   - Android path: `/storage/emulated/0/Download/VNlator/cli.json`
   - Termux path: `~/storage/shared/Download/VNlator/cli.json`

   Example content (schema 1):

   ```json
   {
     "schema": 1,
     "port": 47653,
     "token": "<hex>",
     "package": "com.winlator.cmod",
     "build": "...",
     "commit": "...",
     "patches": "...",
     "startedAt": 1700000000000
   }
   ```

4. Sanity check:

   ```sh
   python3 tools/agent/vncli.py ping
   python3 tools/agent/vncli.py ping --json
   ```

If the app process restarts, the foreground service writes `cli.json` again (the token is
generated once and persists in app preferences; the configured port also persists); rerun `ping`
after the app is open again. If the file is stale or missing, toggle the switch off/on in the
app.

## Security notes

- The service listens on **loopback only** (`127.0.0.1`). `vncli.py` also refuses non-loopback
  `--url` values so the token is never sent over the network.
- Requests carry `X-VNCLI-Token` from `cli.json` (or `--token`). The client never prints the
  token, including in errors; outputs are redacted as a second line of defence.
- `cli.json` is on shared Download storage and **contains the token**. Avoid printing, pasting,
  committing or sharing it; disable the switch when not using automation.
- Keep `--token` out of shell history where possible; prefer the info file or `VNCLI_INFO`.
- The only network actions are the explicit `updates` commands (the app downloads from
  `github.com` when invoked). Nothing else in the CLI touches the network.
- Two commands that might be expected to be local (`app restart`, `updates`) run through the app
  service; `updates` can take 30–60 seconds (client timeout 180 s).
- Never commit pulled logs, screenshots, reports or `cli.json` to the repository.

## Client setup and global flags

```sh
python3 tools/agent/vncli.py --help
python3 tools/agent/vncli.py help        # asks the running app for its command list
```

Info discovery order:

1. `--info PATH`
2. `$VNCLI_INFO`
3. `$HOME/storage/shared/Download/VNlator/cli.json`
4. `/sdcard/Download/VNlator/cli.json`

Overrides: `--url http://127.0.0.1:PORT` and `--token TOKEN` (loopback URLs only). If both are
given, an info file is not required.

Global flags may be placed before or after the subcommand: `--json` prints the raw API `result`
as JSON on stdout (for `games --filter`, the filtered list); `--quiet` suppresses hints/progress
while keeping essential results.

Exit codes:

| Code | Meaning |
|---|---|
| `0` | success |
| `1` | app/API error (`ok:false`, HTTP error, auth/token failure, timeout waiting for suite) |
| `2` | usage error, missing/invalid config or info file, connection error |

Human-readable output is used by default (key/value lines, tables, suite summaries). `--json` is
intended for scripts; hints/warnings go to stderr so stdout stays parseable.

## Command reference

Run `python3 tools/agent/vncli.py <command> --help` for exact syntax. All examples below work
with the default info discovery; add `--info PATH` for a non-default file.

### Connection and app state

```sh
python3 tools/agent/vncli.py ping
# build/commit/patches/wowbox/suiteEnabled/suiteInstalled/termuxCli/port/...

python3 tools/agent/vncli.py app restart
python3 tools/agent/vncli.py help
```

### Settings

`settings get` with no keys asks for all; `settings set` accepts `KEY VALUE` pairs. Settings are
booleans, so values are `true`/`false`/`null` (null removes the preference); other values are
rejected. Whitelisted keys: `termux_cli`, `test_lab`, `enable_vn_full_debug`,
`enable_winlator_logs`, `enable_box64_logs`, `enable_wine_debug`, `enable_vn_perf_log`.

```sh
python3 tools/agent/vncli.py settings get enable_vn_full_debug test_lab
python3 tools/agent/vncli.py settings set enable_vn_full_debug true
python3 tools/agent/vncli.py settings set enable_vn_full_debug false enable_box64_logs true
```

### Updates (explicit network action)

`updates [all|wine|wowbox]` defaults to `all`. The app downloads/verifies the rolling updates and
returns a human-readable result; allow up to 180 seconds.

```sh
python3 tools/agent/vncli.py updates all
python3 tools/agent/vncli.py updates wine
python3 tools/agent/vncli.py updates wowbox
```

### Library and shortcuts

```sh
python3 tools/agent/vncli.py games
python3 tools/agent/vncli.py games --filter "muv"
python3 tools/agent/vncli.py games --json
python3 tools/agent/vncli.py game get "Game Name"
python3 tools/agent/vncli.py game set "Game Name" emulator wowbox64_045vn box64Preset performance_tso
python3 tools/agent/vncli.py game set "Game Name" locale ja_JP.UTF-8
python3 tools/agent/vncli.py game set "Game Name" cpuOwn null     # remove an extra (null)
python3 tools/agent/vncli.py game launch "Game Name"
```

`game set` writes shortcut extras as strings; use `null` to remove an extra. `game launch` may be
blocked by Android background limits; the app/UI fallback is described in Troubleshooting.
`games --filter TEXT` is a case-insensitive substring match on name/engine/container/vndb/status
(also on shortcut path).

### Containers

```sh
python3 tools/agent/vncli.py containers
python3 tools/agent/vncli.py containers --json
python3 tools/agent/vncli.py container get 1
python3 tools/agent/vncli.py container set 1 screenSize 1600x900
```

`container set ID KEY VALUE ...` parses values as `true`/`false`/`null`/integer/string.

### Compatibility test suite

One VN / one suite run at a time: acquire the local device slot before starting, release it even
on failure (see `docs/VERIFICATION.md`).

```sh
python3 tools/agent/vncli.py suite status
python3 tools/agent/vncli.py suite status --json
python3 tools/agent/vncli.py suite runs

python3 tools/agent/vncli.py suite start --minutes 10 --tries 3 --games "VN A" "VN B"
python3 tools/agent/vncli.py suite start --minutes 15 --tries 2 --go-on --dim --games "VN A"
python3 tools/agent/vncli.py suite start --no-open --games "VN A"    # never invoke am

python3 tools/agent/vncli.py suite wait --timeout 3600
VNCLI_POLL=1 python3 tools/agent/vncli.py suite wait --timeout 3600 --interval 2
python3 tools/agent/vncli.py suite stop
python3 tools/agent/vncli.py suite pull [ID] [--out DIR]
```

`suite start` sends `games` as names (the app resolves shortcut/container) and `options`
(`minutes` default 10, `tries` default 3, `afterMovie` `NEXT_GAME` or `GO_ON` with `--go-on`,
`dimScreen` with `--dim`). The app writes its request file consumed by the suite screen.

- If the app returns `launched:false` (background activity start blocked), the client tries
  `am start -n com.winlator.cmod/.MainActivity --ez vncli_open_suite true` by default. Use
  `--no-open` to skip `am`, or `--open` to always attempt it.
- If `am` is not in `PATH`, the command is printed and the client still succeeds; run it
  manually from Termux. Failure of `am` is reported as a hint, not a failed API call.
- `suite wait` polls `suite.status` immediately, then every `--interval` seconds (or
  `$VNCLI_POLL`, default 5; test hook uses small values) until a run exists and is no longer
  active (`active:false` or `finished`/`stopped`), then prints the run summary. `--timeout`
  defaults to 3600 s; `0` means no timeout; expiry exits `1`. With `--json` it prints the final
  `suite.status` result raw.
- `suite pull` asks the app to copy the latest/selected run artifacts and prints the reported
  path(s). With `--out DIR` the client copies those paths (file or directory) into `DIR` and
  prints the destinations. API failure exits `1`.

### Logs

```sh
python3 tools/agent/vncli.py logs list
python3 tools/agent/vncli.py logs list "Game Name"
python3 tools/agent/vncli.py logs pull "Game Name"
python3 tools/agent/vncli.py logs pull "Game Name" --out ~/vncli-logs
```

`logs pull` prints the path reported by the app; `--out DIR` copies it there. Triage large logs
with `grep`/`sed`/`awk` or the log digest tools, never by opening them whole and never committing
them.

### Raw protocol access

```sh
python3 tools/agent/vncli.py raw help
python3 tools/agent/vncli.py raw ping
python3 tools/agent/vncli.py raw games.list '{"name":"Game Name"}'
python3 tools/agent/vncli.py raw suite.status '{}'
```

`JSON_ARGS` must be a JSON object; omitted means `{}`. The result is printed as JSON. Any future
protocol command can be called this way.

## Protocol reference

- Transport: HTTP/1.1 on `127.0.0.1` only, port from `cli.json` (default `47653`).
- Request: `POST /v1/command`

  ```http
  X-VNCLI-Token: <token>
  Content-Type: application/json

  {"cmd":"<name>","args":{...}}
  ```

- Response: JSON, normally HTTP 200:
  - success: `{"ok":true,"result":...}`
  - error: `{"ok":false,"error":"..."}`
  - non-200 (403 for a bad token) is handled as an error with a hint.

Example with the Python standard library (reads the token without echoing it):

```python
import json, os, urllib.request
info = json.load(open(os.path.expanduser("~/storage/shared/Download/VNlator/cli.json")))
body = json.dumps({"cmd": "ping", "args": {}}).encode()
req = urllib.request.Request(
    "http://127.0.0.1:%d/v1/command" % info["port"],
    data=body,
    headers={"X-VNCLI-Token": info["token"], "Content-Type": "application/json"},
)
print(urllib.request.urlopen(req, timeout=30).read().decode())
```

With curl (put the token in an environment variable; do not paste it into a repo or report):

```sh
curl -sS -X POST "http://127.0.0.1:${PORT:-47653}/v1/command" \
  -H "X-VNCLI-Token: $VNCLI_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"cmd":"ping","args":{}}'
```

### Commands and arguments

| Command | `args` | `result` |
|---|---|---|
| `ping` | `{}` | `{build, commit, patches, wowbox, suiteEnabled, suiteInstalled, termuxCli, port, ...}` |
| `help` | `{}` | command list |
| `settings.get` | `{"keys":[...]}` (omitted/empty = all) | flat map `{key: bool}` |
| `settings.set` | `{"values":{"key":true\|false\|null}}` | flat map of current values |
| `updates.wine`, `updates.wowbox`, `updates.all` | `{}` | `{"result":"human readable update result"}` (allow 180 s) |
| `games.list` | `{"name": optional}` | list of `{name, shortcutPath, containerId, containerName, exe, gameDir, engineId, engineName, vndb, status, protection, extras}` |
| `games.get` | `{"name"}` or `{"shortcutPath","containerId"}` | game object |
| `games.set` | `{"name"}` or `{"shortcutPath","containerId"}`, `{"extras":{"key":"value"\|null}}` | result |
| `containers.list` | `{}` | container list |
| `containers.get` | `{"id":n}` | container object |
| `containers.set` | `{"id":n,"values":{...}}` | result |
| `suite.status` | `{}` | `{"run": null \| {id, active, finished, stopped, stopReason, startedAt, endedAt, options, done, total, current, games:[{name, shortcutPath, containerId, state, attempts, setup, outcome, reason}]}, "cliRequest": {pending, error, errorAt, done, doneAt, doneRunId}}` |
| `suite.start` | `{"games":[names or {name,shortcutPath,containerId}], "options":{"minutes":10,"tries":3,"afterMovie":"NEXT_GAME"\|"GO_ON","dimScreen":false}}` | `{"requestId":"...", "games":[...], "options":{...}, "launched":true\|false}` |
| `suite.stop` | `{}` | result |
| `suite.runs` | `{}` | past run list |
| `suite.pull` | `{"id": optional}` | downloaded path(s) / result |
| `logs.list` | `{"game": optional}` | log list |
| `logs.pull` | `{"game": optional}` | downloaded path(s) / result |
| `game.launch` | `{"name":...}` | result |
| `app.restart` | `{}` | result |

Update network use is explicit: `updates.*` only. The CLI sends one request at a time and closes
the connection (`Connection: close`).

## Typical orchestrator flows

### 1. Update patches/WoWBox64, then inspect state

```sh
python3 tools/agent/vncli.py ping --json
python3 tools/agent/vncli.py updates all          # network; 30-60 s
python3 tools/agent/vncli.py ping                 # confirm patches/wowbox fields
python3 tools/agent/vncli.py settings get enable_vn_full_debug test_lab
```

### 2. List games, change a shortcut extra, verify

```sh
python3 tools/agent/vncli.py games --filter "Muv"
python3 tools/agent/vncli.py game get "Muv-Luv"
python3 tools/agent/vncli.py game set "Muv-Luv" emulator wowbox64_045vn box64Preset performance_tso
python3 tools/agent/vncli.py game set "Muv-Luv" cpuOwn null
python3 tools/agent/vncli.py game get "Muv-Luv" --json
```

### 3. Batched suite run (≤20 focused games, one at a time)

```sh
bash tools/agent/device-slot.sh acquire "batch-2027-01-02-example"
python3 tools/agent/vncli.py ping
python3 tools/agent/vncli.py settings get test_lab   # must be true
python3 tools/agent/vncli.py suite status            # no active run

python3 tools/agent/vncli.py suite start --minutes 10 --tries 3 \
  --games "Game A" "Game B" "Game C"
# If it reports launched:false and am is missing, run the printed:
#   am start -n com.winlator.cmod/.MainActivity --ez vncli_open_suite true

python3 tools/agent/vncli.py suite wait --timeout 3600
python3 tools/agent/vncli.py suite status --json > /tmp/last-suite-status.json
python3 tools/agent/vncli.py suite pull --out ~/vncli-out/run-latest
python3 tools/agent/vncli.py logs pull "Game A" --out ~/vncli-out/logs

bash tools/agent/device-slot.sh release
```

Keep the phone on/charging and leave it alone during the run. Pull artifacts stay outside the
repo; record batch results in `project-management/TEST_RUNS.md` per `docs/VERIFICATION.md`.

### 4. Update logs for an owner-reported bug

```sh
python3 tools/agent/vncli.py logs list "Game Name"
python3 tools/agent/vncli.py logs pull "Game Name" --out ~/vncli-logs
# then grep/sed/awk the pulled files; do not commit them
```

## Troubleshooting

| Symptom | Checks / fix |
|---|---|
| App/server absent or old APK | An APK build containing the CLI service is required. Older builds have no switch, no service and no `cli.json`; build via GitHub Actions when the owner asks. |
| `connection refused` / `cannot reach` (exit 2) | Switch Settings → Logs → "Termux automation CLI" is OFF, app not opened since boot/force-stop, foreground service stopped by Android, or the app restarted and changed the port. Open the app once, check `~/storage/shared/Download/VNlator/cli.json` (port/token), rerun `ping`. Keep the app open (the service is a foreground service); consider disabling battery optimization for VNlator. |
| Bad token / 403 / `ok:false` token error (exit 1) | `cli.json` is stale/missing, the app data was cleared, or you passed `--token` for another port. Toggle the switch off/on in the app so the service rewrites `cli.json`, then retry. Never print or paste the token. |
| `no CLI info file found` / invalid info file (exit 2) | Enable the switch and open the app once; confirm the file exists at `~/storage/shared/Download/VNlator/cli.json` (or `/sdcard/Download/VNlator/cli.json`). Pass `--info PATH`, or `--url`/`--token`. Delete a corrupt `cli.json` by toggling the switch. Looked-in paths are listed in the error. |
| Service restarts / app restarts | The foreground service rewrites `cli.json`; the port and token persist (rerun `ping` after the app is open again). A pending suite request lives in app files; check `suite status` rather than assuming it survived. |
| `suite start` fails or suite commands error | `ping` shows `suiteEnabled`/`suiteInstalled`. Turn on Compatibility test mode (`test_lab`), download/verify the test suite in Settings, and ensure storage/notification/overlay permissions are granted (`docs/VERIFICATION.md`). Only one suite run at a time; check `suite status` before starting. |
| `suite start` says `launched:false`, suite screen doesn't appear | The client tries `am start -n com.winlator.cmod/.MainActivity --ez vncli_open_suite true` unless `--no-open`. If `am` is missing, run the printed command from Termux. If `am` is blocked, bring VNlator to the foreground manually, allow background activity/overlay permissions, and avoid starting from a frozen/background state. Do not treat a failed `am` as a failed request; the request file was written. |
| `suite wait` hangs / times out | Confirm the run is actually active (`suite status`); check the phone is awake/on, not thermal-paused (<43 °C), permissions granted, and the suite screen is open. Adjust `--timeout` (0 = wait forever) and poll with `--interval`/`VNCLI_POLL`. Exit `1` on timeout. |
| `suite pull` / `logs pull` path missing or `--out` copy fails | The app must have finished copying to shared storage first; check the returned path exists from Termux (`~/storage/shared/...`), grant storage permissions (`All files access` for the suite mode), and retry. Use `logs list` to see available log folders. |
| `updates` is slow | Expected: network download + verification can take 30–60 s; the client uses a 180 s timeout. Only explicit `updates` commands use the network. |
| `--json` stdout polluted | Hints/warnings go to stderr in `--json` mode; use `2>/dev/null` if only stdout is desired. With `--quiet` most hints are suppressed. |
| Non-loopback `--url` rejected | Intended: the CLI only talks to `127.0.0.1`/`localhost`/`::1` so the token never leaves the phone. Use a local port forward or the app API only on loopback. |
