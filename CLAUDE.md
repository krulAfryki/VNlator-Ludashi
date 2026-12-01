# VNnlator: agent handoff

Read this first. It is the shared memory for any agent working on this repo.
**Update the "Status" and "Open work" sections before you finish a task.**

## Project goal

A fork of Winlator Ludashi (Android Wine/Box64/FEX app) tuned so **Windows visual
novels (VNs) just work**: one Wine runtime, working movie/video playback, minimal
per-game fiddling. The owner tests on a phone (Adreno 830, Turnip/Zink) and works
from the phone; **builds happen only in GitHub Actions**, never on the owner's device.

Guiding rule: patch a strong base (Winlator) instead of bundling other projects.
If a bug is rooted in Wine, fix it with a small source patch in `wine-patches/`,
not by switching Wine versions per game.

## Working rules for agents

- **Branch:** active work branch is `claude/visual-novel-winlator-compat-2xmuv8`.
  Before starting, `git fetch` and read `git log` on it. If another agent may be
  active, work on a new branch `claude/<topic>` from it and say so here.
- **Don't collide:** one agent per branch. Record what you are doing in
  "Open work" (with your branch) when you start, and clear it when done.
- **Builds:** push → `.github/workflows/build-apk.yml` builds a debug APK
  (artifact `VNnlator-debug-<run>`) and the patched Wine DLLs
  (artifact `wine-patches-<run>`). Workflow runs on pushes to `claude/**`.
  `build.yml`/`steam-port.yml`/`native-x11-test.yml` are upstream workflows
  (need upstream signing secrets / other branches): ignore them.
- **Signing:** debug builds use the committed `app/vnnlator-debug.keystore`
  (password `android`, alias `androiddebugkey`). Never change it, or users
  must uninstall to update.
- **Don't commit** downloaded assets (`imagefs.tar.zst`, `wine-*.tar.xz`,
  `assets/wine_patches/`); they are gitignored and fetched/built in CI.
- Owner sends logs as zips. They are huge; analyze with grep/sed, never read whole.

## Architecture of our changes

