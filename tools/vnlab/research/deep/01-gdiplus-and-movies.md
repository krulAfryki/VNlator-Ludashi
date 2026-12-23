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
- `wine-patches/gdiplus/0001`, `0002`.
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

(The two GDI+ drafts are now `wine-patches/gdiplus/0001`, `0002`, and `gdiplus` is in `MODULES`.)

## B. Movies and sound (2026-12-23)

Lab, host GStreamer 1.24, wined3d and (for renderers) DXVK 2.3.1 on software Vulkan. Test: `repro/gm-mediaprobe`
steps were DirectShow RenderFile into sample grabbers, WM reader sync/async, MF source reader; play, seek,
rewind, pause, stop, release. Samples: ffmpeg-made clips, FFmpeg FATE and samples.ffmpeg.org files. **[tested]**

### Fixed (tested before/after)
| Draft | Bug | Who sees it |
|---|---|---|
| `wine-patches/mfreadwrite/0005` (already taken into the repo) | **Our own patch set** (not vanilla): a synchronous source reader with video processing (RGB32) cannot seek after the movie ended (`MF_E_INVALIDREQUEST`) | games that loop or replay a movie through the MF source reader |
| `quartz/0023` (replaces the draft) | VMR9 shows a skewed, rainbow picture for YV12 when width mod 8 is 1 or 2 (426, 642, 1282); RGB32 or NV12 is used instead. 854, 848, 1366 were never affected | VMR9 games with such movie sizes (wined3d and DXVK alike) |
| `quartz/0022` | windowless `RepaintVideo()` stretched the movie over the whole window | letterboxed movie jumps on every WM_PAINT |
| `evr/0004` | EVR filled the whole window whatever `SetVideoPosition` said; `RepaintVideo` was `E_NOTIMPL` | EVR movies placed in a part of the window |

All are in `wine-patches/` now.

Tests, before = repo patches, after = plus drafts:
- winetest mfreadwrite 2899 tests, 1 known "todo succeeded", same both ways.
- winetest quartz vmr9 3894/0, evr 1268/0, same both ways; vmr7, videorenderer, filtergraph same (filtergraph has
  7 "todo succeeded" from our quartz/0020, before and after).
- VNprobe `mf. ds.play.vmr ds.play.evr engine.krkr`: 43 pass, 0 fail.
- Seek check `repro/gm-mfreadwrite-seek-after-eos.cpp`: 5 files, `seek=0 after=10` in all variants (vanilla too).
- Screenshots: `repro/gm-render.cpp` with SMPTE bars; looked at by eye.

### Works (no change needed)
Play, seek, rewind and release with right frame counts and EC_COMPLETE: WMV1/2/3 (+WMA, WMA Voice, WMA
Lossless, WMA Pro), odd sizes 426-1366, 60 fps, 0.2 s clips, WVC1 (advanced, video only), MPEG-1 720p, MPEG-2 PS
interlaced anamorphic, AVI (DivX3, Xvid with B-frames, MJPEG), MP4 H.264/AAC, Ogg/OGM Theora, MKV/WebM,
WAV (PCM, MP2, MP3 44.1 kHz stereo, ADPCM), Ogg, M4A.

WineHQ 54737 combination (WMV3 video + WMA Lossless or Pro) played in the lab. The real game was not run.

### Not working, not fixed
| What | Note |
|---|---|
| WMV Image (WMVP/WVP2, photo slide shows) | sound only, no picture; GStreamer offers no decoder |
| AVI with AAC, AC-3 or Vorbis sound in DirectShow | picture only (`VFW_S_PARTIAL_RENDER`); MF reads the sound. Windows lacks AC-3/Vorbis there too |
| A small mono MP3-in-WAV (ffmpeg sine, 64k) | RenderFile fails, vanilla too; a normal 128k stereo one works |
| Mono MS ADPCM WAV | duration reported as half (1.5 s for 3 s), all samples play; vanilla too |
| DRM-protected WMV (FATE `wmv_drm.wmv`) | RenderFile sometimes hangs instead of failing; vanilla too (3/6), patched 5/6 |
| VMR9 on DXVK 2.3.1 | YUV colours slightly off at every size (green 160 for 191, red 208 for 192). Cause: DXVK converts planar YUV with BT.709 at every size. Fixed 2026-12-23: `quartz/0023`, `evr/0005` (RGB32 up to 576 lines) |
| DivX/Indeo and other codecs | see `research/swarm/10-movies.md` |

`ds.play` MF seek in VNprobe did not catch the reader bug: it has no video-processor seek after EOS. Worth adding.

### Not done
No phone test; no commercial trial was played (anemoi, minori, Sakura no Toki); MCI paths, 5.1 output, VC-1
advanced with sound (my mux was broken) and WMVA were not tested.
