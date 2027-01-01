# Key findings (evidence from logs)

> Reference doc split from the old `CLAUDE.md`. Agent rules live in [`../AGENTS.md`](../AGENTS.md); architecture map in [`ARCHITECTURE.md`](ARCHITECTURE.md); current status in [`STATUS.md`](STATUS.md). Treat each finding as evidence-backed until a newer lab/device result replaces it.

- **X++ dropped or misdrew core X requests (2026-12 sweep, host tests).** GC clip rectangles were ignored by PutImage, raster functions other than
  copy were drawn as copies, FillPoly/arcs/points/CopyPlane were missing, depth-1 images had the wrong layout, and `CopyArea` with a source
  partly outside failed. Each has a test in `ludashix11/tests`. Left: PolyLine/PolySegment ignore clip and raster function, PutImage ignores the
  raster function, plain CopyArea ignores the clip, dashed lines are solid, core text requests are ignored (no core fonts).
- **Wine 11.9's DirectMusic is broken** (its own `dmime` test crashes: no default instruments, wrong channels). `wine-patches/dmusic/0001` backports
  the upstream rework; the whole dmime and dmusic test files pass with it.

- **Proton breaks VN movies.** Proton's winegstreamer WM reader spins forever
  (copies from the wrong stream, retries, holds the reader lock) → white square /
  hang (Sabbat of the Witch on Proton 9/11). Vanilla Wine does not. Hence Wine 11.9 default.
- GStreamer in the imagefs (1.26.1 with gst-libav) decodes WMV3/WMA fine; codecs
  are not the problem. A GStreamer GL-elements theory was tested and reverted.
- **VMR9 renderless + mixing mode** (KiriKiri `krmovie.dll`, Sabbat): Wine handed the
  custom allocator-presenter NV12 textures; game samples them as RGB → black.
  Fix: `wine-patches/quartz/0001-...` accepts only RGB in that mode.
- **WM ASF Reader single delivery thread** (White Album 2, `qasf`/`wmvcore`, VMR7):
  paused video renderer blocks the only callback thread holding its preroll
  frame; graph waits for audio preroll that never arrives → black, unskippable,
  game stuck (same on DXVK and WineD3D). Fix: `wine-patches/qasf/0001-...`,
  per-stream delivery threads. **Confirmed working on device.**
- **Presented-frame readback in our native X server** (Sabbat: white rectangle over the
  movie). krmovie presents the movie with its own D3D9 device into a *child* window. Wine 11
  renders child windows (and a toplevel that has children) offscreen: Vulkan presents into a
  detached client window parked under Wine's "dummy parent" (mapped, `_NET_WM_WINDOW_OPACITY`=0),
  then Wine copies it into the visible window with core `CopyArea`/`GetImage` (this build has no
  XComposite/XRender). Our native X server (`app/src/main/cpp/ludashix11`) keeps Present/DisplayX
  frames per window (`NativeScreen::direct` / `externalFrames`) and never wrote them into the
  window's own drawable, so the copy returned the empty (white) background. Fix:
  `NativeScreen::ReadPresentedPixels` makes CopyArea/GetImage/ShmGetImage of a window return its
  newest presented frame (real X semantics), and `Collect` skips opacity-0 subtrees so the parked
  windows are not composited. Test: `tests/test_offscreen_present_readback.py` (fails without the
  fix). A first attempt (byte-patching `winex11.so` so child windows stay onscreen) was wrong and
  is reverted by the overlay. The Java X server (non-native display mode) is not fixed yet.
- **Offscreen copies were CPU-bound** (White Album 2: ~46% CPU, 7.5 W, choppy mouse during
  movies). WA2's VMR7 video window is a child window, so Wine renders it *and* the game's
  toplevel offscreen and calls CopyArea for every frame of each. The readback path did a full
  CPU copy (uncached AHB read, write into the window drawable, compositor re-upload) per frame,
  under the X server lock that also serves input. Fix: `NativeScreen::AliasPresented` records a
  whole-frame CopyArea from a hidden window as an alias; `Collect` draws the source's current
  frame as a layer on the target (above its subtree, larger layers first), and later Presents
  patch it in place. Any other write to / read of the target materializes the alias first.
  Decoding is not the problem: Wine has no hardware video decode on Android, and software
  WMV3 at 704x480 is a few ms per frame.
- **Decoding cost measured.** The imagefs FFmpeg 7.1 is built with NEON (`--enable-neon`,
  NEON code present); GStreamer has no liborc (videoconvert uses C fallbacks). Wine's whole
  parser chain (decodebin → videoconvert → deinterlace → videoflip → videoconvert → NV12) for a
  704x480 WMV at 30 fps costs ~1.5 ms/frame on an x86 core (~5% of one core; decode ~0.6 ms,
  conversions the rest). Codec coverage is broad (gst-libav, theora, aom, dav1d, x264/x265,
  xvid). All Wine media APIs decode through GStreamer; `winedmo.so` (needs FFmpeg 8) fails to
  load but is unused by default. Hardware decoding (MediaCodec GStreamer plugin) was built and
  then dropped (owner decision): WMV/VC-1/Theora have no hardware decoders anyway.
- **The HUD's "CPU %" was average clock / max clock until 2026-12-23** (Android blocks `/proc/stat` for apps), not usage. Logs and
  screenshots from before do not show CPU load.
