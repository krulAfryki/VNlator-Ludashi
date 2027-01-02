# Verification ladder and batch device testing

Goal: catch as much as possible **without launching a visual novel**, then use **one batched
phone run** (one VN at a time) for what only the phone can prove. Cheapest checks first.

## The ladder (short form)

| Tier | Check | Where | Needs VN/phone? |
|---|---|---|---|
| 0 | `git diff --check`, `bash tools/agent/check-local.sh` | Local (Termux ok) | No |
| 1 | Host Python tests, locale resources, devicetest host tests, suite contract, compatibility-list `check.py` | Local (Termux ok) | No |
| 2 | **Local UI screenshots** via Robolectric (`tools/agent/ui-shots.sh`, `VN_SHOTS`) | Local (proot Debian + Android SDK, works on this phone) | No |
| 2b | App Gradle unit tests, X++ host tests, suite host tests/package check | GitHub Actions (or Linux PC); screenshot subset works locally | No |
| 3 | VN lab (`tools/vnlab`), Wine conformance (`winetest.sh`), VNprobe on lab/device, Windows reference | Linux lab / CI | No phone; may use a trial game |
| 4 | Suite/devicetest Android emulator (CI `device-test.yml`) | GitHub Actions | Emulator, no owner phone |
| 5 | **Owner phone batch run** (suite run, or one VN + VNprobe/logs) | Owner phone | **Yes — one VN at a time** |

## Tier 0/1 — local host gate (run before every commit)

```sh
cd ~/projects/VNlator-Ludashi
bash tools/agent/check-local.sh
```

`tools/agent/check-local.sh` runs, with clear PASS/SKIP/FAIL lines:

- `git diff --check` (whitespace/conflict markers)
- `python3 tests/test_fex_env_defaults.py`
- `python3 app/src/test/scripts/test_locales.py`
- all `tests/test_*.py` (the two `.reg` host tests need `javac`; they SKIP if no JDK)
- `tools/devicetest/test_device.py` (fake-adb device-test host tests; now Termux-safe)
- suite contract byte comparison against `../VNlator-Test-Suite` if the sibling clone exists
- `python3 ../VNlator-Compatibility-list/check.py` if the sibling clone exists

Optional extras when you have the tool:

- JDK for the `.reg` tests: `pkg install -y openjdk-17` (large; only when changing
  `RegFileImport.java`/`RegPathFix.java` or their tests).
- Never commit `__pycache__/` or generated output.

## Tier 2 — local UI screenshots + host/CI checks (no phone)

**Local UI screenshots (works on this phone):** the app's Robolectric screenshot tests draw
real Android UI with native graphics and write PNGs when `VN_SHOTS` is set. A glibc Debian proot
(JDK 21) + Android SDK platform/build-tools 35 + Termux `aapt2` provide the toolchain; run:

```sh
bash tools/agent/setup-ui-tests.sh          # one time if dependencies are missing (recreates proot/SDK)
bash tools/agent/ui-shots.sh --label before  # all known VN_SHOTS classes -> artifacts/ui-shots/before/
bash tools/agent/ui-shots.sh --label v1 com.winlator.cmod.ui.ThemedAlertHostTest
```

Each run prints PNG paths (`artifacts/ui-shots/<label>/...png`) and an `index.html` gallery;
`artifacts/` is gitignored. Use labels (`v1`, `v2`, `before`/`after`) to compare UI variants and
show the owner before building an APK. Full workflow, helper (`UiShots.capture`) and limits:
[`docs/UI_SCREENSHOTS.md`](UI_SCREENSHOTS.md). This is Robolectric native graphics (layout,
Compose, fonts, dialogs), not real GPU/game surfaces.

The remaining checks need JDK 17 + Android SDK + Linux and run in GitHub Actions (or a Linux PC);
the screenshot subset above is the part that runs locally on the phone:

- **App unit tests (CI `build-apk.yml` `unit-tests`):**
  ```sh
  python3 app/src/test/scripts/test_locales.py
  for t in tests/test_*.py; do python3 "$t"; done
  bash .github/scripts/prepare-robolectric.sh
  bash .github/scripts/prepare-gradle.sh
  bash gradlew :app:testDebugUnitTest -x downloadBundledWine -x downloadImageFS \
    --no-daemon --max-workers=2 \
    -Dorg.gradle.jvmargs="-Xmx3072m -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8" \
    --no-configuration-cache
  ```
  Includes suite install/verify tests (`SuiteInstallTest`), compatibility data/publisher tests
  (`CompatDataTest`, `CompatPublisherTest`), `MovieScanTest`, and all feature tests.
