# KiriKiri 2 / KiriKiri Z (krmovie)

Most commercial VNs (Yuzusoft, Purple software, Favorite, ...). Movies go through the `VideoOverlay`
TJS class (kernel: `VideoOvlImpl.cpp`, `tTJSNI_VideoOverlay`) which loads the plugin **`krmovie.dll`**
(`plugin\krmovie.dll` or next to the exe) and talks to it through the `iTVPVideoOverlay` interface.
Sources read: krkr2 and krkrz (github.com/krkrz/krkr2, github.com/krkrz/krkrz, `movie/win32/` and
`src/plugins/win32/krmovie/`: `krmovie.cpp`, `krlmovie.cpp`, `krmmovie.cpp`, `dsmovie.cpp`,
`dsoverlay.cpp`, `dslayerd.cpp`, `dsmixer.cpp`, `BufferRenderer.cpp`, `CVMRCustomAllocatorPresenter9.cpp`,
`CDemuxSource.cpp`, `CDemuxOutputPin.cpp`, `CWMReader.cpp`, `CWMAllocator.cpp`, `CWMBuffer.cpp`,
`CMediaSeekingProxy.cpp`, `asyncio.cpp`, `asyncrdr.cpp`, `MFPlayer.cpp`). Lab binaries: the official
KiriKiri 2 SDK 2.32r2 `krkr.exe` + `krmovie.dll` (`/opt/vnlab/dl/krkr2sdk`), krkrz 2017-12-25r2
(`/opt/vnlab/dl/krkrz`). Verified = read from source and replayed with the real `krmovie.dll` in the lab.

## Modes (`VideoOverlay.mode`)

| Mode | DLL entry | Graph end | Game sees |
|---|---|---|---|
| `vomOverlay` | `GetVideoOverlayObject` (`dsoverlay.cpp`) | default Video Renderer, `IVideoWindow` (owner = game window, `WS_CHILD|WS_CLIPSIBLINGS`, `put_MessageDrain`), `IBasicVideo` | a child video window |
| `vomLayer` | `GetVideoLayerObject` (`dslayerd.cpp`) | **TBufferRenderer** (`BufferRenderer.cpp`, CBaseVideoRenderer) | frames copied into a TJS `Layer` |
| `vomMixer` | `GetMixingVideoOverlayObject` (`dsmixer.cpp`) | **VMR9 renderless**, `SetNumberOfStreams(1)`, own allocator-presenter (`CVMRCustomAllocatorPresenter9`) | frames drawn by krmovie's own D3D9 device into a child window |
| krkrz `vomMFEVR` | `GetMFVideoOverlayObject` (`MFPlayer.cpp`) | Media Foundation: `MFCreateMFByteStreamOnStream` → source resolver → media session → EVR (windowed, `PlayWindow`) | EVR child window |

KAG3 `Movie.tjs` (the stock movie plugin most games ship) tries **mixer mode first** and falls back to
overlay. Layer mode is used by games that composite movies with layers (OP with text, animated
backgrounds, `MoviePlayer` plugins). Senren＊Banka's MP4 opening is the krkrz MF path (docs/FINDINGS.md: `evr/0001`).

## Source side (all DirectShow modes, `dsmovie.cpp` `BuildMPEGGraph`/`BuildAVIGraph`/WMV)

- The movie is read through the game's archive (`IStream` from the storage layer) by krmovie's own
  async reader (`asyncrdr.cpp`, the DirectShow SDK CAsyncReader sample). Its output media type is
  `MEDIATYPE_Stream` with the subtype **chosen by extension**: `.mpg/.mpeg` → `MPEG1System`,
  `.mpv/.m1v` → `MPEG1Video`, `.dat` → `MPEG1VideoCD`, `.avi` → `Avi`, `.wmv` → own reader below.
  The reader offers only that one type.
