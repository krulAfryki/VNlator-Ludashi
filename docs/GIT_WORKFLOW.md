# Git workflow and repo hygiene

This is the working agreement for the owner, the main (orchestrator) agent and all subagents.

## Current state (online since 2027-01-02, experimental branch only)

- `experimental` is the integration branch and the future `main` branch. Work lands there
  locally; pushing it to `origin/experimental` is allowed when the owner asks (this triggers
  the existing CI build on `experimental`).
- **Stay on `experimental` / `agent/<topic>`.** Do not push `main` or other branches, open PRs,
  publish releases or trigger remote workflows unless the owner explicitly asks. Project
  config denies `gh pr create`/`gh release *`; do not work around it.
- The suite repo mirrors this: its local work is pushed to the suite repo's `experimental`
  branch; merging that into suite `main` (which publishes `suite-latest`) is the owner's call.
  Its CI now fetches `SuiteApi.kt` from the app's `experimental` branch.
- The remote still has old `claude/*`, `ccr-*`, `5.0`, `compat-data` branches. They are legacy
  and are **not** cleaned up yet (owner's call). Do not use them as a model for new branches.
- Remaining owner tasks when ready: enable branch protection for `experimental` on GitHub,
  merge suite `experimental` → `main` to publish a new suite package, and retire old branches
  in a separate cleanup pass.

## Branch model

| Branch | Purpose | Who writes |
|---|---|---|
| `experimental` | Integration/main; always the best known state | Orchestrator only (merges reviewed work) |
| `agent/<topic>` | One short-lived work packet (a bug batch, a subsystem change, a doc rework) | One worker/subagent per branch |
| `worktree` copies | Parallel checkouts of `agent/<topic>` for subagents | One agent per worktree; never share a working tree |

Rules:

- Start every task from the current `experimental`: `git switch -c agent/<topic> experimental`.
- Use a separate `git worktree` per concurrently running subagent so two agents never edit the
  same files in one checkout:
  ```sh
  git worktree add ../wt/<topic> -b agent/<topic> experimental
  # when merged:
  git worktree remove ../wt/<topic>
  git branch -d agent/<topic>
  ```
  On the Linux lab the owner's convention is `/opt/wt/<name>`; on the phone use `~/wt/<name>`.
- Keep topic branches focused. If a batch has independent parts (Wine patch vs. X++ fix vs.
  docs), split into separate `agent/<topic>` branches and merge them one by one.
- Only the orchestrator merges into `experimental`. Workers never merge or rebase shared
  branches; if `experimental` moved, re-integrate in the orchestrator's worktree.
- Never force-push. Never rewrite commits that other agents or the owner may already have.

## Commit hygiene

- One logical change per commit. Subject in imperative mood, <= 72 chars; body explains why,
  evidence (log line, lab run, test) and what to verify.
- Do not mention model or agent names in commits/code/docs; use role names from
  `project-management/` if attribution is useful.
- Keep generated or downloaded files out: `imagefs*`, `wine-*.tar.xz`, `assets/wine_patches/`,
  `assets/vnprobe/`, `assets/dxvk-*.tzst`, `assets/shadercache/`, downloaded models/clips/APKs,
  build outputs, crash dumps, owner logs/screenshots. All belong outside git or in `.gitignore`.
- Do not mix formatting/renames with behaviour changes.
- Add `[skip ci]` to commit messages only when the push is online and a build is intentionally
  not wanted (docs/lab-only). Never add it when a Wine patch, WoWBox64, VNprobe, or app-source
  change should be built and published.
- Never change `app/vnnlator-debug.keystore`, signing configs, or `applicationId` without an
  explicit owner request; users would have to uninstall.
- No secrets, tokens, personal paths, e-mails, logs or game screenshots in the repo.

## Integration and review loop

1. Worker opens a work packet on `agent/<topic>` and commits small steps.
2. Worker reports: files changed, evidence, commands run, results, risks, what still needs a
   device run (see `AGENTS.md` reporting format).
3. Orchestrator reads the actual diff (`git diff experimental...agent/<topic>`), not only the
   summary, and asks the `reviewer` subagent for a second pass on risky changes.
4. Orchestrator checks the batch with the verification ladder in
   [`docs/VERIFICATION.md`](VERIFICATION.md) and, when a device run is needed, queues **one**
   batch run (one VN at a time).
5. Merge locally:
   ```sh
   git switch experimental
   git merge --no-ff agent/<topic> -m "Merge agent/<topic>: <batch summary>"
   bash tools/agent/check-local.sh
   ```
6. Update `docs/STATUS.md` (Status/Open work) and the role journal
   (`project-management/COMPAT_AGENT.md` / `FEATURES_AGENT.md` / `PM_LOG.md`) in the same
   integration pass, then remove the merged worktree/branch.
7. Report to the owner exactly what is now in local `experimental`, what was tested, and what
   still needs phone testing.

## Clean-state checklist (before every commit/merge)

- [ ] `git status -sb` shows only intended files; no untracked build/download/log leftovers.
- [ ] `git diff --check` passes (no whitespace errors).
- [ ] `bash tools/agent/check-local.sh` passes (or the skipped checks are named in the report).
- [ ] Changed behaviour has a test, lab evidence, or a documented manual verification step.
- [ ] Docs/status/journal updated when knowledge or open work changed.
- [ ] No signing-knob, app-id, secret, privacy or generated-asset violations.
- [ ] Commit message says why; no model names.

## Cleaning up the existing mess (deferred — do not do now)

The owner knowingly wants the historical mess kept for now: stale `claude/*`/`ccr-*` branches,
old plan/night/sweep docs, `project-management/wip/night-2026-12-24.bundle`, research notes and
older agent handoff files. When the owner asks for a cleanup pass, do it as its own reviewed
batch: archive/remove stale branches on the remote, move old docs into `docs/archive/`, delete
committed bundles, and only then simplify the root listing. Do not delete history or rewrite
shared branches.
