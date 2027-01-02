# VNlator agent guide (read first)

This file is the entry point for every agent working on **VNlator-Ludashi** (OpenCode/DeepSeek or
any other coding agent). It replaces the old `CLAUDE.md`. The technical knowledge was split into
focused reference docs so you do not need to load a 120 KB monolith.

**Read in this order:** this file, [`docs/STATUS.md`](docs/STATUS.md) (current state/open work),
then only the reference docs relevant to your task. The full orchestration process for the main
agent is in [`project-management/AGENT_BRIEFING.md`](project-management/AGENT_BRIEFING.md).

## Project in one screen

VNlator is a fork of Winlator Ludashi: an Android app that runs Windows visual novels through
Wine 11.9 + Box64/FEXCore + our native X server "X++". The goal is that visual novels just work:
movies play, Japanese text renders, games start with minimal per-game fiddling.

- The owner works from an Android phone through Termux/scrcpy; the app is built and tested on
  the phone and through GitHub Actions. **Builds happen in GitHub Actions, never on the phone.**
- Wine patches, VNprobe and WoWBox64 are published as rolling updates; most compatibility fixes
  need **no new APK**. App code changes (Java/Kotlin/C++ in `app/`) need an APK build.
- Guiding rule: patch a strong base with small, evidence-backed fixes in `wine-patches/`; do not
  switch Wine versions per game or bundle other projects.
- The owner tests games on the phone. Logs arrive as large `.txt`/`.zip` files; use `grep`/`sed`/
  `awk`, never read them whole. Start with `python3 tools/agent/vnlog.py <log-or-folder>`
  (`docs/LOG_TRIAGE.md`).
- **Project skills** live in `.opencode/skills/<name>/SKILL.md` (auto-loaded by OpenCode). Before
  a task, read the matching skill: `vn-batch-orchestrator`, `vn-log-triage`,
  `wine-patch-workflow`, `wowbox64-patch-workflow`, `vn-test-suite-workflow`,
  `vn-compat-queue`, `termux-app-cli`. When a skill disagrees with `AGENTS.md`/`docs/`, the docs
  win and the skill should be fixed.
- Next test candidates live in `docs/TEST_QUEUE.md` / `docs/test-queue.json`
  (`python3 tools/agent/test_queue.py summary`). The app can be driven from Termux (switch
  Settings → Logs → "Termux automation CLI") with `python3 tools/agent/vncli.py` (see
  `docs/TERMUX_CLI.md`).

## Reference docs (authoritative unless a newer explicit owner order says otherwise)

| Doc | What it covers |
|---|---|
| [`AGENTS.md`](AGENTS.md) | Rules, repo map, workflow summary (this file) |
| [`docs/STATUS.md`](docs/STATUS.md) | Game status table, open work, VN report debug checklist — update it |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Map of every VN-specific feature/patch to its code |
| [`docs/FINDINGS.md`](docs/FINDINGS.md) | Evidence-backed findings behind the patches |
| [`docs/VERIFICATION.md`](docs/VERIFICATION.md) | Test/verification ladder and batch device testing |
| [`docs/GIT_WORKFLOW.md`](docs/GIT_WORKFLOW.md) | Branching, commits, worktrees, review, clean-state rules |
| [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md) | Compatibility list and test-suite contracts/checks |
| [`project-management/AGENT_BRIEFING.md`](project-management/AGENT_BRIEFING.md) | Main-agent orchestration briefing |
| `project-management/BRIEFING_*.md`, `*_AGENT.md` | Role briefings and journals |

Historical documents (`project-management/PLAN_*`, `NIGHT_*`, `SWEEP_*`, `EXPERIMENTAL.md`,
`COMPAT_TEST_MODE.md`, deep `tools/vnlab/research/**`) are **evidence/context, not instructions**.
They may mention old branches such as `claude/*` or `ccr-*`; those are legacy and must not be
used for new work. If a historical doc conflicts with this file, follow this file and tell the
orchestrator.

## Hard rules (non-negotiable)

1. **Online since 2027-01-02 (experimental branch only).** Work lands on local `experimental`
   (and short-lived `agent/<topic>` branches) and may be pushed to `origin/experimental` when
   the owner asks; do not push `main`, other branches, open PRs, publish releases or start
   remote workflows unless the owner explicitly asks. OpenCode's project config denies
   `gh pr create`/`gh release *`; do not bypass. The suite repo keeps its work on its
   `experimental` branch until the owner merges/publishes.
2. **Builds only in GitHub Actions.** Never try to build the APK on the owner's phone. If a
   build is needed, say so in *Ready for build* / your report; the owner or orchestrator decides.
3. **Never change signing** (`app/vnnlator-debug.keystore`, signing configs) or `applicationId`.
4. **Never commit generated/downloaded assets** (`imagefs*`, `wine-*.tar.xz`, `assets/wine_patches/`,
   `assets/vnprobe/`, `assets/dxvk-*.tzst`, `assets/shadercache/`, models, clips, APKs, build
   output, logs, screenshots). They are fetched/built in CI or belong on the owner's phone only.
