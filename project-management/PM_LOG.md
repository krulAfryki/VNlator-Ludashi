# PM Log

Short entries, newest last. Only meaningful actions: merges, fixes, builds, RCs, decisions.

## 2026-12-01
- Created `project-management/` (logs, merge plan, release process, review checklist, agent briefings).
- Release signing: RCs use a real release key (secrets); debug builds keep the fixed debug key.
- Debug build of compat `b0e0530`: run #12 passed (artifact `VNnlator-debug-12`).
- Issue #1 (movie CPU ~60%) assigned to compat; HW decoding (`b0e0530`) dropped.
- Debug build of compat `cbe93a3`: run #13 passed (artifact `VNnlator-debug-13`).

## 2027-01-01 — offline rework to DeepSeek/OpenCode workflow
- Replaced `CLAUDE.md` with root `AGENTS.md` + `docs/{ARCHITECTURE,FINDINGS,STATUS,VERIFICATION,GIT_WORKFLOW,INTEGRATIONS}.md`.
- Added `opencode.jsonc` (default `orchestrator`, push denied while offline) and `.opencode/agents/{orchestrator,compat-worker,features-worker,reviewer,tester}.md`.
- Added `project-management/AGENT_BRIEFING.md`, `TEST_RUNS.md`, updated role briefings/checklists; archived stale plans/handoffs under `archive/` (not instructions).
- Added `tools/agent/{check-local.sh,device-slot.sh,README.md}`; updated branch references for CI/updater to `experimental`/`agent/**` (details in commit).
- Local-only: no pushes, no CI runs, no cleanup of stale branches/history.

## 2027-01-01 — local UI screenshot toolchain
- Set up local Robolectric UI screenshots on the phone: `tools/agent/setup-ui-tests.sh` (proot Debian JDK 21 + Android SDK 35 + Termux aapt2), `tools/agent/ui-shots.sh` (VN_SHOTS PNGs + `index.html` under gitignored `artifacts/ui-shots/<label>/`), `app/src/test/.../UiShots.kt` helper.
- Test deps: Robolectric 4.18.1 (Linux arm64 native graphics), Conscrypt 2.10.0 (linux-aarch_64 JNI); CI image cache updated for android-all `15-robolectric-14663667-2-i7`. Fixed missing `FileUtils` import in `RuntimeSettingsSupport.kt`.
- Verified: 10 default screenshot classes -> 42 PNGs pass locally; `docs/UI_SCREENSHOTS.md` documents usage/variants.
