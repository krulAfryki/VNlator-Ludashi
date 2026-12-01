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
| CI | `.github/workflows/build-apk.yml` | Debug APK, no secrets. |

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
- **Child-window rendering without XComposite** (Sabbat: krmovie creates its own D3D9
  device presenting into a child window): Wine 11 renders child windows offscreen into a
  detached X window and copies it; this Android build has no XComposite, so the copy is blank
  → white rectangle over the movie (frames are decoded and presented fine). Fix:
  `wine-patches/winex11.drv/0001-...`, shipped as a binary patch to `winex11.so`.

## Status (update me)

| Game | Engine / movie path | State |
|---|---|---|
| Narcissu 2 | n/a | Works perfectly |
| Hoshi Ori Yume Mirai | SiglusEngine (own movie path) | Works; log clean |
| Sabbat of the Witch | KiriKiri, krmovie → VMR9 renderless (own D3D9 device on a child window); feathers overlay via buffer renderer | Feathers fixed by Wine 11.9. Cutscene now decodes/renders (quartz patch works) but a white rectangle covered it → winex11 binary patch, **awaiting device test** |
| White Album 2 | DirectShow `RenderFile`, WM ASF Reader → VMR7 | Cutscenes work (qasf patch). Mouse felt choppy, but that run had heavy debug logging; **re-test with the debug toggle off** |

Other branches: `claude/winlator-vn-features-2hu48b` (another agent) adds a VNDB tab,
playtime dialog and Wine font/anti-aliasing setup; it merges this branch periodically.
Media/Wine work stays on `claude/visual-novel-winlator-compat-2xmuv8`.

## Open work

- [ ] Owner to test: Sabbat cutscene (white rectangle gone?), WA2 mouse with debug toggle off.
- [ ] If the child-window fix causes problems elsewhere (games drawing GL/Vulkan into child
      windows), consider gating it, e.g. per container.
- [ ] Possible: build arm64ec variants of patched DLLs for 64-bit games.
- [ ] Possible: upstream the two Wine patches.
