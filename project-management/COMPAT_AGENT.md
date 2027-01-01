# Compat Agent Journal

> Historical entries may name retired branches/model names; current workflow is in `AGENTS.md`
> and `docs/GIT_WORKFLOW.md`. Keep new entries short: what was done, commit, evidence, status.

Keep entries short: what was done, commit, status.

## Done
- Bundled Wine 11.9 as default; VN media debug toggle (`f5acae2`, x11drv channel `418d481`)
- quartz VMR9 patch, KiriKiri movies (`e422b2d`): cutscene now decodes and renders
- qasf per-stream threads, White Album 2 (`2c67049`): cutscenes confirmed working on device
- Fixed debug signing key; debug APK workflow (`3eeaf30`, `7cb44c4`)
- Native X server: presented frames readable via CopyArea/GetImage; opacity-0 windows not composited (`f1c4f8a`). Fixes the white rectangle over Sabbat cutscenes. Host test added and run in CI.

- Native X server: whole-frame copies from hidden windows drawn as GPU alias layers instead of CPU copies (`1d0cb2a`, in build #12). WA2 still ~60% on the HUD.
- Hardware decoding (`b0e0530`) reverted: dropped by owner (issue #1).
- Issue #1 (movie CPU): Performance log toggle (per-thread CPU, clocks, X server copy counters, `[vnperf]` lines); log capture batched (was one UI task + flush per line); guest output no longer echoed to logcat. Measured decoding: ~5% of one core. HUD CPU % is clock-based, not usage. In build #13 (`cbe93a3`).
- Code review: X server CPU-copy fallback skips a redundant background read and zero-filled scratch buffers (`598a7d6`). Not built yet. To watch in the performance log: `alias_materialize` per second should be ~0 during movies (if not, small writes to the game window force full-frame CPU copies).

- WA2 movie stutter: Wine WM reader picked audio over video while a large audio buffer was part-read (video froze ~0.4 s every ~0.6 s). Patch `wine-patches/winegstreamer/0001-...`, CI builds `winegstreamer.dll` (i386). CI script verified locally. Build #14 dispatched on owner request.
- X server: per-request-type traffic in the performance log (`top=`).
- Build 14 confirmed by owner: WA2 movies smooth (also Vulkan backend), Sabbat movies smoother at ~1.5 W.
- Grisaia: GDI frames (IncludeInferiors PutImage on the toplevel) were hidden under the D3D client window; X server now paints them through to children like real X (`test_gdi_over_present.py`).

- Build 15 confirmed by owner: Grisaia works; WA2 works on every display/backend combination.
- Senren＊Banka white movie: Wine EVR video samples lacked ConvertToContiguousBuffer, so MF video never flowed. Patch `wine-patches/evr/0001-...`; CI builds evr.dll (verified locally).

- Build 16 confirmed: Senren＊Banka opening movie plays.
- Grisaia 1080p static scenes ~8 fps: X server wrote GDI pieces into hidden parent + child and copied whole 8 MB buffers (COW vs in-flight renderer frames). Fixed; native threads named for the perf log.

- Grisaia 1080p static scenes still slow on build 17: renderer re-uploaded the whole 1080p CPU window per redraw. Now uploads only the changed rows. Cyanotype Daydream (CatSystem2) works.

- WA2 on X++: movie frames were two CPU copies (DRI3 pixmap → hidden window → toplevel); now zero-copy pixmap frames + GPU alias. Native threads keep names on JNI attach. CI wine-patch step got a timeout and retries (build 18 hung 20+ min on it; cancelled).

- X++ compositor retire thread spun in vkWaitForFences (up to 97% of a core); now polls with short sleeps. Build 19 cancelled in favour of 20.

- VNprobe (`tools/vnprobe`): Windows test app bundled in the APK (CI-built with mingw + ffmpeg test clips, ~16 MB in assets). Tests every movie/audio/graphics/font/locale/display path VN engines use and writes `D:\vnprobe-log.txt`. Installed per container as `C:\vnprobe` with a "VN Probe" shortcut (`core/VnProbeInstaller`). Untested on Wine so far (desktop Wine crashes in the agent sandbox).

- VNprobe run 1: found GStreamer `jpegdec` aborting the Wine process (MJPEG movies) → jpegdec/pngdec ranked NONE (FFmpeg decoders). Probe runs each test in a child process now.
- In-app "Update Wine patches & VN Probe" (Settings): downloads the latest patch set + probe from the rolling release `vn-patches-latest` (CI publishes it from this branch); CI skips the APK when only patches/probe/docs changed since the last APK.

## Reverted
- winex11.so byte patch (`c7a1780`): wrong fix, it hid child-window video. The overlay restores the original file on devices that got it.

## In progress
- Issue #1: CPU is not the problem (~14% of the phone during WA2 movies; HUD % is clock-based). Real issue was movie stutter, fixed in Wine (pending test). Grisaia stutter investigated next.

## Games
| Game | State |
|------|-------|
| Sabbat of the Witch | works; movies smoother at ~1.5 W (build 14) |
| White Album 2 | works smoothly incl. movies on every display server, ~1.4 W (build 21) |
| Senren＊Banka | works incl. opening movie (build 16) |
| Grisaia no Kajitsu | works; 1080p static-scene fps fix pending test; settings dialog cut off (font, investigating) |
| Narcissu 2, Hoshi Ori Yume Mirai | work |

## External services (host: what is sent)
- none added by VNprobe (it only writes a local log file)
- github.com release `vn-patches-latest` (+ GitHub's download host): manifest + zip download, only when the user taps Settings → Update Wine patches & VN Probe; nothing is sent besides the HTTP request (User-Agent `VNnlator`)
- github.com (WinNative-Components): Wine 11.9 download at build time and via the Components screen on user action, pinned SHA-256

## Requests for PM / features agent
- Features agent: Grisaia (CatSystem2) System Settings property sheet overflows its frame on Wine (Cursor/Frame Rate groups cut off). Japanese UI font metrics are the suspect; please check the dialog with your Noto CJK substitutes once merged (Noto has taller metrics than MS UI Gothic).

- Features agent (fonts, from VNprobe run 2 on build 22): Japanese face *names* do not resolve when the
  container code page is 1252: `ＭＳ ゴシック`, `ＭＳ Ｐゴシック`, `ＭＳ 明朝`, `メイリオ` → Arial (no Japanese glyphs);
  games commonly request these exact names. Please add FontSubstitutes (or font aliases) for them. Also the
  `MS Gothic`/`MS UI Gothic` substitutes have non-Windows metrics: proportional (A=10, あ=16 at 16 px; MS Gothic
  is fixed 1:2) and tall (tmHeight 24 for 16 px), so dialog units are 175x213 px per 100 DLU instead of ~150x150
  (Grisaia settings overflow). Metric-compatible free fonts: IPAGothic (fixed) / IPAPGothic / IPAMincho.

## Ready for merge
- [ ] yes — summary (what changed, how to test, what may break):
  Not ready. Issue #1 open; needs a build with the performance log and an owner test.

## 2026-12-03 status: ready to merge
Owner confirmed the tested games work; AIR (Steam, 64-bit) runs well with the FEX Performance
preset (default preset's TSO cost was the cutscene lag). Compat debugging paused until a new issue
is reported. Branch `claude/visual-novel-winlator-compat-2xmuv8` is ready for the PM to merge.

## 2026-12-05: alpha prep (compat branch)
- Defaults for new containers: WoWBox64 0.4.4 (bundled), Box64 preset "Performance (TSO)", CPU cores 0,1,
  graphics driver System. FEX preset default unchanged.
- Store integrations (Steam, GOG, itch.io) removed from the app, including the Rust Steam client and its
  assets. The features branch should drop any store-related UI it adds on merge.
- APK slimmed in CI: Wine 11.9 and ImageFS repacked without debug info (verified), Java deps used only by
  stores removed. CI writes `apk-build-status.txt` to the `vn-patches-latest` release.
- Build 41 regression fixed: the slim ImageFS had 30 misaligned bionic libraries (llvm-strip moved an
  appended LOAD segment), so containers did not boot. ImageFS version bumped to 23 (auto reinstall,
  containers kept). Features branch: on merge keep `ImageFsInstaller.LATEST_VERSION` ≥ 23.
- CI split into `build-apk.yml` (APK only, bundles the published patch set), `wine-patches.yml`,
  `vnprobe.yml`. Patch set `run` numbers now continue from the published set, not the workflow run.
