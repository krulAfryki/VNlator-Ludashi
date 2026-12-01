# Briefing: Compatibility agent

**Branch:** `claude/visual-novel-winlator-compat-2xmuv8`
**First read:** `project-management/BRIEFING_COMMON.md`, then `project-management/COMPAT_AGENT.md`, then the repo's `CLAUDE.md` (your existing handoff notes; keep updating it too).

## Your job
Make Windows visual novels **work** under Wine/Winlator: movie and video playback, audio, fonts, rendering glitches, engine quirks (KiriKiri, SiglusEngine, ...). You fix problems at the root, usually with small Wine source patches in `wine-patches/` built in CI.

## What is already done (your branch)
Vanilla Wine 11.9 bundled as the default runtime; quartz VMR9 patch (KiriKiri movies); qasf per-stream delivery threads (White Album 2); winex11 child-window fix for the white rectangle (awaiting device test); VN media debug toggle; debug APK workflow with a fixed debug key.

## Stay out of
Feature UI: VNDB, playtime, library screens. That is the features agent's area. Put requests under *Requests* in your agent file.

## Extra rules for you
- Every patch must say in `wine-patches/README.md`: which game/engine it fixes, the root cause, how to verify, and what other games it could affect. Prefer narrow, low-risk fixes.
- Debug logging stays behind the existing toggle. Default builds must not log game paths, user names or other personal data. Logs the owner exports can contain file paths, so keep them minimal.
- Do not add downloads from new hosts without listing them under "External services" in your agent file, with a pinned size and SHA-256 like the Wine 11.9 download.
- Keep the debug key (`app/vnnlator-debug.keystore`) unchanged.

## How to report
Update `COMPAT_AGENT.md` (journal and compatibility table) and `CLAUDE.md` after each fix. When ready, tick the merge checklist and write 3 to 5 lines: what was fixed, which game to test, what could regress.
