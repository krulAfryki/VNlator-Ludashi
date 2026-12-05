# Features Agent Journal

Keep entries short: what was done, commit, status.

## Done
- (pending test) Reading tab in VNDB screen; per-day tracking in `reading_stats` prefs via `ReadingStats.addTime` hook in `XServerDisplayActivity.savePlaytimeData`; dynamic theme options `WinlatorThemeType.DYNAMIC` / `DYNAMIC_LIGHT` / `DYNAMIC_DARK` (Android 12+); light-mode fixes: in-game sidebar `IngameSidebarTheme_DynamicLight/Dark` (values-v31 system palette), store screens follow the app scheme on light/Material You themes (`StoreStyle.kt`), library header/toolbar icons and orientation popup use theme colours (`WinlatorThemeManager.legacyColors` for Java views)
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- Merged compat branch (slim APK, store integrations removed, split CI, missing-runtime prompt). Store screens removed here too (`steam/*` incl. StoreStyle light-mode tweaks); VNDB "mark Playing" kept in XServerDisplayActivity without the Steam launch check.
- App updates now come from this repo's GitHub Actions (`core/ActionsUpdates.kt`: krulAfryki/VNlator-Ludashi, workflow `build-apk.yml`, artifact `VNnlator-debug-<run>`, via nightly.link; the APK follows the `claude/` branch it was built from, CI stamps `ACTIONS_BUILD` metadata in `app/build.gradle`). Stable channel hidden (`UpstreamUpdates.ACTIONS_ONLY`) until releases exist. nightly.link must be able to read this repo's artifacts (its GitHub App installed on the repo).
- Settings > Fonts: "Install font files…" (picked .ttf/.otf/.ttc kept in app files/fonts, installed into every container) and "Install now" (applies CJK fonts + settings to all containers).
- Subarashiki Hibi tiny, widely spaced text (owner, 2026-12-05): Noto CJK replaced MS Gothic/Mincho, but its line is ~1.45 em and its average width full-width, so engines that size by cell height / space by tmAveCharWidth shrank glyphs ~30%. Now MS Gothic/PGothic/UI Gothic/Mincho/PMincho (English + Japanese names) map to the metric-compatible IPA fonts (CI `fetch-ipa-fonts.sh`, pinned SHA-256, asset `fonts/ipafont.txz` ~8 MB, unpacked to files/ipafont); Meiryo/Yu/CJK faces stay on Noto. `WineRegistryEditor` now writes non-ASCII as Wine `\xNNNN` escapes. Owner to test Subahibi, Grisaia, Making Lovers.
- Text scaling dropped entirely (owner, 2026-12-05): per-game font scaling and the text magnifier (both versions: box zoom, then text detection + redraw) are removed; the magnifier jumped around on device. Don't re-add without an owner request.
- Touch areas + touch gestures in controls profiles (`05e2206`, untested). The per-game font scaling (gdi32 `WINE_VN_FONT_SCALE`) was reverted on owner request: it clipped text in engines with fixed line boxes.
- Reading tab (daily goal ring, totals, streaks, 7-day chart, ranking) and Material You "System colors" theme (auto/light/dark); light-mode fixes for sidebar, stores, library icons; owner checks the build

## External services (host: what is sent)
- api.vndb.org: search text/filters, VN ids, tag search; with a user-pasted API token (stored app-private, never logged) for list read/write. Only on user action, except the opt-in (off by default) "mark as Playing on launch" switch.
- images.vndb.org: cover image download (user action: link game / match library). Bulk "match covers" sends each unlinked game's title to api.vndb.org, button press only.

## Requests for PM / compat agent
- Owner dropped the in-app VNDB play time vote form (low priority); Playtime dialog keeps Copy time / Open on VNDB.

## Ready for merge
- [ ] re-ready after owner tests Reading tab + System colors theme. Previous batch: owner tested on device: VNDB search/list/labels/tags work.
  - What changed: VNDB tab (token login, filtered search with live tag suggestions, list editing, log by id), library menu Playtime + VNDB link/cover tiles, optional auto "Playing" label, CJK font install + font anti-aliasing (Settings > Fonts and text).
  - How to test: VNDB tab > Account, paste token; search, open a VN, set a label and save, check it on vndb.org. Library > menu > VNDB links a game and downloads its cover. Start a VN with text drawn by Windows and compare text rendering.
  - May break: font setup copies Noto CJK (about 20-40 MB) into each container on first launch; touches Settings screen, bottom nav (5 items), library item menu, XServerDisplayActivity startup.
  - Not included: in-app VNDB play time vote.
