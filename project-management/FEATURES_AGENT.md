# Features Agent Journal

Keep entries short: what was done, commit, status.

## Done
- (pending test) Reading tab in VNDB screen; per-day tracking in `reading_stats` prefs via `ReadingStats.addTime` hook in `XServerDisplayActivity.savePlaytimeData`; dynamic theme options `WinlatorThemeType.DYNAMIC` / `DYNAMIC_LIGHT` / `DYNAMIC_DARK` (Android 12+); light-mode fixes: in-game sidebar `IngameSidebarTheme_DynamicLight/Dark` (values-v31 system palette), store screens follow the app scheme on light/Material You themes (`StoreStyle.kt`), library header/toolbar icons and orientation popup use theme colours (`WinlatorThemeManager.legacyColors` for Java views)
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- Text magnifier v2 (untested on device): enlarges only the text, not the box/CG. `core/TextDetector.java` (plain Java, desktop-testable): finds text lines anywhere on a 960 px wide copy of the frame (morphological top-hat/black-hat strokes -> glyph pieces -> lines by height/baseline/colour -> blocks), `Tracker` keeps only dialogue (line appears/changes while its surroundings stay still; learned "slots" saved per game in the shortcut extra), `build` splits a full-res block into a background patch (masked blur fill) and a text layer (glyphs + outline, fading alpha), `layoutAll` enlarges all blocks with one zoom, wrapping at glyph gaps. `widget/TextMagnifierOverlay` runs it on a worker (PixelCopy, skips unchanged frames, drops blocks whose area changed, reuses unchanged blocks); never takes touches. Setup: Enlarge dialogue/all/off, zoom, detection strictness, optional search/ignore areas, forget learned positions. Default OFF per game. Tested on the owner's screenshot and synthetic ADV/NVL/JP frames with a desktop harness; detection ~40 ms warm on desktop JVM per changed frame. Known limits: vertical text not handled; white text on white CG can be missed partly.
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
