# Merge plan (local offline phase)

`experimental` is the local integration/future-main branch. Topic work lives on
`agent/<topic>` branches/worktrees and is merged by the orchestrator only. Full rules:
[`../docs/GIT_WORKFLOW.md`](../docs/GIT_WORKFLOW.md).

Per merged packet:

- [ ] Worker reported: commits, evidence, tests run/results/skips, risks, phone-test needs.
- [ ] Orchestrator read the actual diff (`git diff experimental...agent/<topic>`).
- [ ] `reviewer` subagent approved risky changes (native/Wine/CI/privacy/migrations) or
      findings were fixed/re-checked.
- [ ] No conflicts with local `experimental`; no signing/applicationId/generated-asset changes.
- [ ] `bash tools/agent/check-local.sh` passes on the integration result.
- [ ] Docs/journals updated (`docs/STATUS.md`, role journal, `docs/FINDINGS.md` if durable).
- [ ] Merged locally with `git merge --no-ff agent/<topic>`; worktree/branch cleaned up.
- [ ] Logged in `PM_LOG.md` and reported to the owner (not pushed).