- **MPEG-1**: `CoCreateInstance` MPEG-I Stream Splitter, `CMpegVideoCodec`, `CMpegAudioCodec`,
  DirectSound renderer, added by hand; **`ConnectDirect`** reader → splitter (so the splitter has to
  accept the extension's subtype), splitter video → MPEG video codec → krmovie's renderer, audio →
  audio codec → DSoundRender.
- **AVI**: adds the reader, `Render()` on its output pin, then finds the video renderer the graph
  picked (the one exposing `IBasicVideo`), disconnects it and connects its upstream pin to krmovie's
  renderer (layer/mixer).
- **WMV**: own demux filter (`CDemuxSource` + `CDemuxOutputPin`) on `IWMSyncReader` (`CWMReader`,
  `WMCreateSyncReader`, `OpenStream` on the archive stream, compressed samples via `CWMAllocator`),
  then `Render()` of each output pin: the WMV/WMA DMO wrappers (DMO Wrapper Filter) → renderer.
  The demux thread calls `Receive`/`EndOfStream` on the DMO wrapper itself.

## TBufferRenderer (layer mode)

- CBaseVideoRenderer; `CheckMediaType` accepts `MEDIATYPE_Video` + **RGB32 or ARGB32** with
  `FORMAT_VideoInfo` only (so decoders must offer 32-bit RGB).
- Double buffer shared with the kernel through `IRendererBufferAccess`/`IRendererBufferVideo`.
- `OnRenderStart(sample)`: `sample->GetMediaTime()` is overwritten via `SetMediaTime` with a frame
  number: `m_StartFrame + upstream IMediaSeeking::GetCurrentPosition / AvgTimePerFrame`, where
  `m_StartFrame` is the graph position at `OnStartStreaming` / AvgTimePerFrame.
- `DoRenderSample` copies the frame and posts **`EC_UPDATE` = `EC_USER+1` (0x8001)** with the frame
  number to the graph's event queue; a `StopFrame` (segment end) posts `EC_COMPLETE` early.
- Exposes `IMediaSeeking` through `CRendererPosPassThru` (base classes), so the filter graph counts it
  as a renderer for EC_COMPLETE and seeks through it.

## Mixer mode (`dsmixer.cpp`, `CVMRCustomAllocatorPresenter9.cpp`)

- VMR9 `SetRenderingMode(VMR9Mode_Renderless)`, `SetNumberOfStreams(1)` (mixing mode),
  `IVMRSurfaceAllocatorNotify9::AdviseSurfaceAllocator` + `SetD3DDevice`.
- Own device: `D3DCREATE_SOFTWARE_VERTEXPROCESSING | D3DCREATE_MULTITHREADED`, windowed,
  `D3DSWAPEFFECT_COPY`, into a child window of the game.
- `InitializeDevice` forces **`VMR9AllocFlag_TextureSurface`** and calls `AllocateSurfaceHelper` with
  the format the VMR passes; `PresentImage` draws the texture as a quad, then `Present`.
- Script properties map 1:1 to mixer calls and **throw on any failed HRESULT** (`DShowException`):
  `mixingMovieAlpha` → `IVMRMixerControl9::SetAlpha/GetAlpha`, `mixingMovieBGColor` →
  `SetBackgroundClr/GetBackgroundClr`, `contrast/brightness/hue/saturation` (+ `*RangeMin/Max/
  DefaultValue/StepSize`) → `GetProcAmpControl/SetProcAmpControl/GetProcAmpControlRange`,
  `setMixingLayer(layer)` → `IVMRMixerBitmap9::SetAlphaBitmap` (HDC of a layer bitmap,
  `VMR9AlphaBitmap_hDC`, alpha, dest rect), `resetMixingLayer` → `SetAlphaBitmap(Disable)`.

## Control (`VideoOvlImpl.cpp`, all modes)

- `play()`: `IMediaControl::Run`; `stop()`: `Stop`; `pause()`: `Pause`; `rewind()`: position 0.
- **Loop** (`loop = true`): on EC_COMPLETE, `IMediaPosition::put_CurrentPosition(0)` while running
  (no Stop), status stays "play", `onPeriod(perLoop)`.
- **Segment loop** (`setSegmentLoop(start, end)`) and `frame = n`: `IMediaSeeking::SetPositions` with
  `AM_SEEKING_AbsolutePositioning | AM_SEEKING_SeekToKeyFrame` in frames converted to 100 ns; may be
  called before `play()` (graph stopped).
- `period`/`onPeriod(perPeriod)` and the `frame` property in layer/mixer mode come from EC_UPDATE:
  on each EC_UPDATE the kernel reads `IMediaSeeking::GetCurrentPosition` and **renumbers the frame
  when it differs from the EC_UPDATE number by more than one frame** (so the graph position must
  follow the presented frame).
- Events are read on the game's main thread (`WM_GRAPHNOTIFY`-style posted message →
  `IMediaEventEx::GetEvent` loop); the handler may call Stop/seek/Run directly, i.e. while streaming
  threads are delivering EOS.