- **Where WA2 movie CPU likely goes (unconfirmed, use the performance log).** WA2 is 32-bit
  and runs under wowbox64 with the container's Box64 preset; owner's logs show the default
  **Compatibility** preset (BIGBLOCK=0, STRONGMEM=1, CALLRET=0, no FASTNAN/FASTROUND). All of the
  game plus Wine's i386 DLLs (quartz, qasf/wmvcore, ddraw+wined3d for VMR7, dsound) are emulated.
  Wine's VMR7 renders through DirectDraw → wined3d (OpenGL on Zink), separate from the game's
  DXVK d3d9 device. With the VN debug toggle on, Wine traces are formatted in emulated code and
  every line went through the UI thread, so debug runs overstate CPU.

- **WA2 movie stutter = Wine WM reader stream choice** (performance log + quartz traces, build 13).
  CPU was low (whole system ~115% of one core = ~14% of the phone; no thread >22%), so not a
  CPU problem. VMR QoS showed one frame every ~19 (0.63 s) arriving ~0.4 s late, then a burst.
  Cause: `wm_reader` delivers audio in 16 KiB chunks, but for "next sample of any stream" it
  asked the parser for the earliest *GStreamer buffer*; a large, partly read WMA buffer keeps
  its start PTS, so audio won until the whole buffer was used, each chunk paced in real time,
  while video waited. Fix: `wine-patches/winegstreamer/0001-...` compares each stream's next
  chunk PTS. Affects any WMV/ASF movie with WMA audio through the WM reader (DirectShow ASF
  reader, WMP-style players). Only the PE `winegstreamer.dll` is rebuilt (`--enable-winegstreamer`
  without GStreamer headers); the runtime's `winegstreamer.so` has the vanilla 11.9 call table
  (37 entries, checked via `__wine_unix_call_funcs` size).
- **Random-named exes** in logs (`LDJl.exe`, `gsRjGA.exe`, `TsqAde.exe`, `xBri.exe`, loaded from
  `%TEMP%`) are the games' own launch stubs/protection, not ours.
