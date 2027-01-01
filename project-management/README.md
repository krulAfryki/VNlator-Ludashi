# Project management (agent workspace)

Offline phase: `experimental` is the local integration/future-main branch; the orchestrator
merges reviewed `agent/<topic>` work into it. No pushes until the owner says so. See
[`../docs/GIT_WORKFLOW.md`](../docs/GIT_WORKFLOW.md).

| Role | Agent file | Briefing / journal |
|---|---|---|
| Orchestrator (main agent) | `.opencode/agents/orchestrator.md` | [`AGENT_BRIEFING.md`](AGENT_BRIEFING.md) / [`PM_LOG.md`](PM_LOG.md) |
| Compatibility worker | `.opencode/agents/compat-worker.md` | [`BRIEFING_COMPAT.md`](BRIEFING_COMPAT.md) / [`COMPAT_AGENT.md`](COMPAT_AGENT.md) |
| Features worker | `.opencode/agents/features-worker.md` | [`BRIEFING_FEATURES.md`](BRIEFING_FEATURES.md) / [`FEATURES_AGENT.md`](FEATURES_AGENT.md) |
| Reviewer | `.opencode/agents/reviewer.md` | read-only findings in the owner report |
| Tester | `.opencode/agents/tester.md` | [`TEST_RUNS.md`](TEST_RUNS.md) (orchestrator writes) |

Active process files: `AGENT_BRIEFING.md`, `BRIEFING_*.md`, `TEST_RUNS.md`,
`REVIEW_CHECKLIST.md`, `MERGE_PLAN.md`, `RELEASE_PROCESS.md`, `EXPERIMENTAL.md`.

Agents write only to their own journal (`COMPAT_AGENT.md`, `FEATURES_AGENT.md`), the test-run
ledger via orchestrator, and their scoped `docs/` updates. Historical plans, night/swarm logs,
issue lists and the old test-mode design are in [`archive/`](archive/) and are **not**
instructions. `wip/night-2026-12-24.bundle` is left untouched for the deferred cleanup pass
(see `docs/GIT_WORKFLOW.md`).