- Threads: main thread (control + events), reader/splitter streaming threads, DSound render thread,
  krmovie's demux thread (WMV), and in mixer mode the VMR's thread calling `PresentImage` on the
  presenter (device is MULTITHREADED for that reason).

## Lab harness (real krkr.exe + krmovie.dll)

`/opt/vnlab/var/krkr`: `mk.sh NAME MODE FILE LOOP EXTRA` writes `t/NAME/startup.tjs` from
`template.tjs` (a `VideoOverlay` subclass logging `onFrameUpdate`/`onStatusChanged`/`onPeriod`, the
layer centre pixel at frame 45, frame/position consistency, mixer property calls with
`EXTRA=mixlayer`, pauses with `EXTRA=pause2`, seeks with `EXTRA=seek45`); `run1.sh NAME [winedebug]
[wine]` runs it with `tools/vnlab/run.sh` (prefix `krkr`) and prints the log. Tests: `layer_{mpg,dat,
mpv,avi,wmv,seg,seek,pause,period,prepare}`, `mixer_{mpg,wmv,wmv0}`, `overlay_{mpg,wmv}`.

## Wine mismatches found (vanilla wine-11.9 line numbers) and fixes

| Symptom with real krmovie | Cause | Fix |
|---|---|---|
| `.dat`/`.mpv`/`.m1v` movies: "Failed to call ConnectFilters( pSrc, pMPEG1Splitter )" | `dlls/winegstreamer/quartz_parser.c:2607` `mpeg_splitter_sink_query_accept` accepts only MPEG1System/MPEG1Audio although the pin enumerates MPEG1Video/MPEG1VideoCD | `winegstreamer/0007` |
| Layer/mixer frame numbers: first ~6 frames of every play/loop renumbered; after a second pause `frame` 80 while 55 shown | `dlls/quartz/filtergraph.c:2369` `MediaSeeking_GetCurrentPosition` counts from the clock although `graph_start()` (`:1773`) starts filters 200 ms later; `:5147` adds all accumulated running time again on each pause | `quartz/0010` |
| `frame = 45` before `play()`: samples stamped from -1.5 s; first frame shown 76 | MPEG-I splitter seeks in un-rebased GStreamer time (base learnt from first buffer, `winegstreamer/0003`), mpegpsdemux + decoder start at the next I-frame | `winegstreamer/0008` |
| Seek with a renderer without IMediaSeeking (DX SDK texture renderer pattern): frame numbers restart at 0 | `GST_Seeking_SetPositions` (`quartz_parser.c:2059`) updates only the seeked pin's segment; the graph seeks only through DSoundRender, video pin sends NewSegment(0) | `winegstreamer/0009` |
| Mixer mode with MPEG-1: crash when the movie starts | VMR9 mixing mode accepted RGB24 (`quartz/0001`), decoder offers RGB24 first → `AllocateSurfaceHelper(D3DFMT_R8G8B8)` fails → unhandled exception in krmovie | `quartz/0011` |
| Mixer properties (`mixingMovieAlpha`, BG colour, ProcAmp, `setMixingLayer`) → script exception | `dlls/quartz/vmr9.c:1660` ff. `IVMRMixerControl9` and `:1831` `IVMRMixerBitmap9::SetAlphaBitmap` E_NOTIMPL | `quartz/0012` (stored/validated, not rendered) |
| Looping movie stops on its last frame ~1 loop in 6 | `dlls/quartz/dsoundrender.c:552` `dsound_render_sink_end_flush` starts the render thread before clearing `eos` (`:568`); thread exits at once, second flush does not restart it, allocator runs dry | `quartz/0013` |
| WMV mixer movie hangs at its end ~1 in 3 | `libs/strmbase/pin.c:306` `pin_ConnectedTo` takes filter_cs: demux thread (DMO stream_cs → VMR sink_eos → passthrough GetStopPosition → DMO ConnectedTo) vs main thread `Stop()` (DMO filter_cs → cleanup_stream waits for stream_cs) | `strmbase/0001` |

