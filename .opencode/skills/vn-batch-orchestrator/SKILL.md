---
name: vn-batch-orchestrator
description: Orchestrate a VNlator bug-fix / compatibility batch end to end (owner logs → evidence → work packets → review → cross-fix conflict check → merge → checks → owner report). Use at the start of every batch of owner reports or logs.
---

# VNlator batch orchestrator

Operating manual: `AGENTS.md`, `project-management/AGENT_BRIEFING.md`,
`docs/VERIFICATION.md`, `docs/GIT_WORKFLOW.md`. This skill is the short, repeatable loop.

Hard rules: **offline/local only** (no `git push`, PRs, releases, CI builds unless the owner
explicitly asks); builds only in GitHub Actions; never change signing/keystore or
`applicationId`; no generated/downloaded assets, owner logs, screenshots or secrets in git;
no copy-protection work; no model/agent names in commits/code/docs; **one VN / one device run
at a time**; do not trust a subagent summary without reading its actual diff.

## 1. Intake (cheap evidence first)

- Owner logs arrive from `winlator/logs/<Shortcut_Name>/` (often 2–3 big `.txt` per game).
  Never read them whole and never copy them into the repo. First pass per game:
  ```sh
  python3 tools/agent/vnlog.py "<log-or-folder>"        # compact digest: header/config/errors/movies/perf/tail
  python3 tools/agent/vnlog.py "<log>" --sections errors,notable --top 30
  ```
  Fallback if the tool is missing: `grep -a -m1 "config:"`; `grep -aE "err:|warn:module|fixme:" | ...`; `grep -a "\[vnperf\]"`; `grep -aE "\[vndebug\]|\[locale\]|\[patches\]|import_dll|err:seh|quartz|winegstreamer|mf|DXVK|noexec"`.
  Details: skill `vn-log-triage`, doc `docs/LOG_TRIAGE.md`.
