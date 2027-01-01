# Display modes, full screen and mouse position (swarm agent 4)
2026-12-22. Method: Wine 11.9 source, symbols of the bundled runtime's winex11.so/win32u.so, Xvfb lab runs of a new probe (`modeclick`). X++ and the phone were not run.

## Summary
1. The missing 1024x768 comes from win32u, not from the X server: modes are limited to the X screen size. A per-shortcut screen of 1280x768 or 1280x960 adds it, with no code [tested, lab].
2. A full-screen mode smaller than the screen is NOT stretched in the virtual desktop: it sits 1:1 in the top-left corner and clicks are exact [tested, lab]. Only "Fit game window" (X++, off by default) enlarges it.
3. "Fit game window" ignores a window under 1/4 of the screen, e.g. 640x480 on 1600x900 or 800x600 on 1920x1080 [source].
4. Adding RandR modes to X++ would do nothing: the runtime's winex11.so is built without XRandR and XVidMode [tested: binary strings].
5. All standard modes at a 1280x720 default are possible (X screen larger than the initial Wine mode, then crop to the current mode). The Wine side works in the lab; the app/X++ side is a medium-large change.

## Findings

### 1. The mode list is the screen size plus smaller standard sizes
- Breaks: games that need a mode taller than the desktop (QLIE wants 1024x768; known in docs/FINDINGS.md) at the default 1280x720.
- [tested] `modeclick list` in `explorer /desktop=shell,<size>`:
  - 1280x720: 640x480, 800x600, 960x540, 1280x720.
  - 1280x768: the same plus 1024x768 and 1280x768.
  - 1280x960: the same plus 1152x864 and 1280x960.
  - 1600x900: also 1024x768, 1152x864, 1280x768, 1440x900, 1600x900.
  - Every size comes in 8, 16 and 32 bpp at 60 Hz.
- [source] `win32u/sysparams.c` `get_screen_sizes` / `get_virtual_modes` (about lines 2040-2170): a fixed table filtered by the "physical" size, which is the X root size (`add_virtual_source`, about 2718).
- Fix (small, low risk): advise a per-shortcut screen size of 1280x960 for such games. 1280x960 is better than 1280x768 (more modes; integer 2x of 640x480). `core/VnEngine.kt` could say so for QLIE. The default stays 1280x720.
- Auto-detect is weak [source]: a refused mode logs only `err:system:NtUserChangeDisplaySettings ... returned -2` (no size; needs `err+system`), and a game that enumerates modes first never calls it. A static engine hint is more reliable than reacting to the failure.
- Phone check: set the shortcut's screen size to 1280x960 and start the QLIE game.

### 2. Smaller full-screen modes are not scaled; mouse mapping is correct
- Affects: every old full-screen VN (640x480 / 800x600) in a larger container: small picture, top-left.
- [tested] `modeclick gdi 640 480` at 1280x720 and `gdi`/`d3d9 1280 720` at 1600x900: mode change returns success, `SM_CXSCREEN` and the monitor rect follow, the cursor clip follows, the picture is 1:1 at (0,0), and `WM_LBUTTONDOWN` equals the X position (600,440 -> 600,440). In exclusive D3D9/DirectDraw the rest of the desktop turns black.
- This does **not** reproduce the docs/STATUS.md "Open work" note (1280x720 on 1600x900 stretched, mouse not scaled). The old `modeclick.c` no longer exists, so its setup is unknown. It may have run outside the virtual desktop [guess]. The note should be re-checked before anyone works on it.
- [source] In virtual desktop mode `apply_display_settings` returns success without calling the driver (`sysparams.c` about 4404); the virtual source takes the new mode as its physical size, so there is no DPI scaling.
- Outside the virtual desktop one lab try gave only 1280x720@0 and `BADMODE`; not investigated, so it is not offered as an alternative.
- Fix: the existing "Fit game window" crop already scales the game window and maps touch with the same rect. See finding 3.
- Phone check: 640x480 full-screen game at 1280x720, Fit off (expect a small picture top-left), then Fit on.

### 3. "Fit game window" is off by default and skips small windows
- [source] `ludashix11/src/native_screen.cpp` about line 748: the topmost layer must cover >= 1/4 of the screen (`visibleW*visibleH*4 < W*H` -> skip). 640x480: 33% of 1280x720 (ok), 21% of 1600x900, 15% of 1920x1080. 800x600: 23% of 1920x1080.
- [source] `XServerDisplayActivity` about lines 1603 and 2134: global preference `fit_game_window`, default false.
- When skipped, the search goes on to the desktop layer below, so nothing is cropped.
- Fix (small, low-medium risk): accept, regardless of the 1/4 rule, a layer at (0,0) whose size is exactly a standard game mode (640x480, 800x600, 960x540, 1024x768, ...). Optionally apply that narrow rule even with Fit off ("auto full screen"). Risk: a windowed program parked at (0,0) with such a size gets enlarged too; a sidebar switch covers it. Test it in `ludashix11/tests` next to the existing crop tests.