5. **Privacy:** no telemetry/analytics/device IDs; network only on user action or an explicit
   off-by-default switch; send the minimum data; no secrets/tokens/personal data in code, logs or
   docs. Record new hosts in the role journal's *External services*.
6. **Protection:** never analyse, fake or remove copy protection. `core/Protection.kt` only
   informs. Close such issues as unsupported copy instead.
7. **Owner logs are huge** (often 1–50 MB): use `grep`/`sed`/`awk`; never open them whole. Do not
   paste private data into the repo.
8. **One VN / one device run at a time.** Only one visual novel can run on the owner's phone at
   once. Batch bugs and fixes; verify with the cheapest checks first; request a single device
   batch run only when static/lab checks cannot answer the question. See
   [`docs/VERIFICATION.md`](docs/VERIFICATION.md).
9. **No scheduling/automation** unless the owner asks. The old hourly compatibility swarm is
   disabled; do not recreate it.
10. **Update the shared memory** when you learn or fix something meaningful: `docs/STATUS.md`
    (Status / Open work), `docs/FINDINGS.md` for durable evidence, your role journal in
    `project-management/`, and `docs/ARCHITECTURE.md` when behaviour/file ownership changes.
    Keep entries short and factual; do not rewrite history docs.

## Repo map (where things live)

| Path | What |
|---|---|
| `app/` | Android app: Java/Kotlin sources, JNI/native C/C++ (`app/src/main/cpp`, `ludashix11` = X++), assets, unit tests |
| `wine-patches/` | Wine 11.9 source patches, one directory per DLL; `wine-patches/README.md` is the patch table |
| `wine-patches-unix/`, `wine-unix-patches/` | Unix-side patch sources |
| `wowbox64-patches/` | Patched WoWBox64 patch series and README |
| `tools/vnlab/` | Linux VN lab: Wine 11.9 + patches on Xvfb, `run.sh`, `winetest.sh`, `vnprobe.sh`, `screencheck.py`, repros and research |
| `tools/vnprobe/` | Windows VN compatibility/API test app (`vnprobe.exe` / `vnprobe64.exe`) and engine call-sequence docs |
| `tools/winref/` | Windows reference runs for comparing real Windows vs our Wine |
| `tools/devicetest/` | Android emulator/device smoke tests (`smoke.py`, `device.py`, `fake_adb.py`) |
| `tools/agent/` | Local helper scripts for agents: `check-local.sh`, one-device-slot lock, UI screenshot runner/setup, `vnlog.py` (log digest), `vncli.py` (Termux app CLI client), `test_queue.py` (testing queue checker/summary). README there. |
| `docs/UI_SCREENSHOTS.md` | Local Robolectric UI screenshots (`VN_SHOTS`) for reviewing UI changes before an APK build |
| `docs/LOG_TRIAGE.md`, `docs/TERMUX_CLI.md`, `docs/TEST_QUEUE.md` | Log digest workflow, Termux app automation CLI, 125-game test queue |
| `.opencode/skills/` | Project skills for orchestrator/workers (batch loop, log triage, patches, suite, queue, Termux CLI) |
| `app/src/test/java/com/winlator/cmod/UiShots.kt` | Test helper: `capture(view/activity, name)` saves a PNG when `VN_SHOTS` is set |
| `tests/` | Host Python tests for pure Java helpers (`test_reg_import.py`, `test_reg_path_fix.py`, FEX env defaults) |
| `app/src/test/` | JVM/Gradle unit tests, Compose screenshot tests, `scripts/test_locales.py` |
| `.github/workflows/`, `.github/scripts/` | CI: APK, Wine patches, VNprobe, WoWBox64, ARM/FEX lab, device test, Windows reference |
| `docs/` | Current reference docs (architecture, findings, status, verification, git, integrations) |
| `project-management/` | Orchestrator briefing, role briefings/journals, merge/review/release rules, historical plans |
| `app/src/main/java/com/winlator/cmod/suite/` | App side of the test-suite contract/runtime (`SuiteApi.kt` must match the suite repo byte-for-byte) |
| `app/src/main/java/com/winlator/cmod/testlab/` | Compatibility-list sync/publish and test-mode glue |

## Agent team and loop

Project config (`opencode.jsonc`) makes `orchestrator` the default primary agent. It can launch
these project subagents (definitions in `.opencode/agents/`):

| Agent | Mode | Job |
|---|---|---|
| `orchestrator` | primary | Batch triage, delegation, review, integration, verification, owner report |
| `compat-worker` | subagent | Wine/WoWBox64/media/fonts/X++ compatibility fixes and lab evidence |
| `features-worker` | subagent | App UI/features: VNDB, playtime, library, settings, data migration |
| `reviewer` | subagent | Read-only second-pass review of diffs, risk, privacy, tests |
| `tester` | subagent | Plans/runs the verification ladder and one-device batch plan; read-only for app code |