Not changed: Wine has no VMR9 mixer, so alpha/BG colour/ProcAmp/alpha bitmap do not affect the
picture (native draws them); `.mpv/.m1v` duration is estimated from the bitrate (2.70 s for the 3.0 s
test clip; native parses the stream).

## VNprobe tests (`kirikiri_tests.cpp`, `engine.krkr.*`)

The probe builds the same graphs with its own filters: an async reader with an explicit
`MEDIATYPE_Stream`/subtype type (`ConnectDirect`, like krmovie's reader), a TBufferRenderer clone
(RGB32/ARGB32 only, frame numbers from segment start + sample time, EC_UPDATE 0x8001, optional
IMediaSeeking passthrough), and a renderless allocator-presenter for mixer mode.

| Test | Replays | Checks |
|---|---|---|
| `engine.krkr.layer.{mpeg1_mp2.mpg,videocd.mpg,mpeg1_es.m1v}` | MPEG ConnectDirect graph (subtype System/VideoCD/Video) → buffer renderer; 3 loops by `put_CurrentPosition(0)` on EC_COMPLETE | connects, EC_COMPLETE per loop, first frame 0 after each loop, graph position matches frame, centre colour, no frame steps back |
| `engine.krkr.layer.{xvid_mp3,mjpeg_pcm,cinepak_pcm}.avi` | `Render()` then renderer swap | same |
| `engine.krkr.seek.mpeg1_mp2.mpg` | `SetPositions(45 frames, Absolute|SeekToKeyFrame)` while paused, then Run | first frame 30..46 |
| `engine.ds.seek_own_renderer.mpeg1_mp2.mpg` | same seek, renderer without IMediaSeeking | first frame 30..46 |
| `engine.krkr.pause.mpeg1_mp2.mpg` | pause at frame 20 and 50, resume | graph position = shown frame (±2), still while paused |
| `engine.krkr.mixer.{mpeg1_mp2.mpg,wmv2_wma.wmv}` | VMR9 renderless + 1 stream + texture surfaces; all mixer calls on stream 0; Stop at EC_COMPLETE, 3 runs | RGB32/ARGB32 connection, every mixer call succeeds and reads back, no hang at EOS |

The `mpeg1_es.m1v` clip is generated by `media.sh` from `mpeg1_mp2.mpg` (video elementary stream).

## Results (Linux lab, 2026-12-15)

- Vanilla 11.9 + earlier patch set: **all 11 fail** (position lead/renumbering, frozen first frame,
  VideoCD/m1v connect 0x80040207, seek first frame 76, pause position 112 vs shown 65, mixer
  E_NOTIMPL).
- With `quartz/0010-0013`, `winegstreamer/0007-0009`, `strmbase/0001`: **11/11 pass, 5 runs in a row**.
- Real krkr.exe + krmovie.dll: layer mpg/dat/mpv/avi/wmv, segment loop, seek (first frame 45), pause,
  mixer mpg/wmv (all properties, alpha 0.5 and colour 0x202020 read back), overlay mpg loop: all OK;
  `mixer_wmv0` (end-of-movie hang) 8/8.
