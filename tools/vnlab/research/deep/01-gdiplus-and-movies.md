# GDI+ flow charts, and movies/sound not covered before
2026-12-22. Lab: Wine 11.9, private clone `wine-gm`, Xvfb, i686 test programs. Nothing ran on a phone.

## A. GDI+ (KiriKiri layerExDraw)

Method **[tested]**: `repro/gm-gdiplus-layerex.cpp` repeats the plugin's calls (bottom-up 32bpp bitmap, containers,
pens with arrow caps, brushes, path strings, record/redraw metafile). Same exe run with Wine's gdiplus and with the
catalog's native `gdiplus__libs.tar.xz` (throwaway prefix). Plugin source read: github.com/wtnbgo/layerExDraw.
No flow-chart game was run: that these bugs are what players see is **[guess]**, the bugs themselves are tested.

### Found in Wine 11.9 (all fixed in the drafts)
| # | Bug | Effect in the plugin | Before → after |
|---|---|---|---|
| 1 | S-shaped bezier crosses its chord in the middle and is flattened to one straight line (`flatten_bezier`) | curved connectors drawn straight (also solid and dashed pens) | 2 points → S curve (9; native 13) |
| 2 | `GdipAddPathString` has no left/right margin (em/6), 1.03 tracking, em/8 bottom space of the generic default format | `drawPathString` labels sit left of boxes and are 3% narrower; centre/far off | 100 px "H" x 107.42 → 124.31 (native 124.30); centred and far within 0.02 px |
| 3 | `GdipGetPathWorldBounds` with a pen ignores custom/arrow caps | plugin repaints only this rectangle: arrow heads cut off or stale | arrow cap line: 126x26 → 229.24x129.24 (native same) |
| 4 | Recorded metafile without frame: only `FillRectangles` grows the frame | `record=true` layers go blank at the first scroll/zoom | bounds -0.98x-0.98 → real bounds |
| 5 | Replay: video-display flag read from bit 31, writer and native use bit 0 | each replay shrinks to 0.96 (0.92, 0.88 ...) | four replays stay 20,30..620,430 |
| 6 | Replay: `DrawImage` without attributes returns InvalidParameter and stops playback | everything after the first image is missing | replayed (upstream master has this fix) |
| 7 | Replay: dashed pen pattern ignored | dashes turn solid | pattern kept |

Rows 4-7 matter only if a script sets `record`; which games do is unknown **[guess]**.

### Result
- Pixels differing from native by more than 64 (640x480), record/redraw scene after three view changes: blank → 7650,
  the same count as direct drawing (edges only: Wine does not anti-alias shapes).
- gdiplus winetest, all 12 units, before and after: 0 failures; todo counts unchanged.

### Files and shipping
- `repro/gm-gdiplus-0001-paths-text-and-pen-bounds.patch`, `repro/gm-gdiplus-0002-metafile-record-replay.patch` (apply in this order).
- **gdiplus is a new module**: add `gdiplus` to `MODULES` in `.github/scripts/build-wine-patches.sh` (not edited). i386 only.
- With the native `gdiplus` component installed (override `native,builtin`) the patched DLL is not used.
- `repro/gm-gdiplus-nest.cpp`: metafile replay check.

### Not fixed / risks
- Shape anti-aliasing, round line joins, inset pens, path gradient as metafile brush (record returns NotImplemented).
- `MeasureString` height still lacks em/8 (48.00 vs 53.28 at 40 px); not changed (tests depend on it).
- Plain pens: bounds margin stays w/2 (native w). Text bounds in the automatic frame are approximate.
- Recorded `Clear` is clipped to the frame; native's frame reached y=0, Wine's starts at the first shape (strip of background).
- Native gdiplus does not see the app's font replacements: in the lab `MS Gothic`/`Meiryo` were unavailable to it, so
  `DrawString` with them drew nothing **[tested in lab, phone unknown]**. Installing the component is not risk free.
- 64-bit engines use unpatched DLLs.

