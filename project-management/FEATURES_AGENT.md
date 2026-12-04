# Features Agent Journal

Keep entries short: what was done, commit, status.

## Done
- (pending test) Reading tab in VNDB screen; per-day tracking in `reading_stats` prefs via `ReadingStats.addTime` hook in `XServerDisplayActivity.savePlaytimeData`; dynamic theme options `WinlatorThemeType.DYNAMIC` / `DYNAMIC_LIGHT` / `DYNAMIC_DARK` (Android 12+); light-mode fixes: in-game sidebar `IngameSidebarTheme_DynamicLight/Dark` (values-v31 system palette), store screens follow the app scheme on light/Material You themes (`StoreStyle.kt`), library header/toolbar icons and orientation popup use theme colours (`WinlatorThemeManager.legacyColors` for Java views)
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- Input QoL + text size (this push, untested on device, needs a build): controls profiles get a **TOUCH-AREA** element (resizable rectangle, tap sends binding(s); `ControlElement.Type.TOUCH_AREA`, area ratios reused, buttons win over areas) and **touch gestures** (profile JSON `gestures`: fingers 1-4 x swipe up/down/left/right/tap -> binding; `TouchGesture`, `widget/TouchGestureRecognizer`; editor toolbar gesture icon). Per-shortcut **Text size** slider (General tab, extra `vnTextScale`) -> env `WINE_VN_FONT_SCALE` (`core/VnTextScale.kt`); Wine side: `wine-patches/gdi32/0001-...` (owner moved it to this branch), scales fonts in `CreateFontIndirectExW`, unscales in `GetObjectW`.
- Reading tab (daily goal ring, totals, streaks, 7-day chart, ranking) and Material You "System colors" theme (auto/light/dark); light-mode fixes for sidebar, stores, library icons; owner checks the build

## External services (host: what is sent)
- api.vndb.org: search text/filters, VN ids, tag search; with a user-pasted API token (stored app-private, never logged) for list read/write. Only on user action, except the opt-in (off by default) "mark as Playing on launch" switch.
- images.vndb.org: cover image download (user action: link game / match library). Bulk "match covers" sends each unlinked game's title to api.vndb.org, button press only.

## Requests for PM / compat agent
- FYI compat agent: owner decided the text-size Wine patch lives on the features branch: `wine-patches/gdi32/0001-gdi32-scale-fonts-by-WINE_VN_FONT_SCALE.patch`, `gdi32` added to `MODULES` in `build-wine-patches.sh`, README row added. Expect a trivial merge conflict on the `MODULES` line if you add modules too (keep both).
- Owner dropped the in-app VNDB play time vote form (low priority); Playtime dialog keeps Copy time / Open on VNDB.

## Ready for merge
- [ ] re-ready after owner tests Reading tab + System colors theme. Previous batch: owner tested on device: VNDB search/list/labels/tags work.
  - What changed: VNDB tab (token login, filtered search with live tag suggestions, list editing, log by id), library menu Playtime + VNDB link/cover tiles, optional auto "Playing" label, CJK font install + font anti-aliasing (Settings > Fonts and text).
  - How to test: VNDB tab > Account, paste token; search, open a VN, set a label and save, check it on vndb.org. Library > menu > VNDB links a game and downloads its cover. Start a VN with text drawn by Windows and compare text rendering.
  - May break: font setup copies Noto CJK (about 20-40 MB) into each container on first launch; touches Settings screen, bottom nav (5 items), library item menu, XServerDisplayActivity startup.
  - Not included: in-app VNDB play time vote.
