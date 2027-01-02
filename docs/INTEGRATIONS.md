# External integrations: compatibility list and test suite

VNlator is split across three repositories, all cloned locally under `~/projects/`. Offline
phase: app work merges into local `experimental`; suite work uses local `agent/<topic>`
branches merged into local `main` (never pushed until the owner asks); the compatibility list
is a read-only input for agents (only the owner's phone writes it).

| Repo | Local sibling clone | Role |
|---|---|---|
| `krulAfryki/VNlator-Ludashi` | `~/projects/VNlator-Ludashi` | App (this repo); `experimental` is the working/main branch |
| `krulAfryki/VNlator-Compatibility-list` | `~/projects/VNlator-Compatibility-list` | Public data only: `tested.json`, `reports/`, `check.py` |
| `krulAfryki/VNlator-Test-Suite` | `~/projects/VNlator-Test-Suite` | Automatic compatibility test package (built/published in its CI as release `suite-latest`) |

## Compatibility list (`VNlator-Compatibility-list`)

- **Data:** `tested.json` with `schema: 1` and `games[]`; each entry has `title` (unique),
  `aliases` (<=20), `vndb` (`vNNN` or empty, unique), `status` (`works|minor|broken|untested`),
  `movies` (`works|broken|none|unknown`), `note` (<=300 chars), `build`, `date` (`YYYY-MM-DD` or
  empty). `reports/*.json` are optional single-run reports. No personal data, paths or logs.
- **Validation:** `python3 ../VNlator-Compatibility-list/check.py` (or pass the repo path as the
  first argument). CI runs it on every push/PR. A clean run prints e.g. `56 games, 0 reports,
  0 problems`.
- **Read path:** the app fetches `tested.json` + `reports/` from the list repo's `main` branch,
  at most hourly, without login (`testlab/CompatSync.kt`, `CompatDb.kt`). Library badges show
  only the public list; phone-local results are kept separately (`files/testlab/results.json`)
  and compared against it.
- **Write path (owner only):** only the owner's phone writes the public list, using an
  AES-encrypted fine-grained GitHub token (`CompatOwner.kt`, `CompatPublisher.kt`,
  `CompatList.kt`). The suite result screen asks per game, then the app commits one change to
  `tested.json`. **Agents never publish the list, never invent results and never handle the
  token.** A finished run or "Mark as tested" does not automatically publish.
- **Agent use in triage:** the list is the public truth for "works/broken"; read it to pick
  untested/broken games for a batch and to keep notes consistent. If the owner asks for local
  data edits, keep `tested.json` formatting and run `check.py`; do not push while offline.
- **Known data-quality issues (deferred; do not auto-fix):** `tested.json` currently has
  `build: "local"` on several entries (not a real build number), device-model strings in some
  public `note` fields (from suite publish with `device=true`), missing dates/builds/VNDB IDs,
  and `check.py` is lenient (does not validate note privacy, aliases collisions or report
  contents). Fix as an owner-approved cleanup batch with evidence; never rewrite statuses
  automatically from docs. Treat the public list as published state, not as ground truth for
  the latest code.
- **Safe local validation for list edits:** `python3 check.py`, JSON parse, no
  names/emails/paths/logs/device identifiers in notes, numeric-or-empty `build`, valid
  `vndb`/status/movies/date, title/alias uniqueness; preserve unknown fields/order/formatting.
- **Reports caveat:** `reports/*.json` are public, downloaded by every phone and merged as
  shared results; a report is a `TestReport` (`schema:1`, `games[]` with `outcome`), not a
  `tested.json` entry list. Add only redacted reports and only when clearly intended.
- **Bundled fallback asset:** `app/src/main/assets/testlab/tested.json` is a stale offline
  snapshot (~41 entries vs 56 live); do not hand-edit it as the source of truth without an
  explicit sync task. Suite publish currently adds the phone model to published notes; avoid
  publishing from agents.

## Test suite (`VNlator-Test-Suite`)

### Contract

- `SuiteApi.kt` must be **byte-for-byte identical** in:
  - app: `app/src/main/java/com/winlator/cmod/suite/SuiteApi.kt`
  - suite: `api/src/main/kotlin/com/winlator/cmod/suite/SuiteApi.kt`
- Current `SuiteApi.VERSION = 1`; entry class `com.vnlator.suite.Suite`.
- Check locally:
  ```sh
  cmp app/src/main/java/com/winlator/cmod/suite/SuiteApi.kt \
      ../VNlator-Test-Suite/api/src/main/kotlin/com/winlator/cmod/suite/SuiteApi.kt
  ```
  `tools/agent/check-local.sh` does this automatically when the sibling clone exists.
- **Changing the contract:** app copy first, then suite copy; any breaking change raises
  `SuiteApi.VERSION` on both sides. The app only loads a suite whose manifest `api` equals its
  own `VERSION`; old apps keep their old suite. While offline, make both edits locally and note
  the cross-repo order in the owner report.
- Suite CI cross-checks the contract; `.github/workflows/build.yml` fetches the app file from
  the app's `experimental` branch since 2027-01-02 (updated on the suite `experimental`
  branch; the old legacy branch URL is replaced when that branch is merged to `main`/
  published). Consider an app-side CI check too.

