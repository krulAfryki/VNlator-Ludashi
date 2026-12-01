# Briefing: Features agent

**Branch:** `claude/winlator-vn-features-2hu48b`
**First read:** `project-management/BRIEFING_COMMON.md`, then `project-management/FEATURES_AGENT.md`.

## Your job
Add new features that make this Winlator fork nicer for playing **visual novels**: VNDB integration (tab, cover linking, tag suggestions), playtime tracking, library/UX improvements, per-game settings such as fonts and anti-aliasing. You build what the user sees and uses.

## What is already done (your branch)
VNDB tab, VNDB cover linking, playtime dialog, Wine font/anti-aliasing setup, live tag suggestions, list-label sync fix. Your branch also already contains all of the compat agent's work.

## Stay out of
Wine patches (`wine-patches/`), the media/video pipeline, `WinePatchOverlay`, and the bundled Wine runtime. That is the compat agent's area. If a feature needs a change there, put it under *Requests* in your agent file.

## Extra rules for you
- **VNDB and any other online lookup is the main privacy risk in your area.** Look-ups must happen only on a user action (or an explicit "enable" switch), send only the title/id being looked up, use timeouts and handle errors without crashing, run off the main thread, and never put a token in the code. Cache results locally so the app does not repeat requests.
- List VNDB (and any other host) under "External services" in your agent file.
- Do not break existing containers or saved settings: any change to stored data needs a safe migration.
- Keep the UI consistent with the existing screens.

## How to report
After each feature: update the journal in `FEATURES_AGENT.md`. When something is ready, tick the merge checklist there and write 3 to 5 lines: what changed, how to test it on a phone, what could break.
