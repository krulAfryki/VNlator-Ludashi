---
name: vn-test-suite-workflow
description: Use when working in the sibling VNlator-Test-Suite repository or changing the app's suite contract/integration for VNlator-Ludashi.
---

# VN test suite workflow

The compatibility test suite lives in the sibling clone `~/projects/VNlator-Test-Suite`
(`krulAfryki/VNlator-Test-Suite`); the app downloads its release `suite-latest`, verifies it and
loads it with `DexClassLoader`. This skill covers contract changes, suite code, testing,
packaging and app-side coordination. Read first: `AGENTS.md`, `docs/INTEGRATIONS.md`,
`docs/VERIFICATION.md`, `docs/ARCHITECTURE.md`, the suite repo's `README.md` and `CLAUDE.md`.

## Contract rules (non-negotiable)

- `SuiteApi.kt` must be **byte-for-byte identical** in:
  - app: `app/src/main/java/com/winlator/cmod/suite/SuiteApi.kt`
  - suite: `api/src/main/kotlin/com/winlator/cmod/suite/SuiteApi.kt`
- Check locally:
  ```sh
  cmp app/src/main/java/com/winlator/cmod/suite/SuiteApi.kt \
      ../VNlator-Test-Suite/api/src/main/kotlin/com/winlator/cmod/suite/SuiteApi.kt
  # or the full gate from the app repo; sibling path can be overridden:
  VNLATOR_SUITE_REPO=$HOME/projects/VNlator-Test-Suite bash tools/agent/check-local.sh
  ```
- Current contract is `SuiteApi.VERSION = 1`; entry class `com.vnlator.suite.Suite`; intent
  extra `testlab_run`; app implements `SuiteHost`/`HostGame`/`RunningGame`, suite implements
  `TestSuite`/`SuiteScreen`/`SuiteSession`.
- **Any breaking change raises `SuiteApi.VERSION` on both sides**; the app only loads a suite
  whose manifest `api` equals its own `VERSION` (old apps keep their old suite). Online order:
  app copy first, then suite copy. Offline: edit both copies locally and note the cross-repo
  order in the owner report.
- Suite CI `.github/workflows/build.yml` currently fetches the app's `SuiteApi.kt` from the
  legacy branch `ccr-abf9c2bb-2ys1tw`. Pointing it at `experimental` is a deferred online task;
  do not change it silently.
- Hidden schema risk: app `testlab/{TestReport,Status,TestLabApi}.kt` duplicate suite report
  types without contract checks. When changing report contracts, keep both sides compatible and
  consider moving shared schema constants into `SuiteApi.kt` with a `VERSION` bump.

## Rules of a downloaded package

- **No `R` and no `strings.xml`**: resources do not exist in the downloaded package. Texts live in
  `Texts.kt` (English and Portuguese); popups use `SuiteHost.info`/`confirm` (never Android/Material
  `AlertDialog`); theme is `Theme.kt`.
- No import of `com.winlator.cmod.*` except `com.winlator.cmod.suite.*`.
- Kotlin, AndroidX, Compose and `org.json` come from the app: declared `compileOnly` with the same
  versions as the app (`suite/build.gradle`). AndroidX/Compose APIs used must exist in the app's
  build. A new library must be `implementation` and is packaged; `./check-package.sh` fails if the
  release APK contains any class outside `com/vnlator/suite/` and `ai/onnxruntime/`.
- Manifest of the package: `schema`, `api`, `run`, `commit`, `size`, `sha256` (zip) and `files`
  (path → SHA-256). `package.sh` writes `out/vn-test-suite.zip` + `out/vn-test-suite-manifest.json`.

## Code map (`suite/src/main/kotlin/com/vnlator/suite`)

| Files | What |
|---|---|
| `Suite` | Entry point; watchdog answers (`watch()`), `requestStop`, `markStalled` |
| `TestScreen`, `TestLabScreens`, `Theme`, `Texts` | Setup, progress, results screens; between games |
| `TestSession` | One start of a game: pictures, player, input, result |
| `SessionHud`, `ManualControl` | Diagnostic HUD (reader view, aim, pointer, hang signs) and the user's hand on the mouse; every touch goes through `SessionHud.handleTouch` first |
| `RunController`, `TestRun`, `RunStore` | The run on disk (app restarts after every game), settings, saves |
| `AutoPlayer`, `Choices`, `HoverProbe`, `PlayerWords`, `WordSplit`, `ScreenAnalysis`, `EngineSkip` | Playing without a person (no Android code): choices, skipping (Ctrl, else clicks), story recognition from words, save/load/settings screens |
| `EndRules`, `HangWatch`, `CrashFacts` | When a start is over: Wine/winedbg crash lines, error boxes, deadlocks, still picture (`StillPicture` ignores pointer) |
| `MovieJudge`, `MoviePicture`, `MovieLog`, `OpenMovies`, `MovieReads`, `GameSignals` | Movies (Wine log, open/read files of engines with own player, else picture alone), message boxes, CPU/threads, FPS |
| `Ocr*` | Text reader (`lab/ocr.md`) |
| `TestReport`, `ReportZip`, `Status`, `Json` | Report and zip |