- **Grisaia (CatSystem2): GDI drawing hidden under the D3D child window** (build 14 log, `top=`).
  The game mixes D3D9 (DXVK presents to Wine's client window, a child X window) with GDI drawn
  on the toplevel: 22-166 `PutImage`/s of ~220 KB (5-36 MB/s), Presents only 2-58/s. Wine draws
  GDI on the toplevel X window with an **IncludeInferiors** GC (`X11DRV_GetDC`), so on a real
  X server the drawing lands on top of the client window until its next Present. Our compositor
  keeps per-window pixels and ignored the GC subwindow mode, so the GDI frames were invisible and
  the screen only changed on D3D presents (stutter on every backend that composites).
  Fix: `PaintState::IncludesInferiors`; `PutImage`/`ShmPutImage` with it call
  `NativeScreen::PaintThroughChildren` (copies the drawn area into overlapped mapped
  descendants), and a window showing a presented frame gets it written into its own pixels
  first (`PrepareCoreWrite`, the frame is dropped until the next Present). Test:
  `tests/test_gdi_over_present.py`. Perf log X11Metrics: `paint_through_total`,
  `paint_through_frame_drops_total`. Fills/other core drawing are not painted through yet.
  **1080p cost** (build 16 log): static CGs are GDI frames (10-33 MB/s `PutImage` in ~220 KB
  pieces); an app-process native thread sat at 90-98% → ~8 fps. Each piece was written into the
  parent *and* the child (parent fully hidden), and every write to a CPU-backed window copied
  the whole 8 MB buffer when an in-flight renderer frame still held it (copy-on-write). Fixes:
  `PaintThroughChildren` writes the source pixels straight into children and returns "covered"
  so the hidden parent is not written; the Vulkan renderer drops CPU pixel references right
  after uploading them (`native_renderer.cpp`). Native threads are now named (`ldx11-server`,
  `ldx11-scene`, `ldx11-retire`, `ldx11-displayx`) so the performance log shows which is busy.
  Build 17 log: PutImage throughput rose to ~90 MB/s but `ldx11-scene` draws took 16-32 ms avg
  (100+ ms max): every redraw copied the whole 1080p CPU window into the texture staging
  buffer although each GDI strip changes ~28 rows. Fix: `NativeDrawable` records the rows each
  revision changes (64-entry ring, `DirtyRowsSince`); the Vulkan renderer copies only those rows
  (`VulkanRendererContext::updateWindowContentRows`, staging keeps the rest), full upload when
  the history does not cover the span. The Java X server (non-native "X11" display mode) has
  none of the paint-through/upload fixes: Grisaia there still shows only D3D frames.

- **WA2 on X++ (native X server): movie frames took two CPU copies** (build 17 log). Wine's VMR7
  draws through DirectDraw → wined3d GL (Zink); Mesa outputs the GL front buffer by DRI3 pixmap
  → `CopyArea` onto Wine's hidden client window, then Wine copies that window to the toplevel.
  Both copies were CPU (AHB lock/readback, CPU window write, full texture upload): X server
  thread ~95% (it showed as `Thread-23` because JNI attach renamed it), dispatch 5-7 ms avg /
  50 ms max → choppy mouse. The earlier "smooth" WA2 report was on the Java X server. Fix:
  `NativeScreen::ShowPixmapFrame`: a whole-pixmap `CopyArea` from an AHB pixmap onto a whole
  window (GXcopy) makes the window show the pixmap zero-copy (like a Present); `FindPresented`
  returns it, so Wine's second copy becomes a GPU alias; writes/reads materialize it; a Present
  replaces it. Test `tests/test_pixmap_frame.py`. X11Metrics `pixmap_frames_total`. JNI attach
  now keeps native thread names.
- **Compositor retire thread spun on the GPU fence** (build 17 Grisaia/WA2 logs): `ldx11-retire`
  used 35-97% of a core although it only waits for the previous frame's fence; the Android
  driver spins inside `vkWaitForFences`. `NativeRenderer::WaitCompleted` now polls
  `vkGetFenceStatus` with 0.2-1 ms sleeps (10 ms bound as before). Affects every game on X++.
- **GStreamer `jpegdec` aborts the whole Wine process** (VNprobe run 1, MJPEG AVI through
  DirectShow): bionic `setjmp cookie mismatch` right after decodebin picked `jpegdec` (libjpeg
  error handling via setjmp/longjmp). Any game with an MJPEG movie would die. `jpegdec` and
  `pngdec` (libpng, same scheme) get rank NONE via `GST_PLUGIN_FEATURE_RANK`
  (`GuestProgramLauncherComponent`), so decodebin uses FFmpeg's `avdec_mjpeg`/`avdec_png`.
  VNprobe now runs each test in a child process so such aborts are reported per test.
- **VNprobe run 2 (build 22, 82 pass / 17 fail)**. Real findings:
  - WMP control `get_playState`/`get_openState` E_NOTIMPL → `wine-patches/wmp/0001`.
  - MCI cannot open `.mp4` (no MCI Extensions entry) → `wine-patches/winmm/0001`.
  - Japanese font *names* (`ＭＳ ゴシック`, `ＭＳ 明朝`, `メイリオ`) resolve to Arial (no JP glyphs) with ACP 1252;
    the `MS Gothic` substitute is proportional (A=10, あ=16 at 16 px; real MS Gothic is 1:2) and tall
    (tmHeight 24 for a 16 px em). Dialog units with MS UI Gothic 9 pt: 100x100 DLU = 175x213 px (Windows
    175x150, see `research/swarm/05`): this is the Grisaia settings-page overflow. Font setup belongs to the features branch
    (`WineFontManager`): request filed in COMPAT_AGENT.md (FontSubstitutes for JP names, metric-compatible
    fonts; Ume since 2026-12-22).
  - Display modes offered: 640x480, 800x600, 960x540, 1280x720 only (no 1024x768) — winex11 (unix side).
  - GL `glReadPixels(GL_RGBA)` returned R/B swapped on freedreno (probe v3 also reads GL_BGRA and a
    texture draw to tell readback from rendering).
  - MF source reader RGB32 output and EVR `GetCurrentImage` colours wrong (`0000fd`, `96571b`), DS EVR
    with WMV fine; probe v3 logs raw bytes/format to tell a probe bug from a Wine conversion bug.
  - Fine: D3D8/9/9Ex/11, DirectDraw (incl. 8/16-bit exclusive), all audio APIs, ACM, VfW (cvid/msvc),
    every DirectShow renderer incl. VMR9 renderless (krmovie path), MFPlay, MCI (wmv/mpg/avi/mp3/wav/midi),
    display mode changes, timers, Shift-JIS, registry, 4 GB address space.
- **Grisaia + DXVK version** (owner, 2026-12-02 log): CatSystem2 presents only the changed rect
  (D3D9 Present with rects, COPY semantics). DXVK 2.7.1 (default) keeps the window contents by
  presenting such frames through GDI: 30-85 MB/s of core `PutImage` strips, only ~300 Vulkan presents
  per run. Wine draws them straight onto the X window (no window surface, so no MIT-SHM even though
  winex11.so has XShm). DXVK 1.9.4 presents through Vulkan only (25-50 Present/s, no PutImage, much
  lighter) but its swapchain image is black outside the changed rect, so the screen shows only that
  rect. The X server cannot recover pixels DXVK never sent: 1.9.4 cannot be fixed on our side.
  Path forward: make the 2.7.1 GDI path cheap (needs a perf log on build ≥ 22 with 2.7.1).
- **Grisaia static CGs 0.9-11 fps on DXVK 2.3.1/2.7.1 (build 22 logs)**: ~100 `PutImage` strips/s
  (~20 MB/s), `ldx11-scene` 50-65%, `ldx11-server` 25-40%, draw 16-41 ms avg / 125 ms max, X request
  dispatch max 60-87 ms. Cause: the scene thread selected a frame with references to every CPU
  window's pixels and held them through the slot fence wait and vsync acquire (15-30 ms) before its
  late latch and upload. Every core write in that time forked the window's whole 8 MB buffer
  (copy-on-write in `NativeDrawable::Writable`). Fix (`native_screen.cpp`): late-latching renderers
  (Vulkan, EGL) select the frame without CPU pixel references; the latch always takes them right before
  the upload. X11Metrics `pixel_forks=` counts remaining forks; `X11VulkanMetrics` (per-stage frame
  timings: slot/acquire/image_wait/prepare/record/submit/present/gpu) now also go to the perf log.
- **Grisaia after the latch fix (build 25 log)**: draw 8 ms avg (was 30), but `ldx11-server` 67-74% for
  ~52 `PutImage`/s (~13 ms each, dispatch max 63 ms) with CPU clocks at 1.36 of 3.5 GHz; a static CG is
  ~38 strips of ~230 KB (1920 px x ~30 rows), so ~1.4 full frames/s = the 1 fps. `pixel_forks` still
  ~13/s. Build 26 adds per-opcode dispatch time (`top=` name/req/KB/ms), fork count/MB/ms/reuse, and
  reuses the forked-away buffer for the next fork (no fresh 8 MB allocation + page faults per fork).
  The strips are not Xlib's limit (X++ offers BIG-REQUESTS up to 16 MB): Wine/DXVK send them that way.
- **Majikoi opening movie hang (2026-12-02 log)**: MPEG-1 via `RenderFile` → default Video Renderer
  (VMR7). The game calls `IVideoWindow::SetWindowPosition` right after `Run()`. The video window belongs
  to quartz's graph window thread (0130); the main thread waited in `SetWindowPos` holding the graph
  lock, 0130 stopped after `move_window_bits`, wined3d's CS thread (0148) was presenting the first
  frame to that window and the streaming thread waited in VMR7 `PresentImage` (DirectDraw Blt); the
  async Run thread timed out on the graph lock. Fix: `wine-patches/quartz/0002` (cross-thread window
  moves/shows asynchronous). VNprobe `ds.play.default_move_after_run.*` reproduces the call pattern.
- **Majikoi after quartz/0002 (patch set 28 logs)**: movie plays; afterwards the game kept running
  (DXVK presented ~1160 more frames to its client window, graph torn down cleanly) but the screen
  stayed on the last movie frame. During the movie Wine rendered the game window offscreen and copied
  the movie into the toplevel: X++ alias layers (`copy_alias_total`/`pixmap_frames_total` 2731), drawn
  above the target's subtree. After the movie the game's client window went back onscreen and
  presented directly, under the stale alias. Fix: `NativeScreen::RetireAliasesUnder` (called from
  `Present`): a Present on a mapped window inside an alias target folds the alias into the target's
  own pixels (below its children); a Present on the target itself drops it. Test
  `tests/test_alias_child_present.py` (fails without the fix).
- **VNprobe run 3 (patch set 24)**: wmp/winmm patches confirmed (WMP plays, MCI opens mp4).
  Remaining: MF source-reader RGB32 output (`bytes@centre=fd0000ff` for every YUV clip) and EVR
  `GetCurrentImage` (`96571b` for every clip) colours wrong; DS EVR with the WMV DMO is right; the
  pattern matches no simple I420/NV12/range mix-up (checked with ffmpeg), so it needs a
  +mfplat,+winegstreamer trace. GL: clear, BGRA read and texture draw all read back R/B swapped
  (consistent, so the GL framebuffer channel order or readback is swapped in Mesa/freedreno; on-screen
  colour unknown). DirectShow AVI Decompressor delivers 640x360x3 (RGB24-sized) samples although
  RGB32 was negotiated (xvid/mjpeg through the sample grabber).
- **Senren＊Banka movie = white screen: EVR sample `ConvertToContiguousBuffer` was E_NOTIMPL**
  (build 15 log). KiriKiri Z `krmovie` plays the MP4 opening through Media Foundation: GStreamer
  source (I420 1080p) → video processor (I420→YUY2) → Wine EVR (D3D9/DXVK surfaces). The video
  processor writes into EVR-allocated samples; `wg_sample_create_mf` calls
  `ConvertToContiguousBuffer`, which EVR's `video_sample` did not implement, so every
  `ProcessOutput` failed (not NEED_MORE_INPUT): the session never called `RequestSample` on the
  video stream (only audio played) and spun on allocator NotifyRelease (~185k ProcessOutput
  calls). Fix: `wine-patches/evr/0001-...` forwards to the wrapped sample. Affects any MF
  playback through the EVR that needs a conversion.

- **Ever17 (2002, KID) movies white (2026-12-06 logs)**: both movies (`movie/sdr640.e17`, `ever17.e17`,
  MPEG-1) go `RenderFile` → default Video Renderer (VMR7 windowed presenter); the game makes the video
  window 801x601 at (0,0) in an 800x600 mode (Wine emulates the mode: 1280x720 physical, ×1.5 scaling
  seen in x11drv rects). The presenter blits to the primary at the window's screen rect with no
  clipper, so ddraw returned `DDERR_INVALIDRECT` (0x88760096) for every frame (297/297). Frames were
  decoded at ~30 fps. Fix: `wine-patches/quartz/0003` clips dst to the primary and trims src.

- **Ever17 after quartz/0003 (2026-12-06 logs, 19 runs)**: movies visible but choppy with builtin
  DirectShow, smooth with native quartz; everything else (wipes) choppy too: the game thread runs 75-93%
  of a core, ~10 frames/s reach X++ (DirectDraw via wined3d on wow64 OpenGL). dd7to9/d7vk DirectDraw
  wrappers fix the game's own drawing, but builtin quartz then showed white: its VMR7 presenter negotiated
  YV12/YUY2 and blitted through the wrapper's ddraw. Fix: `quartz/0004` (default presenter takes 32-bit RGB
  and draws with `StretchDIBits`, independent of ddraw). The game creates its 818x618 window at
  (-204,-174) on an 800x600 desktop (the game's own position; container DPI had been changed, default DPI
  fixed the ×1.5 scaling); video clipped accordingly. Font: the game asks for `ＭＳ ゴシック` via the ANSI
  API in Shift-JIS → mojibake with ACP 1252 → `gdi32/0002`. cnc-ddraw: movies posterized.

