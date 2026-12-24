# exptext: capture the game's text (experimental)

## What it is
- `wine-patches/gdi32/0010`: with `WINE_VN_TEXT=<file>` our gdi32 appends one line per text call: ExtTextOut (also TextOut, DrawText,
  menus), GetGlyphOutline, GetTextExtent, GetCharacterPlacement. Glyph index calls are skipped. Off: one pointer test. On: about +20 µs
  per call (20000 ExtTextOut: 502 ms off, 961 ms on, lab). Own code; nothing from Textractor/ITH. [tested: `repro/vntext-api.c`]
- `core/VnTextAssembler.kt` (no Android): records to lines. Removes drawing passes (shadow/outline), size queries, ruby, menu fonts,
  redraws; splits 【name】 and name「…」; takes KiriKiri's lines from its growing measurements; flags glyph-caching engines.
- App: shortcut extra `captureText` (switch in the shortcut editor and in the sidebar panel "Game text"), panel with the last 30
  lines, Copy / Look up (`ACTION_PROCESS_TEXT`) / Share (`ACTION_SEND`) / Save (Documents/VNlator/<game>.txt), optional one-line
  overlay, "only Japanese" switch. No network code. Takes effect at the next game start.

## What the engines do (trial versions in the lab, Wine 11.9 + our patches, Japanese locale)

| Engine (title) | How it draws | Captured text |
|---|---|---|
| KiriKiri 2 (Sharin no Kuni trial) | GetGlyphOutline, **glyphs cached**; measures the growing line | Full lines, from the measurements |
| NScripter (Tri Anthology trial) | ExtTextOut per character | Clean |
| minori (Bittersweet Fools trial) | GetGlyphOutline per character, no cache; ruby smaller | Clean |
| System 3 (AmbivalenZ) | ExtTextOut per character with positions, padded rows, redraws | Clean |
| SiglusEngine (Yamiiro no Snow Drops trial) | GetGlyphOutline in two passes, **glyphs cached** | **Incomplete**: characters seen before are missing. The panel says so |
| YU-RIS (SDK sample) | ExtTextOut per character into memory | Menu labels only (story not reached) |
| Softpal, malie (menus/first screens) | malie has a built-in FreeType renderer | malie: **nothing** of the story; Softpal: story not reached |

Not tested: CatSystem2, AdvHD, BGI, FVP, Artemis, QLIE, CMVS, KiriKiri Z. Engines with their own rasteriser (Ren'Py, Unity, NW.js,
malie) and DirectWrite give nothing. GDI+ text is drawn as glyph indices and is not captured.

## Open / phone check
- Nothing ran on a phone or with the arm64ec build of gdi32 (the main session builds it).
- Siglus is the big gap: its glyph cache cannot be seen from GDI.
- Phone: (1) enable "Capture this game's text", restart, open the sidebar "Game text"; (2) advance a few lines, Look up in a
  dictionary app, Share to a translator; (3) overlay switch: touches still reach the game; (4) Save all writes
  Documents/VNlator/<game>.txt; (5) switch off: no `[text]` line in the log, no `vntext.log` growth.