- **X++ host tests (CI `x11-host-tests`):**
  ```sh
  cmake -S app/src/main/cpp/ludashix11 -B "$RUNNER_TEMP/x11-host" -DCMAKE_BUILD_TYPE=Debug
  cmake --build "$RUNNER_TEMP/x11-host" -j"$(nproc)"
  cd app/src/main/cpp/ludashix11/tests
  for t in test_*.py; do
    case "$t" in test_android_backends.py|test_egl_renderer.py) arg="$NDK" ;; *) arg="$host" ;; esac
    python3 "$t" "$arg"
  done
  ```
  65 host tests cover X protocol/drawing/compositing regressions; two compile against the NDK.
- **Suite host tests (suite repo):**
  ```sh
  cd ~/projects/VNlator-Test-Suite
  lab/fetch-ocr.sh models
  lab/fetch-ocr-jvm.sh          # optional host ONNX Runtime
  lab/fetch-robolectric.sh
  ./gradlew :suite:testDebugUnitTest
  ```
  Covers AutoPlayer, choices, movie judging, crash/hang rules, report, OCR logic, session HUD,
  run state. Add `VN_SHOTS=<dir>` to render screen PNGs; `RealMovieTest` is manual/env-gated
  (`VN_MOVIES`, `VN_STILLS`, needs ffmpeg). On the phone's Debian proot the pure-JVM suite tests
  run through Gradle (`ANDROID_HOME=~/android-sdk`, aapt2 override), but Robolectric-based tests
  (`TestRunTest`, `RunControllerTest`, `TestScreensTest`, `TestSessionTest`, `SessionHudTest`,
  `CliRunTest`) fail in setup with `UnsatisfiedLinkError: conscrypt_openjdk_jni-linux-aarch_64`
  (no ARM64 conscrypt native in the cache); run those on CI/Linux and report them NOT RUN with
  that reason.
- **Suite package check (CI):** `./check-package.sh` then `./package.sh` after
  `:suite:assembleRelease`; verifies only suite/ONNX classes are packaged and emits
  `vn-test-suite.zip` + manifest with SHA-256. Do not commit the output.
- **App debug APK / patch publishing:** only in GitHub Actions, only when the owner asks (see
  `docs/GIT_WORKFLOW.md` and the workflow table below).

## Tier 3 — lab / probe checks (no phone)

- **VN lab** (`tools/vnlab/README.md`): Linux x86_64 host with `/opt/vnlab` (WineHQ 11.9 + our
  patches on Xvfb, null PulseAudio, llvmpipe, no Box64/FEX/X++/ntdll byte patches).
  - `tools/vnlab/run.sh --prefix NAME --locale ja --timeout 120 --keys "...; shot name" game.exe`
  - `tools/vnlab/screencheck.py <shots-dir>`
  - `tools/vnlab/winetest.sh <dll>` and `--vanilla` for conformance baselines
  - `tools/vnlab/vnprobe.sh [-- ds.play mf.]`
  - `tools/vnlab/apply-patches.sh`, `tools/vnlab/dxvk.sh`, `tools/vnlab/xpp.sh`
  Use it to find/reproduce Wine API/media/logic bugs before asking for a phone run. It cannot
  reproduce emulator/GPU/X++/Box64/FEX bugs.
- **VNprobe** (`tools/vnprobe/`, CI `vnprobe.yml`): Windows exe testing DirectShow/MF/MCI/audio/
  D3D/Draw/GL/fonts/locale; lab via `vnprobe.sh`, phone via "VN Probe" shortcut and
  `D:\vnprobe-log.txt`. Build needs mingw + ffmpeg (CI or Linux lab, not phone).
- **Windows reference** (CI `windows-reference.yml`): runs probes/VNprobe/Wine tests on a real
  Windows runner to compare expectations; results in `tools/vnlab/research/night/windows-diff.md`.
- **ARM/FEX lab** (CI `arm-lab.yml`, `fexbox-lab.yml`): real ARM64 runners for WoWBox64
  memory-order/thread/ARM measurements and FEX vs WoWBox64 comparison. Commit markers
  `[micro]`, `[smc]`, `[fexbox]` select jobs; keep at most one ARM lab run active.
- **Device emulator smoke** (CI `device-test.yml`, `tools/devicetest/`): downloads a green
  `build-apk` artifact (newest of `experimental`, or an explicit run id), boots an x86_64
  emulator with KVM and runs `tools/devicetest/smoke.py` (Android shell/app launch/screens).
  Not a replacement for real VN testing; no adb/mingw on the phone.