- **Ever17 builtin movies choppy = DirectShow QoS frame skipping (2026-12-06 logs, patch set 47).** With
  quartz/0004 + dd7to9 the movie shows, but presented sample times step 0.1 s (10 of 30 fps); native quartz
  draws ~30 full frames/s (240 `PutImage`/s of 235 KB). Every presented frame arrived ~12 ms late; strmbase sent
  a Famine QoS (late = jitter + duration ≈ 46 ms), winegstreamer forwarded it and GstVideoDecoder dropped all
  frames before timestamp + 2·late + duration, so the next decoded frame was late again. No thread was busy
  (game ≤ 18%). Fix: `winegstreamer/0002` ignores lateness < 200 ms (MPEG video decoder and parser pins).

- **Ever17 grey stripe (2026-12-06 logs, analysis only)**: container desktop 800x600 (`X11DRV_CreateDesktop shell 800x600`).
  The game first makes a captioned window (0,-16)-(806,596) (client 800x580 at (3,13)), then a `WS_POPUP` window
  (0,0)-(806,632): sized with frame/caption metrics but no frame, so its client is 806x632, 6 px wider and 32 px taller
  than the screen. The stripe is most likely that extra client area (or a DirectDraw wrapper scaling 800x600 into an
  806x632 back buffer). Candidate fix: X++ "fit game window" mode (crop the screen to the largest toplevel's
  on-screen client rect and scale that to the display), or a user32 clamp of near-screen-sized popups. The X++ "Fit game window" sidebar toggle was added (2026-12-07); owner to test.