| Area | Where | What |
|---|---|---|
| Default runtime | `app/build.gradle` (`downloadBundledWine`), `WineInfo.MAIN_WINE_VERSION`, `ProtonPackageManager.DEFAULT_IDENTIFIER`, `res/values/arrays.xml` `wine_entries`, `ImageFsInstaller.installWineFromAssets` | Bundles vanilla **Wine 11.9 arm64ec** (WinNative-Components `.wcp`, size+SHA-256 pinned) as `assets/wine-11.9-arm64ec.tar.xz`, installed with an XZ fallback. Proton builds remain downloadable. |
| Wine source patches | `wine-patches/<dll>/*.patch`, `.github/scripts/build-wine-patches.sh` | CI clones `wine-11.9` upstream, applies patches, builds i386 PE DLLs (`MODULES=(...)`), stages them in `assets/wine_patches/wine-11.9-arm64ec/lib/wine/i386-windows/`. |
| Patch overlay | `core/WinePatchOverlay.java`, called in `XServerDisplayActivity` after `setWinePath` | Copies staged DLLs over the installed runtime, then applies hash-guarded byte patches from `assets/wine_binary_patches/<runtime>.json` (for NDK-built unix `.so` files CI can't rebuild). Runs once per patch-set hash (marker `.vn_patches` in the runtime dir). |
| VN debug toggle | `core/VnMediaDebug.java`, Settings → Logs | One switch: WINEDEBUG media channels (quartz, strmbase, wmvcore, mf*, dmo, loaddll, …) + bounded `GST_DEBUG`, and enables log capture. dsound/mmdevapi/seh deliberately excluded (log spam made games stutter). |
| Native X server fixes | `app/src/main/cpp/ludashix11` (`NativeScreen::ReadPresentedPixels`, `AliasPresented`, `IsWindowTransparent`) | Window reads return presented frames; whole-frame copies from hidden windows become GPU alias layers; opacity-0 windows not composited. Host-testable: `cmake -S app/src/main/cpp/ludashix11 -B build && cmake --build build`, then `python3 tests/<test>.py build/ludashix11_host`. |
| Hardware video decoding | `app/src/main/cpp/gst-vnnamc` (plugin + host tests), `.github/scripts/build-gst-vnnamc.sh`, `core/HwVideoDecode.java`, Settings → Experimental | GStreamer plugin with Android MediaCodec (NDK, no JNI) decoders ranked above gst-libav; winegstreamer picks them automatically. Off by default; when on, installed to `imagefs/usr/lib/gstreamer-1.0-vnnlator` and appended to `GST_PLUGIN_PATH`. See its README. |
| CI | `.github/workflows/build-apk.yml` | Native X server host tests, patched Wine DLLs, gst-vnnamc (host tests + NDK build against imagefs libs), debug APK. No secrets. |

Adding a Wine fix: write the patch against `wine-11.9`, put it in
`wine-patches/<dll>/`, add the DLL to `MODULES` in the build script, add a row to
`wine-patches/README.md`. Test the build locally if possible:
`apt-get install gcc-mingw-w64-i686 flex bison` then run the script with `RUNNER_TEMP` set.
VNs are almost all 32-bit, so i386 DLLs cover them; arm64ec DLLs are not built yet.

## Key findings (evidence from logs)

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
- **Codecs / hardware decoding research.** All three Wine media APIs decode through GStreamer
  (Media Foundation sources default to the GStreamer byte stream handler;
  `DisableGstByteStreamHandler` unset). The imagefs has GStreamer 1.26.1 + gst-libav on FFmpeg
  7.1 (x264/x265 libs, dav1d, aom, theora, xvid; built `--disable-mediacodec --disable-jni`),
  so software codec coverage is broad and there is no hardware path. Wine 11.9's `winedmo.so`
  (FFmpeg demuxer) needs FFmpeg 8 (`libavcodec.so.62`), which the imagefs lacks, so it fails
  to load; harmless because MF uses GStreamer by default. Hardware decoding on Android means
  MediaCodec; the gst-vnnamc plugin provides it to winegstreamer. It only helps
  H.264/HEVC/VP8/VP9/AV1/MPEG-2/4 movies; WMV/VC-1/Theora (most older VNs) have no hardware
  decoder on current Snapdragons. A full custom Wine WCP build was not needed for this.

## Status (update me)

| Game | Engine / movie path | State |
|---|---|---|
| Narcissu 2 | n/a | Works perfectly |
| Hoshi Ori Yume Mirai | SiglusEngine (own movie path) | Works; log clean |
| Sabbat of the Witch | KiriKiri, krmovie → VMR9 renderless (own D3D9 device on a child window); feathers overlay via buffer renderer | Works (confirmed on device, build 11). Re-check after the alias change. |
| White Album 2 | DirectShow `RenderFile`, WM ASF Reader → VMR7 (child video window) | Cutscenes work (qasf patch). High CPU/choppy mouse during movies → X server alias path, **awaiting device test** |

Other branches: `claude/winlator-vn-features-2hu48b` (another agent) adds a VNDB tab,
playtime dialog and Wine font/anti-aliasing setup; it merges this branch periodically.
Media/Wine work stays on `claude/visual-novel-winlator-compat-2xmuv8`.

## Open work

- [ ] Owner to test: Sabbat cutscene (white rectangle gone?), WA2 mouse with debug toggle off.
- [ ] Owner to test WA2 movie CPU/power/mouse with the alias path.
- [ ] Owner to test hardware video decoding (Settings → Experimental) with an H.264/HEVC movie
      game; check the log for `vnnamc` registration lines.
- [ ] Java X server (non-native display mode) lacks the readback fix.
- [ ] Possible: build arm64ec variants of patched DLLs for 64-bit games.
- [ ] Possible: upstream the two Wine patches.
