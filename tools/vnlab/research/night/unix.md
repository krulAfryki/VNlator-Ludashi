# Agent `unix`: can we rebuild Wine's unix side? Partly yes.

## Results (most important first)
1. **`winegstreamer.so` can be rebuilt and works** [tested, qemu + Android 11 bionic linker + ImageFS GStreamer 1.26.1].
   `.github/scripts/build-wine-unix.sh` builds it with our patches (`wine-unix-patches/`). Same exports, same call table size
   (296 = 37 entries), same ImageFS dependencies. The real ARM64 parser, driven without Wine
   (`tools/vnlab/repro/wg-unix-harness.c`), compared with the shipped library:
   - MP4 with B-frames, 10 fps: first video frame at **0.2 s (shipped) vs 0.0 s (rebuilt)**;
   - MP4 with AAC: audio starts at 0.0232 s with a zero-length first buffer (shipped) vs 0.0 (rebuilt); later buffers equal;
   - WMV2: identical.
   Not tested: on a phone, inside Wine, H.264 hardware paths.
2. **All 32-bit games can get 4 GB of address space**: byte patch on `ntdll.so` (third one on that file), like Proton's
   default. `WINE_LARGE_ADDRESS_AWARE=0` restores Windows' behaviour. Applied by the existing overlay (always, not opt-in).
   [tested: the patched function run under qemu, `tools/vnlab/repro/laa-ntdll-test.c`; only the 32-bit cases without the flag change]
3. `ntdll.so`, `wineserver`, `win32u.so`, `winex11.so` **cannot be rebuilt faithfully** today: the runtime has an esync port
   (`server/esync.c`, ntdll `esync.c`, not in upstream) and GameNative Android patches of an unpublished revision; GameNative's
   newest published 11.3 patches partly reject on 11.9 (winex11 window.c, mouse.c, opengl.c). A rebuild would drop behaviour.
   `winealsa.so` has no Android patches and should work like winegstreamer (not tried).

## Source and build facts [tested on the downloaded .wcp, SHA-256 as in app/build.gradle]
- profile.json: "Wine 11.9 arm64ec - GameNative"; unix .so: clang 18 (NDK r27d), API 28, 4 KB LOAD alignment, RUNPATH
  /data/data/com.termux/files/usr/lib, configured under /home/runner/termuxfs/aarch64. PE DLLs: clang 21 (bylaws), built 2026-05-18
  from /home/runner/work/wine/wine.
- Build scripts and patches: github.com/GameNative/wine (branch wine-11.3, `build-scripts/`, `android/patches/`), newer versions in
  github.com/GameNative/proton-wine; link libraries from github.com/GameNative/termux-on-gha (release build-20260218).
- winex11.so needs libandroid-sysvshm, libXext, libX11 only (built without xrandr/xrender/xfixes/xinput2). winedmo.so needs
  FFmpeg 8 (libavcodec.so.62) which the app does not ship.
- Extra environment variables of the runtime's unix side (not upstream): WINEESYNC, WINE_X11FORCEGLX, WINE_NEW_NDIS,
  WINE_DO_NOT_UPDATE_IF_TABLE, WINE_ENUM_PHYSICAL_SETTINGS, WINE_FROM_ANDROID_CLIPBOARD.

## Runtime PE DLLs compared with stock 11.9
Method: the PE files carry full DWARF; `tools/vnlab/repro/pe-dwarf-compare.py` checks the declaration line of every function and
variable against upstream 11.9 (a real edit shifts many lines by one positive amount); plus a string comparison with WineHQ 11.9
DLLs. All 525 i386 modules and the key aarch64 modules. An edit that keeps line counts would not be seen.

| Module | Own changes (do NOT replace with a stock rebuild) | Arch |
|---|---|---|
| ntdll.dll | loader.c, rtl.c, ntdll_misc.h; arm64 also signal_arm64ec.c (FEX, large), signal_arm64.c, unwind.h | both |
| wow64.dll | syscall.c, virtual.c, process.c | aarch64 |
| wineboot.exe | wineboot.c (TSC/XState) | both |
| explorer.exe | desktop.c | both |
| winebrowser.exe | main.c (sends URLs to Android) | both |
| advapi32.dll | advapi.c (GetUserName) | both |
| midimap.dll | midi port patch | both |
| libarm64ecfex, xtajit64 | FEX, not Wine | aarch64 |

No difference found (safe to overlay with stock + our patches): kernelbase, kernel32, user32, gdi32, msvcrt, ucrtbase, msvcp*,
winex11.drv, winepulse.drv, mmdevapi, dsound, quartz, mfplat, winegstreamer.dll, ddraw, d3d*, winmm and all other i386 modules.
**advapi32 caveat:** it is not in our MODULES; if someone adds it, port the GameNative GetUserName patch too.

Side finding: the runtime's DLLs have no translated resources (no Japanese strings; built without po support), so MessageBox
buttons and common dialogs are English even with ja_JP. Our CI-built DLLs have the same gap. [tested, string search]

## How the rebuilt library is switched on
`WinePatchOverlay` takes `assets/wine_unix/<runtime>/` only for a launch with `VN_UNIX_LIBS=1` in the container or shortcut
environment, and only if the installed file (or its backup) has the SHA-256 in `manifest.json`. Without the variable the
original comes back from `.vn_originals`. `build-apk.yml` builds it (`continue-on-error`, so an APK is never lost; the step
has not run on GitHub yet). Kotlin/Java not compiled here; only `javac` symbol check of `WinePatchOverlay`.

## Owner should check on the phone
- Experimental: add `VN_UNIX_LIBS=1` to a game with an MP4 opening; `[patches]` shows one more file; movie and sound still
  play, sound no longer early. Remove the variable to go back.
- A 32-bit game still starts; a big one that crashed with out-of-memory now survives (patch 2). Old games that crash only now:
  set `WINE_LARGE_ADDRESS_AWARE=0`.

## Left
- Ask GameNative for (or find) the 11.9 source; with it ntdll.so/wineserver/win32u/winex11 become buildable (mouse offset,
  GetGlyphOutline size).
- qemu load test recipe (for any unix library): Android 11 arm64 emulator image -> `super` partition at 3 MiB is the system
  ext4; linker64 and libc are in `com.android.runtime.apex`; `qemu-aarch64-static -L root`, LD_LIBRARY_PATH = ImageFS
  usr/lib + a stub libGL.so.1; a two-function fake ntdll.so (`repro/wg-unix-fake-ntdll.c`).
