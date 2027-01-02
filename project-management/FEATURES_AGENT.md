# Features Agent Journal

> Historical entries may name retired branches/model names; current workflow is in `AGENTS.md`
> and `docs/GIT_WORKFLOW.md`. Keep new entries short: what was done, commit, evidence, status.

Keep entries short: what was done, commit, status.

## Done
- (pending APK build + phone test) Termux automation CLI app side: switch Settings → Logs → "Termux automation CLI" (pref `termux_cli`, default off) starts/stops foreground service `cli/TermuxCliService`, loopback-only HTTP `127.0.0.1:47653` (`POST /v1/command` with `X-VNCLI-Token`, `GET /v1/ping`), info file `Download/VNlator/cli.json`; commands ping/help/settings/updates/games/containers/suite/logs/game.launch/app.restart; `MainActivity` starts the service when the pref is on and opens the suite screen on `vncli_open_suite`; pure helpers + `TermuxCliCoreTest`; network only on `updates.*` (existing github.com update code). Client `tools/agent/vncli.py` + docs owned by another work package.
- (pending test) Reading tab in VNDB screen; per-day tracking in `reading_stats` prefs via `ReadingStats.addTime` hook in `XServerDisplayActivity.savePlaytimeData`; dynamic theme options `WinlatorThemeType.DYNAMIC` / `DYNAMIC_LIGHT` / `DYNAMIC_DARK` (Android 12+); light-mode fixes: in-game sidebar `IngameSidebarTheme_DynamicLight/Dark` (values-v31 system palette), store screens follow the app scheme on light/Material You themes (`StoreStyle.kt`), library header/toolbar icons and orientation popup use theme colours (`WinlatorThemeManager.legacyColors` for Java views)
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- Merged compat branch (slim APK, store integrations removed, split CI, missing-runtime prompt). Store screens removed here too (`steam/*` incl. StoreStyle light-mode tweaks); VNDB "mark Playing" kept in XServerDisplayActivity without the Steam launch check.
- App updates now come from this repo's GitHub Actions (`core/ActionsUpdates.kt`: krulAfryki/VNlator-Ludashi, workflow `build-apk.yml`, artifact `VNnlator-debug-<run>`, via nightly.link; the APK follows the `claude/` branch it was built from, CI stamps `ACTIONS_BUILD` metadata in `app/build.gradle`). Stable channel hidden (`UpstreamUpdates.ACTIONS_ONLY`) until releases exist. nightly.link must be able to read this repo's artifacts (its GitHub App installed on the repo).
- Settings > Fonts: "Install font files…" (picked .ttf/.otf/.ttc kept in app files/fonts, installed into every container) and "Install now" (applies CJK fonts + settings to all containers).
- Subarashiki Hibi tiny, widely spaced text (owner, 2026-12-05). `+font` log (build 44): BGI asks for `MS Gothic` by cell height with a half-width lfWidth (h=64 w=32); mapped to Noto CJK (win ascent+descent 1.448 em, avgW 0.98 em) it got ppem 44 squeezed into 32 px cells. Fix: MS Gothic/PGothic/UI Gothic/Mincho/PMincho (English + Japanese names) map to the metric-compatible IPA fonts (CI `fetch-ipa-fonts.sh`, pinned SHA-256, plain assets `fonts/ipa/*.ttf`, copied into each prefix; status in Settings → Fonts and a `[fonts]` game log line). Build 44 shipped them as a tar.xz that never got installed (cause not visible: no app-side log); replaced. `WineRegistryEditor` writes non-ASCII as Wine `\xNNNN` escapes.
- Per-game font settings (owner asked to bring text size back, 2026-12-05): shortcut → Text size (50-250%, `WINE_VN_FONT_SCALE`) and Game font (`WINE_VN_FONT_FACE`, forces one face, symbol fonts excepted) via `wine-patches/gdi32/0001` (i386 only). The gdi32 patch also prints `vnfont: missing L"<face>"` once per unresolvable face; `MissingFonts.Detector` toasts the names. Font files in the game folder (and its `*font*` subfolders) are installed into the prefix at launch. wine-patches.yml now also publishes from this branch.
- Build 45 test (owner): IPA fonts missing (fetch script took a relative assets path and then cd'd into its temp dir, so builds 44/45 bundled nothing; fixed, CI now fails if `assets/fonts/` is not in the APK); Game font Comic Sans ignored (BGI asks SHIFTJIS_CHARSET, the mapper drops names lacking the charset → gdi32 now switches to DEFAULT_CHARSET for such forced faces); Text size 130% clipped/overlapped letters in BGI's fixed 32 px grid → explicit lfWidth no longer scaled. Picker also lists the container's installed fonts.
- Build 46 (owner): default (IPA Gothic via MS Gothic replacement) looks right in Subahibi. Forced proportional Latin fonts (Comic Sans) look uneven on BGI's fixed grid and its ▼ marker turns into ¥ (DEFAULT_CHARSET → codepage 1252); expected, not worth fixing. Game font picker shows each name in its own font (`WineFontManager.selectableFonts/previewTypeface`, `SettingChoice(fontFor=)`).
- Text scaling dropped entirely (owner, 2026-12-05): per-game font scaling and the text magnifier (both versions: box zoom, then text detection + redraw) are removed; the magnifier jumped around on device. Don't re-add without an owner request.
- Touch areas + touch gestures in controls profiles (`05e2206`, untested). The per-game font scaling (gdi32 `WINE_VN_FONT_SCALE`) was reverted on owner request: it clipped text in engines with fixed line boxes.
- Reading tab (daily goal ring, totals, streaks, 7-day chart, ranking) and Material You "System colors" theme (auto/light/dark); light-mode fixes for sidebar, stores, library icons; owner checks the build

## External services (host: what is sent)
- api.vndb.org: search text/filters, VN ids, tag search; with a user-pasted API token (stored app-private, never logged) for list read/write. Only on user action, except the opt-in (off by default) "mark as Playing on launch" switch.
- images.vndb.org: cover image download (user action: link game / match library). Bulk "match covers" sends each unlinked game's title to api.vndb.org, button press only.
- github.com (existing `VnUpdates`/`VnWowBox64` endpoints): only when the Termux CLI commands `updates.wine` / `updates.wowbox` / `updates.all` are called explicitly; the CLI listens on loopback only and has no telemetry.

## Requests for PM / compat agent
- **Keep `wine-patches/gdi32/0001-gdi32-vn-font-scale-face-override-missing-font-report.patch` and `gdi32` in `MODULES`** (merge this branch's wine-patches + build script). The features branch now publishes patch sets too; a compat publish without gdi32 makes the overlay restore vanilla gdi32 and the per-game Text size / Game font stop working.
- Owner dropped the in-app VNDB play time vote form (low priority); Playtime dialog keeps Copy time / Open on VNDB.

## Ready for merge
- [ ] re-ready after owner tests Reading tab + System colors theme. Previous batch: owner tested on device: VNDB search/list/labels/tags work.
  - What changed: VNDB tab (token login, filtered search with live tag suggestions, list editing, log by id), library menu Playtime + VNDB link/cover tiles, optional auto "Playing" label, CJK font install + font anti-aliasing (Settings > Fonts and text).
  - How to test: VNDB tab > Account, paste token; search, open a VN, set a label and save, check it on vndb.org. Library > menu > VNDB links a game and downloads its cover. Start a VN with text drawn by Windows and compare text rendering.
  - May break: font setup copies Noto CJK (about 20-40 MB) into each container on first launch; touches Settings screen, bottom nav (5 items), library item menu, XServerDisplayActivity startup.
  - Not included: in-app VNDB play time vote.
