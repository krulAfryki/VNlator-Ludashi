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