App side (change only when the packet allows, coordinate via orchestrator):
`app/src/main/java/com/winlator/cmod/suite/` (`SuiteApi.kt`, `SuiteInstall.kt`, `SuiteLoader.kt`,
`SuiteHostImpl.kt`, `HostGameImpl.kt`, `RunningGameImpl.kt`, `GameSession.kt`, `SuiteActivity.kt`,
`SuiteWatchService.kt`, `PopupGuard.kt`), `testlab/` (compat reports/upload/library badges,
`MovieScan`), `core/PictureMapping.kt` (surface-buffer pixel mapping for clicks/OCR).
App flow: suite produces results → `SuiteHostImpl.recordResults` → local `CompatDb`
(`results.json`, source LOCAL); public list publication is a separate owner-confirmed phone
action per game. Suite never writes the public list.

## Build and test

```sh
cd ~/projects/VNlator-Test-Suite
lab/fetch-ocr.sh models            # ONNX models into models/ (SHA-256 pinned; required)
lab/fetch-ocr-jvm.sh               # optional host ONNX Runtime; without it OcrReaderTest skips
lab/fetch-robolectric.sh           # Android classes into ~/.m2 for Robolectric tests
./gradlew :suite:testDebugUnitTest
./gradlew :suite:assembleRelease   # needed before package.sh/check-package.sh
./check-package.sh                 # needs ANDROID_HOME + build-tools dexdump; checks classes in APK
./package.sh                       # out/vn-test-suite.zip + manifest; never commit output
VN_SHOTS=<dir> ./gradlew :suite:testDebugUnitTest   # writes screen PNGs when set
```

- `RealMovieTest` is manual/env-gated (`VN_MOVIES`, `VN_STILLS`, needs ffmpeg); do not claim it
  ran unless invoked with the env.
- CI `.github/workflows/build.yml` runs on push to `main` / `workflow_dispatch`: contract diff,
  `fetch-ocr.sh models`, `fetch-ocr-jvm.sh`, `fetch-robolectric.sh`, tests +
  `assembleRelease`, `check-package.sh`, `RUN=... COMMIT=... package.sh`, then publishes
  `suite-latest` (zip, then manifest) only on `main`.
- Local host lab play (Linux host with app repo `tools/vnlab` and `/opt/vnlab`):
  `lab/build.sh [out.jar]` compiles the suite player + lab harness into `testlab.jar`, then
  `lab/play.sh --prefix NAME --minutes N game.exe` runs a real game on a private Xvfb with the
  auto-player. See `lab/build.sh`/`lab/play.sh` headers for `VNLAB`, `TESTLAB_JAR`, `KOTLIN_LIB`,
  `TESTLAB_CP` and `/opt/labns/run`. Not available on the phone.
- Phone/Termux cannot run Gradle/Android SDK/emulator; report the Gradle/Robolectric/package
  checks as **SKIPPED** with the reason and rely on CI only when the owner requests it.

## Working rules (offline)

- Suite repo: start from current local `main`, work on `agent/<topic>` branches, commit locally,
  merge locally into `main` when reviewed (orchestrator/app integration decides); **never push**,
  open PRs or publish releases while offline. Suite release publishing happens only via CI from
  suite `main` when the owner asks.
- Never commit generated/downloaded files: `models/`, `suite/jvm-libs/`, `out/`, `build/`,
  `suite/build/`, `.gradle/`, `testlab.jar`, APKs, logs, screenshots, owner data.
- No model/agent names in code, docs or commits. No secrets/tokens/personal data.
- Keep changes focused; follow existing Kotlin/Compose patterns and `Texts.kt` style; no `R`,
  no new library without checking packaging and app availability.
- App-side change needed? Coordinate with the orchestrator: both edits locally (app copy of
  `SuiteApi.kt` first, then suite), bump `SuiteApi.VERSION` if breaking, update app `suite/`
  layer or `testlab/` as needed, keep `app/.../suite/SuiteApi.kt` and the suite copy identical.
  If the app needs new strings/resources, follow `AGENTS.md` (three `values*/strings.xml` locales
  and `test_locales.py`).
- Update shared memory when behaviour/file ownership changes: app `docs/ARCHITECTURE.md` /
  `docs/INTEGRATIONS.md` (via orchestrator), suite `README.md`/`CLAUDE.md` if build or rules
  change, and role journal. Note `docs/INTEGRATIONS.md` is authoritative for the current state.

## Handoff report

Report to the orchestrator:
- repo/branch/commits, files changed;
- whether `SuiteApi.kt` stayed byte-identical or changed (and `VERSION` on both sides);
- commands run with pass/fail/skip and reason for skips (Gradle, Robolectric, `check-package`,
  `package`, lab play, RealMovieTest);
- app-side changes still needed and cross-repo order when online;
- risks (packaging/class filter, resources, Android version, hidden report schema) and what
  still needs a phone/CI run.
