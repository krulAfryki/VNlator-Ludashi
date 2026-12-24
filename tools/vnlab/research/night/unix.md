# Agent `unix`: can we rebuild Wine's unix side? (WIP)

## Short state
- Runtime source identified (partly): Wine 11.9 + GameNative's Android patches + an esync port; NDK r27d, API 28, bylaws llvm-mingw,
  Termux libraries. The exact 11.9 tree is **not public** (GameNative/wine only has 11.3, proton-wine only Proton). [source]
- Build attempt: in progress (below).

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
