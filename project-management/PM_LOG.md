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
