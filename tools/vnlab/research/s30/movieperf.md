# Movie paths: CPU per frame on the PE side (2026-12-30)

Lab only (x86, wined3d on llvmpipe, Xvfb, load 14-20 from other agents). No phone run. Times are cpu-clock samples of
one VNprobe test with an 8 s 1280x720 30 fps clip (240 frames). They show where time goes, not how fast a phone is.
D3D9 on the phone is DXVK (also PE, emulated); that part was not measured.

## Tool

`tools/vnlab/perf/`: `pesample.c` (perf_event sampler, no PMU needed, only processes with `VNPERF=1`), `pesym.py`
(time per module and PE function, `--under kernel|<module>` for call chains), `perfrun.sh SIZE test-id` (makes larger
clips and runs one test). A `memcpy`/`memset` leaf in msvcrt/ucrtbase is shown under a wrong export name (`_chkesp`),
and its direct caller is skipped in the chain.

## Numbers (1280x720, total CPU / in PE code)

| Path (VNprobe test) | total ms | PE ms | largest PE item |
|---|---|---|---|
| RenderFile default, VMR7, MPEG-1 (`ds.play.default`) | 2785 | 423 | 220: frame memcpy, sample to DirectDraw surface (quartz) |
| WM ASF Reader, VMR7, WMV (`ds.play.asf_vmr7`) | 3296 | 427 | 196: same copy |
| VMR9 renderless mixing, krmovie way, WMV | 4031 | 324 | 168: sample to D3D9 surface (quartz) |
| VMR9 windowed, MPEG-1 | 4270 | 342 | about 55: copies; wined3d 48 |
| EVR, DirectShow, WMV | 2840 | 214 | 28: one copy |
| MF session, H.264 | 5479 | 556 | wined3d 65, memset 52, the rest spread |
| MF source reader RGB32, WMV | 1946 | 200 | **148: memset of each new output buffer** |
| Sample grabber RGB32, XviD | 1490 | 46 | none |

Colour conversion, flipping and decoding all run in native GStreamer/FFmpeg. No needless conversion was found in PE code.

## Fixed

`mfplat/0004`: MF memory buffers were cleared by `memset` after `_aligned_malloc`. Now `calloc`, whose large blocks are
fresh zero pages (Wine's `heap_allocate_large` does not clear them). Content is still zero.
- `mf.decode.wmv2_wma.wmv` 720p: PE 200 ms -> 50 ms and 54 ms (two runs), memset 148 ms -> 0. Total 1946 -> 1640 and
  1550 ms. About 0.6 ms of x86 memory time per 720p frame, 2.25x that at 1080p (computed, not measured).
- Helps every Media Foundation source reader or media session with a converted output. Which shipped VNs use the
  source reader was not checked.
- Tests: `mfplat` unit 0 failures (5709203 tests). `mfreadwrite`: the same one "succeeded inside todo" (stride 640) with
  and without the patch. `mf` unit is flaky under this load: 0, 1, 1, 2 failures in four runs with the patch (timing and
  session state lines 3297, 1942, 10064), 0 in the one run without it. VNprobe `mf.decode`/`session.wmv2`/`mfplay`:
  12 pass, 3 warn (slow under load), 0 fail.

## Looked at, not changed

- quartz VMR7/VMR9 copy sample -> surface: one `memcpy` per frame, about 0.9 ms per 720p frame here. Needed as long as
  the decoder has its own buffers. Removing it means a VMR allocator that hands surface memory to the decoder: large
  change, and the copy is limited by memory speed, so emulation costs less than for other code.
- MF source reader allocates and frees one large block per frame. The kernel page faults for it are about 0.8 ms per
  720p frame here (native code, `--under kernel`: 200 of 486 ms in the first conversion into fresh pages). Recycling
  samples would remove them. Not done: it needs tracked samples and more testing.

## Open / not checked

- MF session at 1280x720 played an 8 s clip in 8 to 14 s under this load. DirectShow EVR took 8.5 s. At 640x360 the
  MF session took 8.1 s (H.264) and 10.1 s (WMV). Load was too high to tell slowness from a pacing problem.
  Re-measure on an idle machine or the phone.
- Not measured: KiriKiri layer mode, MCI/DrawDib AVI (Cinepak and MS Video 1 decode in PE code), MFPlay CPU, DXVK,
  1080p per path, start time, seek time, loop gap, QoS.

## Check on the phone

A game with Media Foundation movies (Unity, or an engine reading frames through the source reader): picture as before.

## Round 2 (30 December)

- MF session: busy loop (`mf/0005`), seek freeze (`mf/0006`, `evr/0008`), pause and paused-seek freezes (`mf/0007`, `0009`),
  renderer/presenter deadlock (`mf/0008`), missing `MESessionEnded` (`mf/0010`). Test: `tools/vnlab/repro/mf-pace.cpp`.
- DirectShow (`tools/vnlab/repro/ds-pace.cpp`, ms): seek or loop to next picture 190-330 before `quartz/0036`, 25-150 after
  (H.264 seeks up to 800 with busy loops, decoding). Run to first picture 30-400, scatters with load; `RenderFile` 500-2200
  (first load of GStreamer and DLLs; not looked into). Windows' own restart delay not measured: run `ds-pace.exe` there.
- AVI through DrawDib (Cinepak, MS Video 1, 320x240): under 0.25 ms of PE code per frame, nothing to do.
- KiriKiri layer mode: Wine's PE side copies next to nothing (memcpy 1 ms in the whole run); the copies are the game's renderer.
- Wine bug 59748: already fixed here by `winegstreamer/0012`; `wmv-seek-hang.cpp` (sync reader and DirectShow) and
  `engine.krkr.mixer.wmv2_wma.wmv` pass.