### Local offline suite work and CLI runs (2027-01-02)

- Work in `~/projects/VNlator-Test-Suite` on short-lived `agent/<topic>` branches based on local
  `main`; the orchestrator reviews diffs and merges into local `main` (never push/publish while
  offline). Keep `SuiteApi.kt` byte-identical to the app copy.
- Termux CLI runs without a SuiteApi change: the app writes
  `files/testlab/cli-request.json` (`{schema:1,id,games:[{name,shortcutPath,containerId}],options:{minutes,tries,afterMovie,dimScreen}}`)
  and opens `SuiteActivity`; suite `CliRun` resolves the games, calls `RunController.create` and
  answers `cli-request.done` (with `runId`) or `cli-request.error`, removing the request. App
  `suite.status` reads `run.json`; `tools/agent/vncli.py` drives it.
- Recent suite changes (all local, not yet released/phone-tested): better movie detection
  (DirectShow/MF/MCI/WM/GStreamer/own-player files/picture, dedup/merge), opening/story movie
  60 s minimum test window, adaptive skip ladder, picture-button choices and wider layouts.

### How it runs (summary)

- The APK contains no player/OCR models/ONNX Runtime. Settings → "Compatibility test mode"
  downloads `suite-latest` manifest + zip from GitHub, verifies size/SHA-256 and every file
  hash, unpacks read-only and loads `suite.jar` with a `DexClassLoader`
  (`SuiteInstall.kt`, `SuiteLoader.kt`).
- App side implements `SuiteHost`/`HostGame`/`RunningGame` and runs one game per app lifecycle
  (`SuiteActivity`, `GameSession`, `SuiteWatchService` watchdog restarts the app after each game).
  Run state lives in `files/testlab/run.json`; run artifacts in `files/testlab/runs/<id>/`
  (report JSON/text, zip with logs/screenshots/settings, redacted and size-limited).
- Suite side owns the player/OCR/movie/crash/hang logic (`suite/src/main/kotlin/com/vnlator/suite`)
  and screens; it never writes the public list itself.
- Result flow: suite produces `CompatResult`s → app `SuiteHostImpl.recordResults` → local
  `CompatDb` (`results.json`, source LOCAL). Publication is a separate owner-confirmed action per
  game. Full flow is documented in `project-management/COMPAT_TEST_MODE.md`.

### Maturity / limits to remember

- Not yet run on a phone; host JUnit/Robolectric tests cover the player/movie/OCR/crash/hang/
  report logic with synthetic frames and fixtures.
- The suite cannot cover Android-only glue: `DexClassLoader`, `SuiteActivity`/Compose on device,
  PixelCopy/pointer mapping (`PictureMapping`), watchdog process restarts, permissions, real
  device OCR speed, real GPU/media decode.
- Movie judgment is heuristic (Wine log + open files + picture); real codec/render bugs still
  need real runs / VNprobe / lab.
- Vertical Japanese menus are a weak OCR spot (vertical/staggered choice layouts are capped to
  weak score and need hover confirmation); `EngineSkip.TABLE` is empty, so the adaptive skip
  ladder learns per game instead.
- **Hidden schema risk:** app `testlab/{TestReport,Status,TestLabApi}.kt` duplicate suite report
  types without a contract check. When contracts change, keep both sides compatible and consider
  adding a shared fixture or moving schema constants into `SuiteApi.kt` (raise `VERSION`).

### Deferred cross-repo cleanups

- Suite `experimental` branch carries the updated contract fetch URL (`experimental`); merge
  it into suite `main` (owner call) so CI builds/publishes the new suite package.
- Decide whether the suite repo's `CLAUDE.md` becomes `AGENTS.md` (same migration as this repo).
- Add app-side suite-contract check in CI and a shared report-schema fixture if needed.

## Using both in a bug batch

1. Pick games from the public list (untested/broken/retest) and owner reports; do not test
   what host checks can answer.
2. Before any phone run, run `tools/agent/check-local.sh` plus any suite host tests and package
   checks from [`docs/VERIFICATION.md`](VERIFICATION.md).
3. Prepare **one** batch (one suite run, one VN at a time) and record its purpose per game.
4. After the batch, parse the exported report on the host, write the ledger entry (see
   `docs/VERIFICATION.md`), file fixes/tests, and let the owner publish selected entries to the
   public list after review.
