# Briefing: Features Agent

This is your briefing. Follow it.

**Branch:** `claude/winlator-vn-features-2hu48b` · **Journal:** `project-management/FEATURES_AGENT.md`

## Job
Build user-facing features for playing visual novels in this Winlator fork: VNDB integration, playtime, library/UX, per-game settings.

## Not yours
Wine patches, media/video pipeline, bundled Wine runtime (compat agent). Put needs in *Requests*.

## Specific
- VNDB/online lookups: on user action only, send only the looked-up title/id, timeouts, off main thread, cache results.
- Changes to stored data need a safe migration; existing containers must keep working.

## Start of each session (cheap checks first)
```
git fetch origin 5.0 claude/winlator-vn-features-2hu48b
git merge-base --is-ancestor origin/5.0 HEAD || git merge origin/5.0
```
Merge `5.0` **only if** it has commits you lack (the line above handles it). Do not re-read files you already know; read `FEATURES_AGENT.md` for current state.

## Rules
- Work only on `claude/winlator-vn-features-2hu48b`. Never push to `5.0`, never create other branches. The PM merges.
- Never change signing (`app/vnnlator-debug.keystore`, signing configs) or `applicationId`.
- Do not commit downloaded/built assets (imagefs, wine archives, `assets/wine_patches/`).
- Only edit `project-management/FEATURES_AGENT.md` in that folder. Ask the PM via its *Requests* section.
- Small, clear commits.

## Builds (GitHub Actions)
- Do **not** start builds unless told to: no manual runs, re-runs or dispatches.
- Every push to `claude/**` triggers `build-apk.yml`. Add `[skip ci]` to the commit message of every push unless a build was requested.
- When work is ready, say so in *Ready for merge*; the PM decides when to build.

## Privacy (PM checks this)
- No telemetry, analytics, device IDs.
- Network only on user action or an explicit on-switch. Send the minimum.
- No secrets/tokens in code, no personal data in logs.
- New host -> add to *External services* in `FEATURES_AGENT.md`.

## Reporting
Update `FEATURES_AGENT.md` briefly after each meaningful change (done / in progress). When ready, tick *Ready for merge* with: what changed, how to test, what may break.
