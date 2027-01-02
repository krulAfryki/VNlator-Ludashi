# Agent helper scripts

Small local helpers referenced by `AGENTS.md` and `docs/VERIFICATION.md`.

## `check-local.sh`

The cheap, no-device gate before every commit/merge:

```sh
bash tools/agent/check-local.sh
```

It runs `git diff --check`, the locale resource test, all `tests/test_*.py` host tests (`.reg`
tests are skipped when no `javac` is installed), the byte-for-byte suite contract check
(`SuiteApi.kt` vs `../VNlator-Test-Suite`) and the compatibility-list `check.py` when the
sibling repos exist. Missing siblings are reported as `SKIP`, not failure.

It does **not** run Gradle/Android tests, X++ host tests, VN lab, VNprobe or device tests; see
`docs/VERIFICATION.md` for those.

## `setup-ui-tests.sh` / `ui-shots.sh`

Local Robolectric UI screenshots on this phone (no APK, no device). See
[`../../docs/UI_SCREENSHOTS.md`](../../docs/UI_SCREENSHOTS.md).

```sh
bash tools/agent/setup-ui-tests.sh                 # one time (or after removing the debian proot/SDK)
bash tools/agent/ui-shots.sh --label before        # all built-in screenshot tests
bash tools/agent/ui-shots.sh --label v2 com.winlator.cmod.ui.ThemedAlertHostTest
```

Output goes to `artifacts/ui-shots/<label>/` with PNGs, `index.html` and `gradle.log` (gitignored).
Use `--all` to run the whole `:app:testDebugUnitTest` suite instead of the screenshot list.
Dependencies: proot Debian with JDK 21, Android SDK platform/build-tools 35 in `~/android-sdk`,
Termux `aapt2`, Robolectric 4.18.1 + Conscrypt 2.10.0. New screenshot tests: use
`UiShots.capture(activity, "name")` and `@Config(sdk = [28])` (SDK 34 native graphics currently
fails inside Robolectric on ARM64 Linux).

## `vnlog.py`

Fast triage digest for huge VN logs (`winlator/logs/<game>/`), stdlib-only Python 3:

```sh
python3 tools/agent/vnlog.py "/path/to/winlator/logs/<game>/"
python3 tools/agent/vnlog.py --json --top 10 log.txt      # or --full, --sections, --tail
```

See [`../../docs/LOG_TRIAGE.md`](../../docs/LOG_TRIAGE.md) for the section meanings, raw
grep/sed/awk cheat-sheet, symptom→layer map and what evidence to hand a worker packet.

## `device-slot.sh`

Only one visual novel (and one device batch) can run on the owner's phone at a time:

```sh
bash tools/agent/device-slot.sh status
bash tools/agent/device-slot.sh acquire "batch-2027-01-01-<topic>"
# ... owner runs the single batch ...
bash tools/agent/device-slot.sh release
```

The lock is a directory under `$TMPDIR` (override with `VNLATOR_DEVICE_LOCK`). Release it even
when a batch fails. `acquire` exits 1 when the slot is held. The script is only a coordination
guard; it does not start or control games itself.

## `vncli.py`

Termux client for the app's switch-gated local automation API (Settings → Logs → "Termux
automation CLI", off by default; requires an APK build containing `com.winlator.cmod.cli`).
Reads the token/port from `~/storage/shared/Download/VNlator/cli.json`:

```sh
python3 tools/agent/vncli.py ping
python3 tools/agent/vncli.py games
python3 tools/agent/vncli.py suite start --minutes 10 --games "Game A" "Game B"
python3 tools/agent/vncli.py suite wait
python3 tools/agent/vncli.py suite pull
python3 tools/agent/vncli.py logs pull "Game A"
```

Full command reference and protocol: [`../../docs/TERMUX_CLI.md`](../../docs/TERMUX_CLI.md);
agent workflow: `.opencode/skills/termux-app-cli/SKILL.md`. Never print/commit the token.

## `test_queue.py`

Preview/validate the 5-batch, 125-game device testing queue (`docs/TEST_QUEUE.md` +
`docs/test-queue.json`):

```sh
python3 tools/agent/test_queue.py summary
python3 tools/agent/test_queue.py batch 1
python3 tools/agent/test_queue.py check --tested ../VNlator-Compatibility-list/tested.json docs/test-queue.json
```
