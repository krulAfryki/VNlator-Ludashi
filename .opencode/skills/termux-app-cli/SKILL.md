---
name: termux-app-cli
description: Drive the installed VNlator app from Termux without UI taps using the switch-gated local Termux automation API (updates, shortcuts/containers, suite runs, logs/results). Use when testing VNs, launching a suite batch, updating Wine patches/WoWBox64, or changing shortcut settings from scripts.
---

# VNlator Termux app CLI

The app exposes a **localhost-only** HTTP API on `127.0.0.1:47653` while the owner has the
in-app switch **Settings → Logs → "Termux automation CLI"** turned ON. It is off by default.
The Termux-side client is `tools/agent/vncli.py` (Python 3 stdlib only). Full reference:
`docs/TERMUX_CLI.md`; protocol: `docs/TERMUX_CLI.md` + `app/src/main/java/com/winlator/cmod/cli/`.

Only works after an **APK build containing the CLI service** is installed (builds happen in
GitHub Actions only when the owner asks). If the client cannot connect, first check the
switch is ON and the app has been opened once (the foreground service writes
`~/storage/shared/Download/VNlator/cli.json` with `port` + `token`).

## Setup / sanity

```sh
# in the app: Settings → Logs → "Termux automation CLI" ON (starts foreground service)
ls -l ~/storage/shared/Download/VNlator/cli.json      # auto-discovery file (contains token; do not commit/print)
python3 tools/agent/vncli.py ping
python3 tools/agent/vncli.py help
python3 tools/agent/vncli.py raw help
```

Environment overrides: `VNCLI_INFO=<path to cli.json>`, `--url http://127.0.0.1:PORT
--token <hex>` for manual calls. Never paste the token into the repo, a commit, or an owner
report. Network is used only by the explicit `updates` commands (github.com from the app) and
by nothing else in the CLI.

## Common commands

```sh
# App / patch state
python3 tools/agent/vncli.py ping --json
python3 tools/agent/vncli.py updates all            # downloads newest Wine patches & WoWBox64 (like Settings button)
python3 tools/agent/vncli.py settings get enable_vn_full_debug termux_cli
python3 tools/agent/vncli.py settings set enable_vn_full_debug true

# Library / shortcuts
python3 tools/agent/vncli.py games                 # table: name, engine, container, status, extras
python3 tools/agent/vncli.py games --json          # machine-readable (shortcutPath, containerId, extras...)
python3 tools/agent/vncli.py game get "Game Name"
python3 tools/agent/vncli.py game set "Game Name" emulator wowbox64_045vn box64Preset performance_tso
python3 tools/agent/vncli.py game set "Game Name" locale ja_JP.UTF-8   # values as stored in the shortcut
python3 tools/agent/vncli.py game launch "Game Name"   # may be blocked in background; fallback: am start XServerDisplayActivity
python3 tools/agent/vncli.py containers
python3 tools/agent/vncli.py container set 1 screenSize 1600x900

# Compatibility test suite (one VN at a time; acquire the device slot first)
bash tools/agent/device-slot.sh acquire "batch-<id>"
python3 tools/agent/vncli.py suite status
python3 tools/agent/vncli.py suite start --minutes 10 --tries 3 --games "VN A" "VN B" "..."
python3 tools/agent/vncli.py suite wait            # polls run.json until the run is not active
python3 tools/agent/vncli.py suite status --json
python3 tools/agent/vncli.py suite pull            # copies latest run dir (report.json, shots) to Download/VNlator/cli/runs/
python3 tools/agent/vncli.py suite stop
bash tools/agent/device-slot.sh release
```

`suite start` writes `files/testlab/cli-request.json` in the app and opens the suite screen
(or prints the `am start` command if background launch is blocked; rerun with `--open` /
execute the printed command). The suite test screen consumes the request and runs the games
one after another (app restarts between games). `suite status` reads `run.json`; when done,
`suite pull` puts `report.json` + screenshots under `Download/VNlator/cli/runs/<id>/`.

## Logs and results

```sh
python3 tools/agent/vncli.py logs list                 # game log folders + files on the phone
python3 tools/agent/vncli.py logs pull "Game Name"     # copies to Download/VNlator/cli/logs/<folder>/
# then triage with the fast digest (never read a log whole):
python3 tools/agent/vnlog.py ~/storage/shared/Download/VNlator/cli/logs/<folder>/
```

Suite runs write per-game pictures, the report and logs; the report zip can also be exported
in the suite results screen (owner) or pulled with `suite pull` once the app creates it.

## Safety and limits

- One VN / one suite run at a time. Use `bash tools/agent/device-slot.sh` before promising or
  starting a run; release after it finishes or fails. Never queue two suite runs.
- Do not enable `termux_cli` in the repo; it is an on-device setting. Do not change signing /
  `applicationId`. Keep tokens/owner logs/screenshots out of git.
- Tests exist only on the phone; the CLI cannot run apk builds. Building is the owner's call.
- If a command fails with connection refused: switch off, app not launched, or foreground
  service stopped. If `bad token`: `cli.json` is stale — toggle the switch off/on in the app.
- `suite start` requires `test_lab` (Compatibility test mode) ON and a verified suite package
  installed; `ping` reports `suiteEnabled` / `suiteInstalled`.