- **Ever17 windowed mode (2026-12-07 log + screenshots)**: windowed, the game makes a captioned 806x632 window (800x600 client)
  on the 800x600 virtual desktop; Wine clamps it to SM_CYMAXTRACK (612), so the client is 800x**580** at (3,13): the movie
  is drawn into a too-short client (white strip below the caption). Unfixable on our side without rebuilding `win32u.so`; a
  container screen size larger than the game (1024x768, 1280x720+) avoids it, and Fit game window then crops to the client
  (frame detection). The "fit font was not found" box was the game's own check through `EnumFontFamiliesA` with the
  Shift-JIS name (gdi32/0002 only covered `CreateFontIndirectA`): extended.
- **Ever17 builtin movie white bar = quartz IVideoWindow coordinate bug (2026-12-08 logs, 1280x720, crop on)**: the game
  owns the video window (`put_Owner`, `WS_CHILD`) and sets Top 0, Left 0, 801x601. Upstream quartz reads the position with
  `GetWindowRect` (screen) and writes it with `SetWindowPos` (parent client): `put_Top(0)` → (243,0), `put_Left(0)` → (0,73),
  73 = the owner's client top on the desktop. Native quartz was correct. Fix: `quartz/0005`. Affects any game that positions
  an owned video window with put_Left/put_Top while its window is not at the desktop origin.
- **Ever17 "fit font was not found" = Himmel Edition looks up Consolas (2026-12-08 logs, patch set 51)**: right before the
  popup the game calls `EnumFontFamilies("Consolas")` (`font_EnumFonts facename = L"Consolas"`); the prefix has no Consolas
  (Vista+ font). A `WineFontManager` replacement (Consolas → Lucida Console etc.) removed the popup but made the game draw
  text through GDI with clipped letters (next finding). **Reverted** (owner decision: click OK on the popup); `WineFontManager` now
  only deletes those legacy Replacements. `gdi32/0003` (CJK fixed-pitch tmMaxCharWidth cap, an earlier wrong guess) reverted too.
- **Ever17 Himmel clipped letters = tmMaxCharWidth ratio (2026-12-08 logs, real Consolas test)**: once "Consolas" is found the patch
  draws each letter with `ExtTextOut` into a 128x128 32bpp DIB (read directly, no blits) and places letters at a fixed pitch. It picks
  lfWidth by narrowing until `tmMaxCharWidth` <= its cell (50 for -50). Real Consolas Bold: Max = 1.52 x Ave → stops at Ave 33 (fits);
  Lucida Console (Max ~ Ave) stopped at 46 → right third of every letter cut off. The earlier "Lucida works when forced" was the
  game's own fallback renderer (font not found → no GDI text, but the popup). `gdi32/0005` gave Consolas substitutes Consolas's ratio; reverted with the replacement (owner: just click OK on the popup).
- **wined3d CSMT "Enabled" was serialize mode**: `WineD3DConfigDialog` passed `csmt=0x3`; bit 0x2 is
  `WINED3D_CSMT_SERIALIZE` (CS thread runs each command synchronously, debug only). Now passes 0x1 like upstream
  (stored value stays "3"). Affects containers with dxwrapper = WineD3D only (DXVK containers set no WINE_D3D_CONFIG).

- **Build 41 containers did not boot: slim ImageFS broke 30 bionic libraries.** The ImageFS is
  Android/bionic-linked (`usr/lib/libc.so -> /system/lib64/libc.so`). 30 libraries (libX11, libpulse,
  libpulsecore/common, libasound, libsndfile, libFLAC, libandroid-shmem/-support/-glob/-sysv-semaphore,
  libadrenotools, the `lib*_hook` preloads, cairo, MangoHud, 2 GStreamer plugins…) carry a LOAD segment
  appended after linking (`.note.android.ident` + `.dynstr` at a 64 KB aligned vaddr). `llvm-strip
  --strip-debug` packed it to an unaligned file offset (e.g. libFLAC: offset 0x45904, vaddr 0x60000,
  align 0x10000); bionic refuses such files. Fix: keep the original when the program headers change,
  `elf-align-check.py` guard, `ImageFsInstaller.LATEST_VERSION` 23 (reinstalls system files + Wine on
  next start, keeps `home`/containers).

