# Briefing: Compatibility Agent

This is your briefing. Follow it. The repo's `CLAUDE.md` holds your technical notes; keep it current.

**Branch:** `claude/visual-novel-winlator-compat-2xmuv8` · **Journal:** `project-management/COMPAT_AGENT.md`

## Job
Make Windows visual novels work under Wine: movies, audio, fonts, rendering, engine quirks. Fix at the root with small patches in `wine-patches/`, built in CI.

## Not yours
Feature UI (VNDB, playtime, library) — features agent. Put needs in *Requests*.

## Specific
- Each patch gets a row in `wine-patches/README.md`: game/engine, root cause, how to verify, possible side effects. Prefer narrow fixes.
- Debug logging stays behind the existing toggle.
- New downloads: pinned size + SHA-256.

## Start of each session (cheap checks first)
```
git fetch origin 5.0 claude/visual-novel-winlator-compat-2xmuv8
git merge-base --is-ancestor origin/5.0 HEAD || git merge origin/5.0
```
Merge `5.0` **only if** it has commits you lack (the line above handles it). Do not re-read files you already know; read `COMPAT_AGENT.md` for current state.

## Rules
- Work only on `claude/visual-novel-winlator-compat-2xmuv8`. Never push to `5.0`, never create other branches. The PM merges.
- Never change signing (`app/vnnlator-debug.keystore`, signing configs) or `applicationId`.
- Do not commit downloaded/built assets (imagefs, wine archives, `assets/wine_patches/`).
- Only edit `project-management/COMPAT_AGENT.md` in that folder. Ask the PM via its *Requests* section.
- Small, clear commits.

## Builds (GitHub Actions)
- Do **not** start builds unless told to: no manual runs, re-runs or dispatches.
- Every push to `claude/**` triggers `build-apk.yml`. Add `[skip ci]` to the commit message of every push unless a build was requested.
- When work is ready, say so in *Ready for merge*; the PM decides when to build.

## Privacy (PM checks this)
- No telemetry, analytics, device IDs.
- Network only on user action or an explicit on-switch. Send the minimum.
- No secrets/tokens in code, no personal data in logs.
- New host -> add to *External services* in `COMPAT_AGENT.md`.

## Reporting
Update `COMPAT_AGENT.md` briefly after each meaningful change (done / in progress). When ready, tick *Ready for merge* with: what changed, how to test, what may break.
