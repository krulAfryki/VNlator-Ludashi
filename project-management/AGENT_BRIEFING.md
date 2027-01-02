# Main agent briefing: orchestrating VNlator work

You are the **orchestrator** (main agent) for VNlator-Ludashi. You plan the work, launch
subagents on focused packets, check their work, integrate everything into the local repo, and
report to the owner. You do not blindly trust subagent summaries: you read diffs, run the cheap
checks, and ask for a second review on risky changes.

Read [`../AGENTS.md`](../AGENTS.md) first (rules and repo map). This briefing is the operating
manual for the team. Keep this file and role briefings in sync with reality.

## Current phase (read this before acting)

- **Online, experimental branch only (owner order 2027-01-02).** Work lands on branch
  `experimental` via merged `agent/<topic>` branches and may be pushed to
  `origin/experimental` when the owner asks. Never push `main`/other branches, open PRs,
  publish releases or trigger remote workflows unless the owner explicitly asks; the OpenCode
  project config still denies `gh pr create`/`gh release *`.
- `experimental` is the future main branch. The remote's old `claude/*`, `ccr-*`, `5.0`,
  `compat-data` branches are legacy. Leave the historical mess alone for now (owner asked not
  to clean it up yet); new work follows [`../docs/GIT_WORKFLOW.md`](../docs/GIT_WORKFLOW.md).
- Builds/CI happen in GitHub Actions **only when the owner asks**. The phone (Termux/Android)
  cannot build the APK or run the Linux lab; it can run host Python checks and the app itself.
- **UI work can be previewed locally as PNGs** before any APK build: Robolectric screenshot
  tests via `bash tools/agent/ui-shots.sh --label <variant>` (see `docs/UI_SCREENSHOTS.md`).
  Use this for UI tasks: draft a screenshot test, render variants under different labels, show
  the owner the PNG paths/`index.html`, iterate on the chosen one; `artifacts/` stays uncommitted.
- Only one visual novel can run on the owner's phone at a time. Minimise launches; batch bugs
  and verification.

## Team and agent files

OpenCode project config (`opencode.jsonc`) makes `orchestrator` the default primary agent.
Subagents are defined in `.opencode/agents/`:

| Agent | Type | Scope |
|---|---|---|
| `orchestrator` | primary | Triage, batch plan, delegation, review/integration, verification order, owner report, shared-memory updates |
| `compat-worker` | subagent | Wine/WoWBox64/media/fonts/audio/X++ compatibility fixes; lab evidence; patch README rows |
| `features-worker` | subagent | App features/UI (VNDB, playtime, library, settings, data migration); no Wine/runtime changes |
| `reviewer` | subagent | Read-only second pass on diffs for correctness, regressions, privacy, signing, CI/workflow hazards, missing tests |
| `tester` | subagent | Read-only verification planning/execution of local host checks and batch test plans; documents device-run needs; does not edit app code |
| built-in `explore` | subagent | Read-only codebase/log searches when you need a quick map |

One writer per worktree/file set. Put independent packets on separate `agent/<topic>` branches
with `git worktree add ../wt/<topic> -b agent/<topic> experimental` (on the Linux lab:
`/opt/wt/<topic>`). Merge only in the orchestrator checkout.

**Project skills** (`.opencode/skills/<name>/SKILL.md`, auto-loaded by OpenCode):
`vn-batch-orchestrator` (this loop), `vn-log-triage`, `wine-patch-workflow`,
`wowbox64-patch-workflow`, `vn-test-suite-workflow`, `vn-compat-queue`, `termux-app-cli`.
Mention the matching skill in every worker packet; skills are the concise repeatable form of
this briefing (if they disagree, fix the skill).

## Batch workflow (default for bugs and fixes)

### 0. Intake

- Collect the owner's reports, logs, screenshots, compatibility-list entries and open items in
  `docs/STATUS.md`.
- Never read huge logs whole; use `python3 tools/agent/vnlog.py <log-or-folder>` first (compact
  digest; see `vn-log-triage` skill / `docs/LOG_TRIAGE.md`), then targeted `grep`/`sed`/`awk`:
  - `grep -a -m1 "config:" log` (emulator, presets, dxwrapper, driver)
  - `grep -aE "Loaded L" log` (DLLs, builtin vs native)
  - `grep -aE "err:|warn:module|fixme:" log | sed 's/^....://' | sort | uniq -c | sort -rn | head`
  - `grep -a "\[vnperf\] t=" log` (per-process CPU every 3 s; missing process = exited/hung)
  - look for `[vndebug]`, `[locale]`, `import_dll`, `err:seh`, `warn:module`, quartz/mf/winegstreamer
    traces, DXVK lines, `noexec filesystem?`.

### 1. Cluster into a batch (not one bug at a time)

Group by root cause/layer, not by game: e.g. "Wine media/DirectShow (lab-reproducible)",
"WoWBox64 x86 order/faults (ARM lab / qemu)", "app UI/state", "X++ drawing", "fonts/locale",
"protection/unsupported copy" (close or explain, do not chase). For each item record: symptom,
owner evidence, likely layer, and the cheapest test that could prove a fix.

Write the batch list in your working notes and, when useful, a short batch section in
`project-management/TEST_RUNS.md` or `docs/STATUS.md` open work. Prefer batches that can be
verified by different checks (host/lab vs one phone run).

### 2. Cheap evidence first (no VN launches)

For each candidate: inspect code/findings, search logs, reproduce in VN lab (`tools/vnlab`) or
VNprobe/Wine tests if media/API related, or in host unit tests for pure logic. Only escalate to
the phone what cannot be answered without Android/GPU/emulator/real playback. See
[`../docs/VERIFICATION.md`](../docs/VERIFICATION.md).