- Check `docs/STATUS.md` (game status + open work), `docs/FINDINGS.md` (already-known root
  causes), `~/projects/VNlator-Compatibility-list/tested.json` (read-only public list; only
  the owner's phone writes it), and `docs/TEST_QUEUE.md` when choosing what to test next.
- Also check the previous batch's ledger in `project-management/TEST_RUNS.md` and any
  open items already assigned in `docs/STATUS.md`.
- For each report record: game, engine, symptom, evidence lines (first occurrence + count),
  likely layer, cheapest test that could prove a fix.

## 2. Cluster into a batch

Group by **root cause/layer**, not by game:
- Wine media: DirectShow/quartz/VMR, Media Foundation/EVR, winegstreamer, qasf/wmvcore, MCI
- WoWBox64/FEX emulator (crash/exception/self-modifying code/threads/CPU feature)
- App/runtime: Wine patch overlay, WowBox64 selection, shortcut/container settings, DPI/screen
- X++ (native X server) drawing/input; Java X server gaps
- Fonts/locale (`gdi32`, `ntdll` locale byte patch, font aliases)
- App UI/features (library, VNDB, playtime, test-mode glue, CLI, logs)
- Test suite (movie detection, skip, choices, run/report) in `~/projects/VNlator-Test-Suite`
- Unsupported copy/protection/packer or missing original files: close or explain; do not chase.

Aim for batches verifiable by different checks (host/lab vs one phone run). If a report is
only a symptom without evidence that can be extracted, ask the owner for the one missing log
line/switch instead of guessing.

## 3. Split work into small packets and fan out

Create one worktree per independent packet from current `experimental`:

```sh
cd ~/projects/VNlator-Ludashi
git worktree add ../wt/<topic> -b agent/<topic> experimental
# suite repo:
cd ~/projects/VNlator-Test-Suite
git worktree add ../wt/suite-<topic> -b agent/suite-<topic> main
```

Rules:
- One writer per worktree; never let two subagents edit the same tree or the same files. If
  two fixes need the same file (e.g. suite `AutoPlayer.kt` or one Wine DLL) either put them in
  one packet or give each a narrow, non-overlapping region and merge in the orchestrator.
- Prefer small packets (each: one root cause or one subsystem); parallelise independent ones.
  Max 2–3 lab-heavy jobs; device tests never run in parallel (see `tools/agent/device-slot.sh`).
- Use the role agents: `compat-worker` (Wine/WoWBox64/media/fonts/X++), `features-worker`
  (app UI/features/test-mode glue), `general` (suite/tooling/queue research), `reviewer`
  (read-only risk review), `tester` (read-only verification planner/runner), `explore`
  (read-only search).
- Packet template (fill every field; never make the worker guess):
  ```
  Role: <agent>
  Worktree/branch: <absolute path> (branch agent/<topic>)
  Context: <batch id, symptom, owner evidence: log lines/lab results, relevant files/findings>
  Read: AGENTS.md, docs/STATUS.md, docs/FINDINGS.md (<section>), docs/ARCHITECTURE.md,
        project-management/BRIEFING_<ROLE>.md, relevant READMEs, and the matching skill
        (vn-log-triage / wine-patch-workflow / wowbox64-patch-workflow /
        vn-test-suite-workflow / vn-compat-queue).
  Task: <one concrete change or investigation>
  File ownership: OWN <files>; allowed minimal edits ONLY <...>; DO NOT touch <...>.
  Constraints: offline/no push; no signing/applicationId; no generated assets/logs/secrets;
        no copy-protection work; allow paths <...>; update only your journal.
  Verification: <exact checks: git diff --check, tools/agent/check-local.sh, lab/probe,
        UI shots, suite tests; state what cannot run on the phone>.
  Report: commits, files, evidence, checks run/results/skips, risks, phone-test need.
  ```

## 4. Review each return and check contradictions (mandatory)

For every finished worker:
1. `git log --oneline experimental..agent/<topic>` and
   `git diff experimental...agent/<topic>` — read the **whole diff**, not just the summary.
2. Verify evidence actually matches the claimed root cause; confirm no stray/generated files
   (`git status --short` in the worktree), no signing/applicationId/keystore change, no
   secrets/personal data, no copy-protection analysis, no model names.
3. Check fixes against **each other** before merging (this is where batches break):
   - **Same file/behaviour**: suite `AutoPlayer.kt` is touched by skip, movie-stop and choice
     fixes — merge, then read the combined file logic (order of checks in `step()`, whether
     `done` still fires, whether choice probing/clicking can race a movie/skip). Wine patches:
     same DLL/patch number/`MODULES` duplicates; README rows present.
   - **Shared constants/defaults**: `SuiteApi.kt` byte-identical in both repos (`cmp`),
     version rules; `HostGameImpl.SETTINGS`/`Shortcut` extras/`default` migration keys;
     `VnLogFilter.needed` for any new log consumer; log switches restore list; string
     resources in all three locales (`test_locales.py`); `wine-arm64ec-reference.json` when
     adding a DLL; manifest components/permissions/service names.
   - **Behaviour conflicts**: one fix must not undo another (e.g. skip clicking during a movie,
     choice detection picking UI buttons, movie stop before the 1-minute opening-movie rule,
     a shortcut setting reset by the test suite, API contract app vs suite).
   - **Tests**: every changed behaviour has a test/lab evidence or a named phone plan; no
     test was silently deleted/weakened.
4. Ask `reviewer` for risky changes (native/Wine patches, workflows, privacy/network,
   migrations, signing, large behavioural changes) with the branch diff and your notes. Send
   fixes back to the same worker; re-read the new diff.

## 5. Integrate locally

```sh
cd ~/projects/VNlator-Ludashi
git switch experimental
git merge --no-ff agent/<topic> -m "Merge agent/<topic>: <summary>"
bash tools/agent/check-local.sh
```

- Prefer `VNLATOR_SUITE_REPO`/`VNLATOR_LIST_REPO` env pointing at the sibling clones when
  running from a worktree; from the main checkout the defaults find them.
- Resolve conflicts yourself; never leave `experimental` broken. If a merge goes wrong, fix on
  a new branch or reset to the last good local commit (offline, coordinate with owner).
- Merge suite branches locally into the suite repo's `main` the same way, and merge app-side
  glue into `experimental` in the same batch (contract byte-comparison must pass).
- Remove merged worktrees/branches (`git worktree remove ../wt/<topic>`, `git branch -d agent/<topic>`).
- Update shared memory in an integration commit: `docs/STATUS.md` (game table/open work),
  `project-management/TEST_RUNS.md` (device/lab batch entry), role journal
  (`COMPAT_AGENT.md`/`FEATURES_AGENT.md`/`PM_LOG.md`), `docs/FINDINGS.md` for durable evidence,
  `docs/ARCHITECTURE.md` when a feature/file owner changed, `docs/TEST_QUEUE.md` when games
  were tested.

## 6. Verify as a batch (cheapest first)

1. `bash tools/agent/check-local.sh` (host gate: locale, Python tests, suite contract,
   compatibility list check; optional javac tests).
2. UI changes: render local Robolectric screenshots (`bash tools/agent/ui-shots.sh --label <v>`),
   report PNG/index paths; never commit `artifacts/`.
3. Suite changes: run suite host tests when a toolchain is available (see
   `vn-test-suite-workflow`), or state NOT RUN with reason.
4. Wine/WoWBox64: lab/probe only on a Linux host (`tools/vnlab`, CI); phone Termux cannot run
   the lab. Record real commands/results; never claim a skipped check passed.
5. Phone only for what static/host/lab cannot prove. Acquire the slot first
   (`bash tools/agent/device-slot.sh acquire "<batch>"`), use one suite run/batch with ≤20
   games in one ordered plan, release the slot afterwards. With the app CLI built, drive it
   via `python3 tools/agent/vncli.py` (skill `termux-app-cli`). Never launch two VNs.
6. Record the batch in `project-management/TEST_RUNS.md`.

## 7. Report to the owner (exact format)

```
Batch: <id/title>            State: integrated on local experimental (not pushed)
Commits: <hashes + one-line subject>
Subagent work: <role → result>
Changes: <what changed, files/areas>
Evidence: <log lines, lab/probe results, findings links>
Tests run: <command → pass/fail/skipped reason>
Needs phone test: <game/scene, what "fixed" looks like, one batched run plan>
Risks / open: <known risks, follow-ups, deliberately not done>
Next: <next batch or decision needed from owner>
```

Include what you rejected or fixed yourself, and what still needs an APK build (builds only
when the owner asks). Stop and ask the owner before: pushing/publishing, CI builds,
signing/applicationId, new dependencies/services/network behaviour, privacy changes,
scheduling/automation, deleting historical branches/docs, or any copy-protection work.