The built-in `explore` subagent is available for read-only codebase searches. Give every
subagent a self-contained packet: goal, relevant files/logs, hypothesis, constraints, allowed
paths, verification, report format. Never let two subagents edit the same worktree.

**Default batch loop (bug batches, minimal VN launches):**

1. **Intake & cluster** — collect owner reports/logs/tests; group by symptom/root cause/layer
   (Wine media, audio, emulator, X++, app UI, protection/not-supported). Produce a numbered batch.
2. **Cheap evidence first** — grep logs, map to code/findings, reproduce in VN lab / VNprobe /
   host tests where possible. Do not ask for a phone run yet.
3. **Plan work packets** — split into independent `agent/<topic>` tasks; state acceptance tests
   and which checks can run locally vs. need CI/device.
4. **Fan out** — launch workers in parallel (max 2–3 lab-heavy jobs; respect the lab's 4-core
   limit) and let them commit on their own worktree branches.
5. **Review & integrate** — orchestrator reads every diff, asks `reviewer` for risky changes,
   merges locally into `experimental`, resolves conflicts, runs checks.
6. **Verify as a batch** — cheapest checks first; if a device run is needed, acquire the single
   device slot (`tools/agent/device-slot.sh`), prepare one build + one ordered test plan that
   covers several fixes/games in one session, then have the owner run it (or use the test
   suite/device-test workflow when available). Release the slot afterwards.
7. **Report to owner** — what changed, evidence, exact tests run/results, what still needs a
   phone test, risks, commits, next batch. Update status/journals.

## Verification in one glance

Cheapest first (details and commands in [`docs/VERIFICATION.md`](docs/VERIFICATION.md)):

1. `git diff --check` + `bash tools/agent/check-local.sh` (host Python tests, locale test,
   suite-contract byte comparison, compatibility-list `check.py`, optional javac tests).
2. **UI changes: render local screenshots before an APK build** —
   `bash tools/agent/ui-shots.sh --label <variant> <TestClass>` (or no test filter for the
   built-in `VN_SHOTS` suite). PNGs + `index.html` land in `artifacts/ui-shots/<label>/`
   (gitignored). Add/extend a Robolectric screenshot test using `UiShots.capture(...)` for new
   UI, and report the PNG paths/index to the owner before finalizing or offer multiple labelled
   variants. Details: [`docs/UI_SCREENSHOTS.md`](docs/UI_SCREENSHOTS.md).
3. Targeted code reading + existing CI jobs' logic. Full Gradle/Android tests still run in CI;
   the local screenshot subset works on this phone through the Debian proot toolchain set up by
   `tools/agent/setup-ui-tests.sh`.
4. X++ host tests (only where cmake/build host exists) or the CI `x11-host-tests` job.
5. VN lab (`tools/vnlab`), `winetest.sh`, `vnprobe.sh` for Wine/API/media behaviour (Linux host,
   no GPU/emulator/X++).
6. VNprobe on device / test-suite host unit tests / suite package checks for app+suite changes.
7. **One batched phone run** (via the owner, or the device-test workflow/emulator when online)
   for things only the phone can prove (Touch/input, GPU/driver, full APK flows, real VN).
8. CI build/publish only when the owner requests it (offline now).

## Git and integrations summary

- Commit locally on `agent/<topic>`, merge into local `experimental` via the orchestrator.
  Details: [`docs/GIT_WORKFLOW.md`](docs/GIT_WORKFLOW.md).
- Compatibility list (`krulAfryki/VNlator-Compatibility-list`): public `tested.json` + `reports/`;
  validate with `python3 ../VNlator-Compatibility-list/check.py` when the sibling clone exists.
  Never write the public list from an agent; only the owner's phone writes it.
- Test suite (`krulAfryki/VNlator-Test-Suite`): `SuiteApi.kt` in the app and suite repo must be
  byte-for-byte identical; changing it raises `SuiteApi.VERSION` in both. Check with
  `cmp` (see [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md)).
- Sibling clones for local work are expected at `~/projects/VNlator-Compatibility-list` and
  `~/projects/VNlator-Test-Suite`; repo-local checks skip gracefully if they are absent.

## Report format to the owner (orchestrator's final message)

```
Batch: <id/title>            State: integrated on local experimental (not pushed)
Commits: <hashes + one-line subject>
Subagent work: <role → result>
Changes: <what changed, files/areas>
Evidence: <log lines, lab/probe results, findings links>
Tests run: <command → pass/fail/skipped reason>
Needs phone test: <game/scene, what "fixed" looks like, one batched run plan>
Risks / open: <known risks, follow-ups, what was deliberately not done>
Next: <next batch or decision needed from owner>
```