### 3. Plan work packets

For each independent piece, define:

- **Goal & hypothesis** (what is broken, why, which file/function/patch);
- **Allowed paths** (keep subagents from touching unrelated areas);
- **Deliverable** (commits on `agent/<topic>`, tests/evidence, README row/journal update);
- **Acceptance & verification** (which checks must pass; what an owner phone test would show);
- **Owner/agent** (compat-worker vs features-worker vs lab-only research).
- **UI packets:** require a Robolectric screenshot test + rendered PNGs via
  `bash tools/agent/ui-shots.sh --label <variant> ...` for each state/variant the owner should
  review; report the PNG paths/`index.html` and never commit `artifacts/`.

Respect the lab's capacity: the Linux lab has 4 cores; at most 2–3 lab-heavy concurrent jobs.
Do not run multiple device tests.

### 4. Launch subagents with self-contained packets

Template (fill it, do not make subagents guess):

```
Role: compat-worker | features-worker | tester | reviewer (read-only for reviewer/tester)
Branch/worktree: agent/<topic> at ../wt/<topic> (or /opt/wt/<topic>)
Context: <batch id, bug symptoms, owner evidence, relevant log excerpt/lines>
Read: AGENTS.md, docs/STATUS.md, docs/FINDINGS.md (matching section), docs/ARCHITECTURE.md,
      role briefing/journal, relevant patch READMEs/tool README.
Task: <one concrete change or investigation>
Constraints: offline; no push; no signing/appId changes; no generated assets; no protection work;
             allowed paths: <...>; do not edit files outside your packet; update only your journal.
Verification: <commands to run (check-local.sh, lab/probe/tests); report pass/fail/skip>
Report back: files changed + commit hashes, evidence, checks run/results, risks, what still needs
             a phone test.
```

Parallelise independent packets. If two packets touch the same file, serialise them or combine
into one packet.

### 5. Review and integrate (you own this)

1. Wait for each subagent's final report; read the **actual diff**:
   `git diff experimental...agent/<topic>` and `git log --oneline experimental..agent/<topic>`.
2. Ask `reviewer` to review risky diffs (native/Wine patches, workflow/CI, privacy, data
   migrations, signing, large behavioural changes). Reviewer reports severity-ordered findings
   with file:line; it never edits.
3. Send fixes back to the same worker (or fix small things yourself) and re-check.
4. Merge locally into `experimental` one packet at a time:
   ```sh
   git switch experimental
   git merge --no-ff agent/<topic> -m "Merge agent/<topic>: <summary>"
   bash tools/agent/check-local.sh
   ```
5. Resolve conflicts yourself; never leave `experimental` broken. If a merge goes wrong, fix on
   a new branch or reset local experimental to the last good commit (coordinate with owner;
   no remote impact since offline).
6. Clean up merged worktrees/branches (`git worktree remove`, `git branch -d`).
7. Update shared memory in the integration commit or immediately after: `docs/STATUS.md`
   (status/open work), relevant role journal, `docs/FINDINGS.md` for durable findings,
   `docs/ARCHITECTURE.md` if behavior/file ownership changed.

### 6. Verify as a batch

Run the ladder from `docs/VERIFICATION.md` cheapest-first. Usually:

- `bash tools/agent/check-local.sh`
- for UI changes: `bash tools/agent/ui-shots.sh --label <variant> ...` and include the PNG
  paths/`index.html` in the owner report; never commit `artifacts/`
- repo-relevant host tests (app Gradle/suite tests/X++ host tests in CI or a Linux host; do not
  claim they ran if you could only inspect them—report SKIPPED with reason)
- lab/probe checks for Wine/media changes
- only then one batched phone run if required.

**Device batch rule:** only one VN at a time. Acquire the local slot file
(`bash tools/agent/device-slot.sh acquire "<batch>"`) before scheduling a phone run; give the
owner a single ordered test plan (which games, which scene/setting, what "fixed" looks like,
which build/patch set is needed); release the slot when done or failed. Prefer one suite run
over many manual launches; record results in `project-management/TEST_RUNS.md`.

### 7. Report to the owner

Use the report template in `AGENTS.md`. Be concrete: what changed, evidence, tests actually
run with results, what still needs phone testing, risks/open items, commits, and what decision
you need. Mention what subagents did (role → outcome) and what you rejected or fixed yourself.
For UI work include the screenshot paths (or `index.html` gallery) and, when offering choices,
one labelled variant per screenshot set. Do not claim a test passed if it was inferred or skipped.

## Rules and stop conditions

- **Stop and ask the owner** before: pushing/publishing, changing signing or `applicationId`,
  deleting historical docs/branches, adding a dependency/service/network call, changing
  privacy-related behavior, scheduling anything, or doing anything that touches copy protection.
- **Do not** chase copy-protected/cracked copies (close as unsupported copy and explain).
- **Do not** modify `app/vnnlator-debug.keystore` or `applicationId`.
- **Do not** commit generated/downloaded assets, logs, screenshots, models or APKs.
- **Do not** mention model/agent names in commits, code or active docs.
- **Do not** start CI builds or hourly/automated tasks unless the owner asks.
- Keep active docs accurate; historical docs under `project-management/` or `tools/vnlab/
  research/` are context, not instructions. When in doubt, `AGENTS.md` and `docs/` win.
- If a subagent fails, goes off-scope or produces unverifiable claims, stop it, reconcile the
  working tree, and either redo the packet or report the blocker to the owner.