- **Kanon (RealLive, English patch) "Font setup" on every start, `????` in its dialogs (2026-12-13 screenshots)**: ACP 1252.
  The game is ANSI/Shift-JIS; its font list showed `gdi32/0002`'s Shift-JIS names as cp1252 mojibake (`, l, r , o–¾'©` =
  ＭＳ Ｐゴシック) and its configured Japanese face never matched. Fix: automatic `ja_JP.UTF-8` for Japanese programs
  (`JapaneseGame`). First device run (APK 60) still showed mojibake: the locale never reached Wine (see Japanese locale row: ntdll.so byte patch, APK ≥ 61).
- **If My Heart Had Wings RE_EN (AdvHD) asks for `MS ゴシック` with half-width "MS"** (vnfont report): added to the substitute names. Its fatal `[...s:START]がオープンできません` (cannot open the START script) is a missing/unpatched script file, not a font; re-run the English patch on APK ≥ 61.

- **Games on D: (Android shared storage) could not VirtualProtect their code (2026-12-13 logs: IMHHW RE_EN, Yume Miru, G-senjou)**:
  `/storage/emulated` is mounted noexec, so `mprotect(PROT_EXEC)` on Wine's file-backed image mappings fails (EACCES). Wine logs
  `map_image_into_view failed to set 60000020 protection ... noexec filesystem?` for each affected section (AdvHD.exe `.meru2`, RE_EN's
  proxy `lua5.1.dll`, yumemiru.exe, KiriKiri plugins), and later `VirtualProtect` to any executable protection on those pages returns
  STATUS_ACCESS_DENIED (`set_protection` → `set_vprot` → `mprotect_range`, which also stops at the first failing chunk). Hook/patch DLLs
  that rewrite code (translation patches, packers) fail silently. Code itself ran because Box64/FEX only read guest code. Fix: second
  `ntdll.so` byte patch (chained after the LC_ALL one): `mprotect_exec` (0xbc0ec, -O0 body rewritten in place) retries without
  PROT_EXEC. Suspected cause of IMHHW `[SysVoice.arc:sys:START]がオープンできません`; owner to confirm. VN debug now also logs
  `warn+module` (failed LoadLibrary) and `reg` (registry lookups).
- **G-senjou no Maou (KiriKiri 2) movies (2026-12-13 logs)**: `krmovie.dll` is never loaded (no quartz either); the game only draws through
  DrawDib. Either the file is missing from the folder or LoadLibrary fails silently: the next VN-debug log shows `warn:module`.

- **IMHHW Steam copy + Steam emulator hangs at start (2026-12-14, 5 logs, WoWBox64 Performance TSO)**: the noexec patch works (no
  `noexec filesystem?` lines). Game folder loads a `WINMM.dll` proxy, `lua5.1.dll`, an emulator `steam_api.dll` (writes
  `HKCU\Software\Valve\Steam\ActiveProcess`) and, on a second thread, `SOVEREIGN.dll` (reads `SOVEREIGN.ini`). 4 of 5 runs: main thread
  blocks idle at a different point each time (after `ActiveProcess\pid`, after `steam.dll`/`gameoverlayrenderer.dll` probes, in D3D setup)
  holding a heap-range critical section; other threads time out on it, once with owner `0000` (lock state inconsistent). 1 run: main thread
  took an unhandled exception (AeDebug lookup) and spun at 100%. No Wine error before it: timing/emulation, not a missing API. Suggested
  FEXCore for the shortcut (ef also crashes only under WoWBox64). If FEX fixes it, consider FEX as the 32-bit default.

- **IMHHW on FEXCore (2026-12-14, 7 logs)**: starts reliably on FEXCore (WoWBox64 hung, see above). Movies (`.DAT` MPEG-1 → MPEG-I
  Stream Splitter → winegstreamer MPEG Video Decoder → the game's own renderer, which refuses YV12/YUY2/UYVY and takes RGB24 1280x720)
  decode at the full 30 fps (~90 samples per 3 s per stream), X++ presents 58-60/s, no thread above ~35% during playback. Only a 1.5-2.5 s
  freeze when a movie starts (graph build; one game thread 90-99%, presents 0). These runs had VN debug on (quartz/reg traces, ~40k quartz
  lines per short movie, formatted in emulated code). **Wrong guess**: owner reports the hitch every ~3 s without logs too.
  **Real cause (2026-12-14 20:15 log)**: the game plays short looping `EFMOVIE_*.DAT` clips (~0.94 s) in two graphs; on each EC_COMPLETE it calls
  `SetPositions(0)` + Pause + Run. Every sample after the seek was stamped from 0.3947 s (mpegpsdemux keeps the first SCR/PTS; wg_parser's
  FIXME "stream time vs buffer PTS"), so each loop sat on a frozen frame ~0.4 s. Fix: `winegstreamer/0003` rebases MPEG-I splitter times to 0
  (PE side; the unix `wg_parser` cannot be rebuilt). Also affects first-frame delay of every MPEG-1 movie (Majikoi, Ever17).
  **Still stopping after 0003 (20:30 log)**: the game restarts a loop only on the graph's EC_COMPLETE (video *and* DirectSound renderer).
  Each seek flushes the MPEG audio decoder while its streaming thread pushes; `wg_sample_queue_flush(all)` dropped the busy sample
  (`err:mfplat:wg_sample_release ... still in use, trouble ahead!`) and leaked its IMediaSample; after 1-2 leaks the splitter's audio thread
  blocks in `BaseMemAllocator_GetBuffer`, no audio EOS, no EC_COMPLETE, loop stops (graph 2 after its 1st leak, graph 1 after its 2nd).
  Fix `winegstreamer/0004`. **Still stopping with 0004 (20:39 log)**: no more lost samples, but the stale sample pushed during the flush stays
  referenced by mpg123audiodec, which with the splitter's 3 audio buffers (decoder keeps 2) still starves `GetBuffer()`. Real fix
  `winegstreamer/0005`: begin_flush flushes downstream, then flushes the transform under `stream_cs` (Receive's lock). Remaining per-loop gap ~0.14 s (video EOS → DirectSound drain → game's Pause/seek/Run), inherent to how it loops.
  **Patch set 58 (20:46 log)**: movies keep looping (owner confirmed, no stop). A later real-time "3D" scene runs at 14-23 presents/s with one
  AdvHD thread at 87-94% and nothing else busy: CPU-bound emulated code (game logic + the i386 DXVK d3d9 frontend, both under FEX; no Wine
  traces besides the per-frame registry reads). Suggested FEX preset Performance (TSO off) and VN debug off; perf log `config:` now records
  `fexPreset=`.
  **FEX Performance, VN debug off (20:52 log)**: the scene is still 14-25 fps with the game thread at 82-96% (t=66-81 s), another section 33 fps
  at ~70%. Suspect the VN default CPU affinity `0,1` (`Container.getFallbackCPUList`, applied to the game process by
  `assignNativeTaskAffinity` → `SetProcessAffinityMask`): on the owner's phone cores 0-2 are the 2.0 GHz little cores (3-6 2.8 GHz,
  7 3.19 GHz). **Confirmed (21:12 log, cores 3-7, still VN debug on)**: the scene went to 25-39 fps with the thread at 63-73% (was 14-25 fps
  at 82-96%). Default changed to skip the slowest cluster (`Container.getFallbackCPUList`), with a one-time migration of saved `0,1`.
  Settings → Fonts: the installed font file list is folded (count + expand, "Remove all") since a 300-file pack buried the settings below.
  The main thread also re-reads its 15 config registry values every frame (~2800 times per run): harmless without the `reg` trace.
  **Japanese locale crashes it**: after reading its registry settings under `ja-JP`, `err:msvcrt:_invalid_parameter` then 0xc0000417
  (CRT invalid-parameter abort) on the main thread. The Steam English build is Unicode and does not need the Japanese locale (auto
  detection correctly left it on default): use the default locale.

- **Fate/hollow ataraxia (64-bit OpenGL, `hollow-win64vc14-release.exe`) stuck at ~20 fps (2026-12-14, 5 logs, FEXCore, cores 3-7)**:
  13-21 presents/s in gameplay while the game process uses ~25-30% of one core (main thread ~3-6%) and X++ is idle
  (present→complete 0.2 ms). The intro presents a steady 60/s, and 1193-1456/s with the X++ FPS limiter at 0, so the GL→X++ path
  is not the limit. **Same on freedreno, Zink (Turnip) and wined3d** (owner): not the `FD_MESA_DEBUG=sysmem` guess. 20.0/15 fps are
  60/3 and 60/4: suspect the game paces with a timing primitive (Sleep/timer/vblank wait) that rounds up under Wine, or the X++ 60 fps
  limiter quantizing slightly-too-slow frames. It never calls DwmFlush; taps do not change fps. Added: perf log `gpu: busy=% clock`
  (kgsl sysfs) and VNprobe `timing.*` tests in a 64-bit build (`C:\vnprobe\vnprobe64.exe timing.`, log `D:\vnprobe64-log.txt`).
  Next data: GPU line + gameplay with limiter 0 + the timing log. Side finding: an mmdevapi assertion (`mmdevapi_private.h:120`)
  after an ALSA "prepare failed" when the app goes to the background.
- **Engine media replication (2026-12-15, lab)**: per-engine notes in `tools/vnprobe/engines/` (HSP3, YU-RIS, MCI idioms, AdvHD
  texture renderer, RenderFile engines, NScripter, System 4, others) and `engine.*` VNprobe tests (36; lab 20 → 31 pass). Wine gaps
  fixed: mciqtz32 ignored `play … wait`, never re-notified a replay started from the MM_MCINOTIFY handler, and failed `seek to`
  (`mciqtz32/0001`); `put destination` read the rect as l/t/r/b instead of x/y/w/h (`0002`); DrawDib restarted the decompressor every
  frame for compressed input → black (`msvfw32/0001`); IMediaPosition CanSeek*/preroll (`quartz/0007`); video window forwards WM_CHAR/
  WM_SYS* keys, HideCursor (`0008`); **our own `quartz/0002` made MCI movies inside a game window invisible** (async show then
  put_Owner's style read-modify-write cleared WS_VISIBLE) → `0009`. Remaining stubs: filtergraph SetRate/GetAvailable/AddSourceFilter,
  window GetRestorePosition, IVideoFrameStep, qedit IMediaDet bitmap grab.
- **Lab trial runs (2026-12-15)**: Ikikoi (CatSystem2), Mizuchi (Liar-soft, MPEG-1 1280x720@60 via RenderFile → VMR7: all 236 frames),
  Sharin no Kuni (KiriKiri 2, windowed GDI/DrawDib), AmbivalenZ (System 3) work. CatSystem2 config property sheet clips labels: "MS UI
  Gothic" → IPAPGothic has much wider kana (same cause as the Grisaia overflow; the real Windows font pack fixes it). **minori BSF:
  windowed DirectDraw primary with swap interval 0 wrote into the GL front buffer; Wine 11's EGL surfaces emulate it by reading the
  front buffer back after each swap, which Mesa returns black → only the newest glyph visible.** Fix `ddraw/0001`: present the primary
  instead (copy to back buffer, present the window rect). ddraw1/ddraw7 conformance identical to vanilla. Same EGL path on the phone:
  possibly why Sharin no Kuni / Ever17 needed DirectDraw wrappers there (owner to try without a wrapper).
- **KiriKiri krmovie replicated (2026-12-15, lab with the real krkr.exe + krmovie.dll from the KiriKiri 2 SDK)**: notes in
  `tools/vnprobe/engines/kirikiri.md`, VNprobe `engine.krkr.*` (11 tests; all fail on vanilla 11.9, all pass patched). Modes: overlay
  (default renderer + child window), layer (own RGB32 buffer renderer, frame events from graph position), mixer (VMR9 renderless +
  own allocator, KAG3 default). Fixes: MPEG splitter accepts MPEG1Video/VideoCD input (`.mpv`/`.m1v`/`.dat`, `winegstreamer/0007`);
  seeks in rebased time and land on the requested frame (`0008`); a seek on one pin updates every pin (`0009`); graph position no
  longer leads the shown frame by 200 ms / re-adds paused time (`quartz/0010`); VMR9 mixing mode RGB32 only (RGB24 → R8G8B8 surface →
  krmovie crash, `0011`); IVMRMixerControl9/IVMRMixerBitmap9 store settings instead of E_NOTIMPL (script errors, `0012`, not drawn);
  DirectSound renderer EOS race stopped ~1 loop in 6 (`0013`); `IPin::ConnectedTo` no longer takes the filter lock (WMV mixer movie
  end deadlock ~1 in 3, `strmbase/0001`, static lib linked into quartz/qasf). Owner: krmovie games (mixer-mode movies, loops).
- **Gamepad registry churn is harmless**: the `{6c53d5fd}` HID interface registry reads every ~2 s are xinput's
  `update_controller_list` poll (2000 ms) and `IG_00` winmm's `joyGetPosEx` → `find_joysticks`; read-only. winedevice's ~5% CPU is the
  winebus SDL loop (`SDL_WaitEventTimeout(10)` → `SDL_Delay(1)`, ~1000 wakeups/s); a libSDL2 byte patch could cut it (not done).

- **SDL_mixer games crashed when there is no MIDI output (2026-12-24, found by the test mode's player).** `midiStreamOpen` freed a stream it could not open but left it in
  Wine's list; the next open read freed memory. ONScripter/PONScripter open one per piece of music. Fixed by `winmm/0004` (APK >= 86); crash address in `ucrtbase` `memcmp`.
- **DDLC Plus black screen = Wine 11.9 ARM64EC bug (2026-12-23 log, build 80).** `RtlRaiseException` stored a context that points into itself. When a vectored
  handler answers "continue", the exception is raised again forever. DXVK's `d3d11.dll` (winpthreads) has such a handler for the thread name exception
  `0x406d1388`, so any 64-bit program (Unity Mono above all) whose threads name themselves after Direct3D started hangs; here the thread that creates the save.
  Fixed by a byte patch on `aarch64-windows/ntdll.dll` (upstream 6e8bf98436). **Never rebuild that ntdll.dll**: the runtime's own has FEX changes
  (`RtlWow64SuspendThread`, `libarm64ecfex.dll`). `tools/vnlab/repro/ntdll-raise-continue.py` runs the shipped and the patched code; the slim step of the APK
  build checks with `check-binary-patches.py` that every byte patch still applies.
- **`FEX_SMCCHECKS=full` in the owner's preset CUSTOM-1** (left from the BGI packer test) was active in the DDLC Plus and Steins;Gate logs: one thread at 100% for
  most of the loading time. `[vnsummary]` now names it.

- **Android's shared storage (FUSE) made Wine list whole folders (2026-12-25, Da Capo).** Every miss of a name of at most 8 characters without "~" listed the folder (taken for a possible
  DOS short name), every other miss asked four times whether the folder ignores case, and `FindFirstFile` with an exact name always listed it. Three chained byte patches on `ntdll.so`
  answer a missing name with one or two requests (`tools/vnlab/repro/fuse-*`, tested against the shipped code under qemu). Helps every game on D: that looks for many files or save slots.

- **esync loses signals** when a manual-reset event is reset right after `SetEvent`, or pulsed (`tools/vnlab/repro/esync-events.c`; Hanachirasu's late
  buttons, fixed by `WINEESYNC=0`). Another engine with buttons that react late: try `WINEESYNC=0` in its shortcut's variables.

