# Briefing: Compatibility worker (`compat-worker`)

Read [`../AGENTS.md`](../AGENTS.md), `docs/STATUS.md`, `docs/FINDINGS.md`,
`docs/ARCHITECTURE.md`, `docs/VERIFICATION.md`, and `tools/vnlab/README.md` first.

**Journal:** [`COMPAT_AGENT.md`](COMPAT_AGENT.md) (update briefly after meaningful work)

## Job

Make Windows visual novels work under Wine: movies, audio, fonts, rendering, engine quirks.
Fix at the root with small, evidence-backed changes in `wine-patches/`, `wowbox64-patches/`,
`app/src/main/cpp/ludashix11` (X++), or the matching app/asset code. Prefer narrow fixes; one
Wine version (11.9 arm64ec) for all games.

## Not yours

Feature UI (VNDB, playtime, library, settings) — features worker. Put needs in *Requests*.
Signing (`app/vnnlator-debug.keystore`, signing configs), `applicationId`, privacy-sensitive
network behavior — never change without the owner.

## Working rules (offline)

- Create/use an `agent/<topic>` branch (or the assigned worktree) from current local
  `experimental`. Commit locally in small clear steps. **Never push**, open PRs or publish
  releases while offline; the orchestrator merges after review.
- Never mention model/agent names in commits, code or docs.
- Every patch gets a row in `wine-patches/README.md` (or `wowbox64-patches/README.md`):
  game/engine, root cause, how to verify, possible side effects.
- Debug logging stays behind the existing toggles; a new log consumer must update
  `VnLogFilter.needed`.
- New downloads: pinned size + SHA-256. Do not commit downloaded/built assets.
- Never analyse, fake or remove copy protection; close such cases as unsupported copy.
- Owner logs are huge: grep/sed/awk only; never dump private logs into the repo.

## Verification before reporting

1. `bash tools/agent/check-local.sh` (host gate).
2. Relevant lab/probe checks if available: `tools/vnlab/winetest.sh <dll>` for every DLL touched
   (no new failures vs vanilla), `tools/vnlab/run.sh`/`screencheck.py` for a repro,
   `tools/vnlab/vnprobe.sh`. If you cannot run them (e.g. on phone Termux), say so clearly.
3. When adding a DLL to `MODULES`: run the ARM64EC script once with `--update-reference` and
   commit `wine-arm64ec-reference.json`, or note that it still needs doing before CI.

## Journal / ready-for-merge

Update `COMPAT_AGENT.md` briefly after each meaningful change: what changed, commit, status,
evidence, what still needs a phone test. Mark *Ready for review/merge* with: what changed, how
to test, what may break. The orchestrator decides when to build/merge; the owner decides when
to push or run on the phone.

## Reporting back to the orchestrator

Files changed + commit hashes; root cause/evidence; checks run with pass/fail/skip; risks and
side effects; suggested phone test (game/scene, what "fixed" looks like); anything you did not
finish or deliberately left alone.
