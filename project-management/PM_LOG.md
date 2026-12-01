# PM Log

Newest entries at the bottom. Format: `date – action – result`.

## 2026-12-01

- Set up `project-management/` folder with README, logs and per-agent docs.
- Surveyed repo state:
  - Default branch: `5.0` (head `9ac5a09`).
  - `claude/visual-novel-winlator-compat-2xmuv8` – 8 commits / 23 files ahead of `5.0` (Wine 11.9 bundling, quartz/qasf patches, debug-signing key, CI debug APK workflow).
  - `claude/winlator-vn-features-2hu48b` – already contains the compat branch (merged in at `0f75276`) plus VNDB tab, playtime dialog, Wine font/anti-aliasing setup; 39 files / ~2.9k lines ahead of `5.0`.
- Existing CI: `build.yml` (APK artifact), `native-x11-test.yml`, `steam-port.yml`.
- **Waiting on:** owner to brief the two agents; then first review + merge.

- Owner decisions: RCs must use a real release signing key; privacy review of the code is a PM responsibility (fix what is found); `5.0` is the main branch and the PM may push docs there; do not merge agent branches yet; no extra branches; wanted: a way to update debug builds in place.
- Owner asked to **pause code review** until setup is finished. A few code edits started by mistake were reverted before commit; nothing in app code was changed.
- Updated `RELEASE_PROCESS.md`, `REVIEW_CHECKLIST.md`, `ISSUES.md` with the above.
- Wrote `BRIEFING_COMMON.md`, `BRIEFING_FEATURES.md`, `BRIEFING_COMPAT.md` for the owner to hand to the agents.
- Answered owner question on debug <-> release updates (see RELEASE_PROCESS.md).