### 4. X++ RandR / VidMode work would not reach Wine
- [tested] `wine-11.9-arm64ec.wcp` (the pinned download): `aarch64-unix/winex11.so` contains "XRandR support not compiled in." and "XVidMode support not compiled in.", has no libXrandr/libXxf86vm name, and NEEDs only libX11 and libXext among X libraries.
- [source] So only the NoRes settings handler exists (`winex11.drv/display.c`: one mode = screen size, 60 Hz).
- [source] `isSelectedWineXrandrCapable` returns false, so the app removes `EmulateModeset`/`EmulateModelist`. The panel refresh rates advertised through RandR (`advertisePanelRefreshRates`, `native_randr.cpp`) are not seen by this Wine.
- Consequences: games always see 60 Hz [tested: lab reports 60]; `SetDeviceGammaRamp`/`GetDeviceGammaRamp` should fail on the phone, so GDI gamma fades do not show [source: `xvidmode.c` without the library; lab Xvfb also returned FALSE]. DirectDraw's gamma control object answered S_OK [tested], whether it changes the picture was not checked.
- winex11.so cannot be rebuilt here; X++ already offers RandR 1.2. Not worth any work.

### 5. All modes while keeping 1280x720 as the default (design, not needed now)
- [tested] Xvfb 1600x1200, `explorer /desktop=shell,1600x1200`, then a helper calls `ChangeDisplaySettings(1280x720, CDS_UPDATEREGISTRY)` and exits. The next programs start at 1280x720, get 13 sizes including 1024x768, switch to 1024x768 full screen, and after exit the mode is 1280x720 again. The X desktop window stayed 1600x1200.
- [tested] The other way round does not work: with desktop 1280x720 and a 1600x1200 X screen, 1024x768 is offered and accepted but the picture is clipped at y=720 (the X desktop window stays 1280x720).
- The desktop window's size after a mode change was not consistent across runs (one run shrank it to 1024x768), so X++ must not use it as the signal.
- Needed: (a) X screen = a large size; (b) a helper like `vnclip.exe` that sets the start mode and reports `WM_DISPLAYCHANGE` to the app; (c) X++ shows the rect (0,0,mode) through the existing crop, touch mapping reading the same rect; (d) check input overlays, DisplayX, magnifier, screenshots, frame gen; (e) the Java X server has no crop, so native X++ only.
- Size: medium-large (roughly 300-500 lines plus tests). Risk: medium-high (every game goes through the crop). Do it only if several games need tall modes and the per-shortcut size is not enough.

## Checked and fine
- [tested] 8 and 16 bpp modes are listed; DirectDraw 8-bit exclusive 640x480 with a palette and a colour fill works (`SetDisplayMode`, `SetPalette` return 0).
- [tested] One monitor reported; virtual screen = current mode; work area and cursor clip follow the mode.
- [tested] Click coordinates are exact in smaller modes (GDI; D3D9 and DirectDraw 8-bit one click each at 640x480).
- [source] RandR mode emulation settings in the registry are irrelevant inside the virtual desktop.
- Borderless or captioned windows larger than the screen: already analysed in docs/FINDINGS.md (Ever17); nothing new.

## Open questions
- Lab only, one run: DirectDraw 8-bit after the switch from 1280x720 showed only rows 240-479 of 640x480 (240 = 720-480, so perhaps a stale GL drawable height). D3D9 showed white instead of the clear colour. Both may be llvmpipe/Xvfb effects; on the phone the path is Zink/DXVK through X++. Worth one look with an 8-bit DirectDraw title.
- Not tested: minimise on focus loss when the app is backgrounded (does X++ send FocusOut, and does an exclusive-mode game restore its device afterwards?).
- Not tested: any of this on X++ (`ludashix11_host` was not built), and what the phone shows around a small full-screen window.

## Probe
`modeclick.c` (mingw i686; `list | gdi|d3d9|ddraw W H [bpp] | set W H`; prints metrics, monitor, clip, clicks; `MC_LOG=file` when started through explorer) is `tools/vnlab/repro/modeclick.c`.
