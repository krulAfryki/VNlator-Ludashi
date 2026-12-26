# Audit of our patches against vanilla Wine 11.9 (2026-12-26)

Question: is there a legal call pattern that works on vanilla and fails with our patches? Lab only (llvmpipe, Xvfb), i386,
private overlay. Each row ran the same program on `--wine vanilla` and on our build.

| Patches | Assumption tested | Result |
|---|---|---|
| ddraw/0001, 0003 | clipper by window / clip list / none, cooperative window NULL, second window, Lock, GetDC, GDI before and after, exclusive 8/16/32 bit, Flip with and without vsync | No lost picture that vanilla shows, except note 1. Note 2 |
| ddraw/0002 | by reading only | - |
| quartz/0004, 0026 | windowless VMR7 on a window with its own DC (CS_OWNDC, CS_CLASSDC), with origin, clip region, mapping mode | **Regression**, fixed by `quartz/0031` |
| quartz/0010, 0013, 0019, 0024; winegstreamer/0003-0005, 0008, 0009 | RenderFile, then Run/Stop/Pause/seek orders, loops on EC_COMPLETE, 60 quick seeks; MPEG-1, WMV (qasf), AVI, MP3, WAV | Equal or better. `Stop` keeps the position (0019, as Windows) |
| winegstreamer/0006, 0013, 0014; quartz/0004, 0018 | picture of 13 files with the default renderer | Equal or better (vanilla draws nothing for MS RLE and MS Video 1). Note 3 |
| mciqtz32/0001 | `play wait` ended from a window or yield procedure; `play` again after the end without seek | **Regression**, fixed by `mciqtz32/0005`. Replay: better than vanilla |
| mciqtz32/0004 | `repro/rv-mci-replay.c` | pass, as vanilla |
| user32/0001-0006, evr/*, qasf/*, winegstreamer/0016-0018 | by reading (qasf also through the WMV rows) | nothing confirmed |

## Fixes

1. `quartz/0031` (`repro/quartz-vmr7-owndc.cpp`): with an origin / clip / mapping mode left on the window's own DC the movie
   was shifted or clipped away before; after, it fills the window as on vanilla (6 variants). `quartz vmr7` conformance:
   one failure, `vmr7.c:2158`, on vanilla too; 4 "succeeded inside todo".
2. `mciqtz32/0005` (`repro/mci-wait-stop.c`, wmv and mp3): before, `stop`/`seek` from a sent message hung, `close` crashed,
   and the yield procedure was never called. After, 12 of 12 return. Vanilla returns at once (no wait). `winmm mci`
   conformance: 795 tests, 0 failures on both.

## Notes and unconfirmed suspicions (not changed)

1. ddraw: one single write right after an 8-bit exclusive switch to a smaller mode appears 120 px low until the next
   present. Vanilla is right there; with 16 and 32 bit vanilla shows the same offset.
2. ddraw: 600 small fills to a windowed primary take 2.6-3.3 s, vanilla 1.0-1.2 s (it shows black instead). Phone not measured.
3. MS RLE and PNG AVI play with wrong colours (vanilla: MS RLE nothing, PNG wrong too).
4. Not tested: quartz/0004, 0023 and evr/0003 refuse an explicit `ConnectDirect` YUV type when the decoder also offers
   RGB32; vanilla would accept it.
5. Not tested: quartz/0014 `AddSourceFilter` returns E_NOTIMPL, vanilla S_OK without an object.
6. user32/0006 also centres a captioned window a program puts off screen on purpose (below x/y 10000). Intended.

## Not covered

quartz full screen (0006) and VMR9 mixer (0011, 0012, 0022), owner/style/visibility (0002, 0009, 0029), EVR and Media
Foundation playback, amstream, user32 repros, several graphs at once, DXVK, X++, Box64/FEX, phone, ARM64EC build of the two new patches.