## Tier 4 — one batched phone run (only when needed)

**When to do it:** Android-only behavior (DexClassLoader, Compose screens, PixelCopy/pointer
mapping, permissions, watchdog restarts, real GPU/media decode, real OCR timing), or confirming
a fix in the app on the owner's device. Do not request a run to answer something a host test or
lab run can answer. With an APK that has the Termux CLI switch (Settings → Logs → "Termux
automation CLI"), `python3 tools/agent/vncli.py` can start/status/pull suite runs and logs
without taps; one VN at a time and the slot lock still apply.

**One VN at a time.** Use the suite run (games sequentially with app restart per game) or one
game at a time with the lock:

```sh
bash tools/agent/device-slot.sh status
bash tools/agent/device-slot.sh acquire "batch-2027-01-01-<topic>"
# ... run the single batch on the phone ...
bash tools/agent/device-slot.sh release
```

The lock is a local directory (`$TMPDIR/vnlator-device-slot.lock` by default); release it even
if the batch fails. Never launch a second VN while the slot is held.

**Batch checklist (suite / test mode):**

1. App build and suite `api`/`VERSION` match; suite downloaded/verified in Settings.
2. Enable Compatibility test mode; grant storage + notification + overlay permissions (watchdog
   needs them to restart the app automatically); screen on, charging, cool (<43 °C pauses,
   <=39 °C resumes); >=1 GB free storage.
3. Choose only the games that need a phone check; prefer a small regression set from games that
   worked before plus the new failures. Avoid testing what host/lab already proved.
4. Suite options: time limit (default 10 min; 3–5 for known early crashes, 10–20 for story
   movies), tries <=3, `afterMovie` default stops after the first story movie (fast), optional
   dim screen. Let retries/restarts happen inside the run; do not manually relaunch games.
5. Leave the phone alone; "Mouse"/pause/stop are for interventions only. Back auto-resumes
   after 3 minutes; manual stop is recorded.
6. One run can cover multiple games (one VN at a time by design). If interrupted, **Continue**
   the run instead of starting over; "Retry failed" afterwards builds a follow-up of only
   broken/minor games.
7. At the end: Export the report zip (saved to Download + share) and/or pull
   `files/testlab/runs/<id>/{report.json,report.txt,*.zip}`. Record the batch in
   `project-management/TEST_RUNS.md` (date, device, app build/commit/patches, suite api/commit/
   run, selected games, per-game outcome/movies/note, artifact filename/hash). Never commit the
   logs/screenshots/zip to this repo.
8. Public list update: only the owner's phone, per game, via the suite result screen and
   owner token. Agents prepare notes, never publish.

**What the suite covers:** player skipping/choices/OCR/movie detection, crash/hang/end rules,
run state/restart, report zip, HUD; see `project-management/COMPAT_TEST_MODE.md` for the design
and `docs/INTEGRATIONS.md` for current contract/limits. **What it cannot cover:** Android glue
(`DexClassLoader`, `SuiteActivity`, permissions, watchdog process behavior), real GPU/media
decode, real OCR speed, vertical Japanese menus (weak spot), publish/UI flow.

**Ledger:** append every batch to `project-management/TEST_RUNS.md`; update `docs/STATUS.md`
and role journals when results change status. Keep machine logs private (not in the repo).

## CI workflows cheat-sheet (current local config)

| Workflow | Trigger (after rework) | Purpose / publishes? |
|---|---|---|
| `build-apk.yml` | `workflow_dispatch`, push `experimental` or `agent/**` | X++ host tests, unit tests, debug APK artifact; publishes `apk-build-status.txt` from `experimental`/`agent/**` |
| `wine-patches.yml` | `workflow_dispatch`, push `experimental` (publishes) or `agent/**` (artifact only) | Builds patched Wine DLLs; publishes `vn-patches-latest` only from `experimental` |
| `vnprobe.yml` | `workflow_dispatch`, push `experimental` (publishes) or `agent/**` (artifact only) | Builds VNprobe; publishes part to `vn-patches-latest` only from `experimental` |
| `wowbox64.yml` | `workflow_dispatch`, push `experimental` (publishes) or `agent/**` (artifact only) | Builds WoWBox64; publishes only from `experimental` |
| `arm-lab.yml`, `fexbox-lab.yml`, `windows-reference.yml` | push `experimental` + path filters | ARM/FEX/Windows lab artifacts only |
| `device-test.yml` | dispatch, push `experimental` (tools/devicetest) | Emulator smoke test of a build artifact |
| `build.yml` | upstream release workflow (`5.0`) | Not part of this fork's agent loop |
