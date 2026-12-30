# VNnlator: agent handoff

Read this first (compatibility work: start with `HANDOFF_COMPAT.md`). It is the shared memory for any agent working on this repo.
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
- **Builds:** Wine patches, VNprobe and WoWBox64 have their own workflows (`wine-patches.yml`, `vnprobe.yml`, `wowbox64.yml`): a push to
  `ccr-abf9c2bb-2ys1tw` that touches their sources builds **and publishes** them to release `vn-patches-latest`; the phone takes them with
  Settings → "Update Wine patches, WoWBox64 & VN Probe". **So a Wine or WoWBox64 fix needs no app build**; `[skip ci]` would stop it from being
  published. Only that branch publishes (until 2026-12-29 the old `claude/…` branch did, and nothing reached the phone for nine days): change the
  branch name in the three files when work moves. App: `build-apk.yml`, started by hand for a branch (debug APK `VNnlator-debug-<run>`, X++ host
  tests, unit tests), only for app changes; it bundles the published builds when they come from the same sources, else builds them itself.
  `build.yml` is upstream's release workflow (needs upstream signing secrets): ignore it.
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
| Wine source patches | `wine-patches/<dll>/*.patch`, `.github/scripts/build-wine-patches.sh` (names ending in `.exe` in `MODULES` are Wine programs) | CI clones `wine-11.9` upstream, applies patches, builds i386 PE DLLs (`MODULES=(...)`), stages them in `assets/wine_patches/wine-11.9-arm64ec/lib/wine/i386-windows/`. |
| Patch overlay | `core/WinePatchOverlay.java`, called in `XServerDisplayActivity` after `setWinePath` | Copies staged DLLs over the installed runtime, then applies hash-guarded byte patches from `assets/wine_binary_patches/<runtime>.json` (for NDK-built unix `.so` files CI can't rebuild). Runs once per patch-set hash (marker `.vn_patches` in the runtime dir). |
| VN debug toggle | `core/VnMediaDebug.java`, Settings → Logs | One switch: WINEDEBUG media channels (quartz, strmbase, wmvcore, mf*, dmo, loaddll, …) + bounded `GST_DEBUG`, and enables log capture. dsound/mmdevapi/seh deliberately excluded (log spam made games stutter). |
| Native X server fixes | `app/src/main/cpp/ludashix11` (`NativeScreen::ReadPresentedPixels`, `AliasPresented`, `IsWindowTransparent`) | Window reads return presented frames; whole-frame copies from hidden windows become GPU alias layers; opacity-0 windows not composited. Host-testable: `cmake -S app/src/main/cpp/ludashix11 -B build && cmake --build build`, then `python3 tests/<test>.py build/ludashix11_host`. |
| Performance log | `core/VnPerfLog.java`, Settings → Logs, `NativeX11View.getCopyMetrics/takeDiagnostics`, `base/diagnostics.cpp` capture | Every 3 s writes `[vnperf]` lines to the game log: CPU per process and top threads (from `/proc` of our own processes, % of one core), CPU clocks, X server window-copy counters (GPU alias vs CPU copy/s, materialize, GetImage) and the X server's `X11Metrics` lines. No Wine/GStreamer tracing, so numbers match a normal run. Logs `config:` (Box64 preset, emulator, dxwrapper, driver) at start. |
| Log capture cost | `contentdialog/DebugDialog.java`, `ProcessHelper` | Log lines batched (one UI update and one file flush per 150 ms, not per line); guest output no longer echoed to logcat. |
| VNprobe (compat test app) | `tools/vnprobe/` (C++, mingw i686), `core/VnProbeInstaller.java` | Windows exe + generated test clips (ffmpeg in CI) testing the API paths VNs use: DirectShow decode + playback through every renderer (default, VR, VMR7, ASF reader, VMR9 windowed, VMR9 renderless incl. mixing/texture surfaces like krmovie, EVR), Media Foundation (source reader, session+EVR, MFPlay), WMP control, MCI, VfW/AVIFile, ACM, waveOut/DirectSound/XAudio2/DirectMusic/MIDI, D3D8/9/9Ex/11, DirectDraw, OpenGL, GDI/layered windows, fonts (JP faces, metrics, GetGlyphOutline), dialog units, locale/Shift-JIS/files/registry/address space/DLLs, display mode changes. Each test runs in its own thread with a timeout (HANG/CRASH reported). Bundled in the APK (`assets/vnprobe`, gitignored, CI-built), copied to `C:\vnprobe` per container with a "VN Probe" shortcut; log is `D:\vnprobe-log.txt` (Android Download). Artifact `vnprobe-<run>`. Every clip has a #C83C28 box in the centre: tests check decoded/presented colour (`judgeColor`). Run subsets: `vnprobe.exe ds.play mf.` Also built x86_64 (`vnprobe64.exe`, shortcut "VN Probe 64", log `D:\vnprobe64-log.txt`); `timing.*` group measures Sleep/timers/waitable timers/vblank/GL swap interval/D3D9/DXGI present pacing. |
| Patch/probe updates without reinstall | `core/VnUpdates.java`, `core/VnWowBox64.java`, Settings → "Update Wine patches & VN Probe", `.github/scripts/package-vn-patches.sh` | CI publishes `vn-patches.zip` + `vn-patches-manifest.json` (run, commit, SHA-256 of zip and every file) to the rolling public release `vn-patches-latest` (only from the stable branch; `parts` = commit of each part). WoWBox64 0.4.5-vn comes as two files of its own (`wowbox64-vn.tzst`, `wowbox64-vn-manifest.json`, `.github/scripts/wowbox64-vn.sh`), because apps up to build 124 refuse a zip with unknown folders; `VnWowBox64` picks the newer of the download and the APK's. The button downloads them (github.com only, on tap), verifies all hashes, stores them in `files/vn_updates`. `VnUpdates.source()` returns the newer of that and the APK's bundled set (assets carry the same manifest); `WinePatchOverlay` and `VnProbeInstaller` read from it. The overlay keeps originals in `<runtime>/.vn_originals` and restores a DLL that a later set no longer patches. |
| Missing runtime detection | `core/MissingRuntime.kt`, `XServerDisplayActivity.showMissingRuntime`, `VnMediaDebug.wineDebug` | `WINEDEBUG` keeps `err+module` (default `-all,err+module`); a always-on ProcessHelper callback matches `import_dll Library X (which is needed by …) not found` for redistributables Wine lacks (mfc140u/msvcp140… → `vcredist2022_dll`, MFC 2005-2010/2013 → the full installers, mfc42/mfc40, msvbvm60 → `vbrun6`, OpenAL32 → `oalinst_dll`, PhysXLoader → `physx`, xlive → `XLiveRedist`) and since 2026-12-18 only *reports*: an info dialog names the missing component and points to shortcut settings → Advanced → **Missing components** (`MissingComponentsCard` in `WindowsComponents.kt`, shown only when something is pending). `MissingRuntime.record/pending` keep what games asked for per container (prefs `missing_components`); DLLs no catalog package holds (mfc110, mfc70/71, atl120/140, msvbvm50/60) are named as not installable, "Run program" is suggested and `RuntimeInstallers` names the matching installer in the game folder; side-by-side programs report the same `import_dll` line (lab). `ComponentCatalog.withFixes` gives `mfc42` the ANSI DLL from the `vcredist6` archive. The catalog's `vcredist2012` is really the 2010 installer. LoadLibrary failures at run time stay visible in debug logs only. The card's Install button confirms, then `installAfterExit` waits for the session lease and wineserver, installs the catalog component (`OfflineComponentInstaller`), records it like Win Components and clears the pending entry. |
| VN defaults (alpha) | `Container.DEFAULT_EMULATOR` (`Box64` = WoWBox64 for 32-bit code), `DefaultVersion.WOWBOX64` (0.4.4, `assets/wowbox64/wowbox64-0.4.4.tzst` from StevenMXZ/Winlator-Contents), `Box64Preset.PERFORMANCE_TSO`, `Container.getFallbackCPUList` | New containers: WoWBox64 0.4.4, Box64 preset **Performance (TSO)** (Performance flags + `DYNAREC_STRONGMEM=1`, sent to WoWBox64 >= 0.4.5 only, when `MemoryOrder` finds it cheap; since 2026-12-25 `X87DOUBLE=1` in both Performance presets, and the values really reach WoWBox64, see Patched WoWBox64), CPU affinity: every core except the slowest cluster (by `cpuinfo_max_freq`; was `0,1` = little cores until 2026-12-14, migrated once: containers without `cpuDefaultsV2`, superseded by the next rule), **container affinity is the default for all its shortcuts**: a shortcut uses its own `cpuList` only with extra `cpuOwn=1` (`Container.hasOwnCpuList`, shortcut editor toggle "Own CPU affinity"); older editors saved `cpuList` on every change, so a `cpuList` without `cpuOwn` is ignored; a shortcut following the container gets both container lists (64-bit and 32-bit), perf log `config: cpus=`. Graphics driver version **System** (no longer Turnip when supported; editor/onboarding/shortcut defaults). FEX preset default unchanged (Intermediate). |
| Slim APK | `.github/scripts/slim-runtime-assets.sh`, `.github/scripts/pe-compare.py`, `app/build.gradle` (`.slim` marker) | CI repacks the bundled Wine 11.9 (239 → ~83 MB: PE DLLs had full DWARF; `llvm-strip --strip-all`, every DLL verified identical in loaded sections/headers; `*.a` dropped; unix `.so` untouched) and the ImageFS (193 → ~96 MB: ELF `--strip-debug`, no docs/man/locale/headers/encoder CLIs). Steam/GOG/itch integrations removed entirely (Kotlin packages, Rust Steam client, `assets/ludashisteam`, Goldberg install, store UI, their tests and Java deps zxing/jsoup/bouncycastle/conscrypt/openjsse/junixsocket/timber). `proton-9.0-x86_64_container_pattern.tzst` removed (falls back to the runtime's prefixPack). ELF strip keeps any file whose program headers change and `elf-align-check.py` fails the build on misaligned LOAD segments (see key finding *build 41 containers did not boot*). CI publishes `apk-build-status.txt` (APK step result, size breakdown, compiler errors) to the `vn-patches-latest` release. |
| Fit game window (X++) | `NativeScreen::PostInvalidate` (`fitCandidate`, `DetectWindowFrame`), `NativeRenderer::Crop`, `NativeBackendGeometry::Update` crop args, `native_renderer.cpp` `UpdateTransform`, JNI `nativeFitWindow`/`nativeFitRect`, `TouchpadView.syncFitRect`, sidebar chip (`setSidebarFitWindow`, pref `fit_game_window`) | Optional: output shows only the topmost layer covering >= 1/4 of the screen, clipped to the screen, scaled with the current display mode (fit/stretch/integer); the rest is scissored out. Touch mapping reads the same crop. No crop when that layer covers the whole screen. A CPU-drawn layer with a Wine-drawn frame (virtual desktop: caption and border are inside the X window) is cropped to its client area: one-colour border rings of width b, a non-uniform caption band, and a client of a standard game resolution (`W-2b` x `H-top-b`, caption 12-48 px). For games whose window is a few pixels off the screen size (Ever17 806x632 on 800x600) or offset. |
| Virtual CD drives | `core/IsoImage.kt`, `core/VirtualDiscs.kt`, `ui/DiscPanel.kt` (sidebar rail "Disc drive", `DISC_PANEL`), `VirtualDiscs.prepare` after `createDosdevicesSymlinks`, `tools/vnprobe/vndisc/vndisc.c` | For disc-based installers/games. Android cannot loop-mount, so an image (.iso 2048-byte sectors, raw 2352 .bin/.img/.mdf Mode 1/Mode 2 Form 1; ISO 9660 + Joliet, no UDF-only DVDs) is unpacked once to `files/discs/<id>/disc` with `.windows-label`/`.windows-serial` (computed like mountmgr: best descriptor, byte-sum serial). Each mounted disc gets its own drive (free letters from E:, extra `vnDiscs` = `e:<id>,f:<id>`) as `cdrom` in `HKLM\Software\Wine\Drives` + dosdevices link; stale `cdrom` values of our letters are removed at start. **A defined drive is never changed while Wine runs**: redefining a letter makes mountmgr `delete_dos_device` → `IoDeleteDevice` of the old CD device, which crashed the container mid-install (School Days, owner 2026-12-13, disc swap). Disc swap ("Put in E:", `VirtualDiscs.swap`) only repoints the dosdevices link (Wine resolves it on every open; mountmgr label/serial stay the old disc's until restart): School Days HQ's installer only offers "Please insert Disk 2" + OK and looks for the next file (`Packs\Movie03.GPK`) in the same drive, so separate drives did not work. Mount while running only defines a new letter (`C:\vnprobe\vndisc.exe <letter> <path>` via WinHandler exec, `IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE`); unmount applies at the next start. Letters defined in the session stay reserved (`sessionLetters`). `IsoImage` host-tested with pycdlib images (plain + raw 2352). |
| Font install (zip) | `WineFontManager.importFonts`, Settings → Fonts "Install fonts / .zip…" | Picks .ttf/.otf/.ttc files or a .zip (every entry incl. subfolders, `__MACOSX/` skipped; non-ASCII names get a hash suffix), copies them into every container's Fonts. Owner's Windows JP font pack (~300 MB) is installed this way, not bundled; real fonts win over the bundled substitutes. |
| Night of 2026-12-24 (Windows vs Wine) | `wine-patches/README.md` (one row per patch), `tools/vnlab/research/night/*.md` (reports), `project-management/NIGHT_2026-12-24.md` | **32-bit games get 4 GB address space** (byte patch on `aarch64-unix/ntdll.so`; env `WINE_LARGE_ADDRESS_AWARE=0` in the shortcut turns it off). DirectShow movies start 2-3x faster (`quartz/0028`), captures of movie frames and VMR7 windowless work (`0025-0027`), WMP control pauses/loops/replays (`wmp/0002`), upstream sound rework (dsound, FAudio 26.10, SSE builds of all audio DLLs), dinput input thread, Japanese line wrapping and byte limits in standard controls (`user32/0003-0005`), DirectDraw colour keys and `WaitForVerticalBlank`, cmd/powershell/wshom fixes for patch installers. App: `GuestFileViewer` (a readme, picture or web page a game opens is shown by Android; `vnopen.exe`), `OtherProgram` ("Run program": a patch or tool with the game's settings), renaming a game keeps its data, play time counts correctly in picture-in-picture. **Never replace** the runtime's wow64, wineboot, explorer, winebrowser, advapi32, midimap, ntdll.dll with stock builds: they have own changes (`research/night/unix.md`). Left out on purpose: gdiplus upstream backport (1.4-5.5x slower drawing), winmm joystick rewrite. |
| Compatibility test mode | app side: `suite/` (contract `SuiteApi.kt`, same file in the suite repo; `SuiteInstall` download/verify, `SuiteLoader` DexClassLoader, `SuiteHostImpl`/`HostGameImpl`/`RunningGameImpl`/`GameSession`, `SuiteActivity`, `SuiteWatchService`), `core/PictureMapping.kt`; `testlab/` keeps only reports, upload, library badges and `MovieScan`. Suite: `krulAfryki/VNlator-Test-Suite`, release `suite-latest` (`vn-test-suite.zip` + `vn-test-suite-manifest.json`) | Settings → "Compatibility test mode" (off by default) → "Download test suite"; the APK holds no player, OCR models or ONNX Runtime. Code is verified by SHA-256 before every load, only github.com on a tap, anything the suite throws ends in a message. A run is restarted after every game by the app (`SuiteActivity`), the watchdog asks the suite (`watch()`). The library shows "Works/Broken/Not tested" from the list repository. **Badges show only the public list, never this phone's own results** (owner, 2026-12-25); those are kept in `results.json` and shown next to it (`CompatDb.phoneResult`, `differences`), on the game page, in Settings → "Compare with the list" and per game at the end of a run. Only "Update the list" (one game, asked first, owner's key) writes the list; "Mark as tested" and a finished run do not. **PixelCopy source rectangles are in surface buffer pixels**, which X++ makes smaller than the view (1600x720 on 2400x1080): the old suite's clicks were shifted to the left because of it; use `PictureMapping`. Not yet run on a phone. VNDB entries (search, my list, link dialogs) show the public list's badge when listed, the detail sheet also "Not tested" (`VndbCompatChips`, `CompatDb.listed`: id first, else title/original title); shown with test mode off too, and opening the VNDB tab refreshes the list (hourly at most). |
| Bundled Japanese fonts | `.github/scripts/fetch-jp-fonts.sh`, `WineFontManager` | **Ume** Gothic / P Gothic / UI Gothic / Mincho / P Mincho (free licence) stand in for the MS fonts since 2026-12-22, instead of IPA: Latin and UI Gothic widths and dialog units match Windows (MS UI Gothic 9 pt: 100x100 DLU = 175x150). `\\` is drawn as yen like in the MS fonts, grey smoothing above 20 px. IPA names are replaced by Ume, so saved choices keep working. Meiryo/Yu and Chinese/Korean names stay on Noto CJK. Since 2026-12-24 a font that is missing or has no Japanese (Arial, HG…) but is asked for with the Shift-JIS character set becomes Ume P Gothic, or Ume Gothic for fixed pitch, as on Windows (replacements for Wine's fallback names `Liberation *`); before it was the round, taller 07YasashisaGothic of the container pattern. |
| Japanese locale auto | `core/JapaneseGame.kt`, `XServerDisplayActivity.setupXEnvironment`, `GameStatsLoader.resolveExeFile` | A shortcut without its own locale whose exe has mostly Japanese text resources (RT_MENU/DIALOG/STRING/VERSION language 0x11; English patches keep them) starts with `LC_ALL=ja_JP.UTF-8` (code page 932) and logs `[locale] Japanese program`. An exe without any language resource counts as Japanese when files next to it have kana names and there is no `steam_api` DLL. Wine takes system *and* user locale from `LC_ALL` (split impossible: Wine's own UI turns Japanese too). **Stock Wine ignored `LC_ALL` on Android**: bionic `setlocale()` always answers "C.UTF-8", so `unix_to_win_locale` never reached its `getenv("LC_ALL")` fallback and every container was en-US/ACP 1252 whatever locale was set; the byte patch on `ntdll.so` (`wine_binary_patches`, `cbnz` at 0x399d0 → `b`) makes it always use `LC_ALL` (empty → en-US). Since then the container/shortcut locale setting really applies. Override: set a locale in the shortcut. |
| VN lab (Linux) | `tools/vnlab/` (README), state in `/opt/vnlab` | WineHQ 11.9 wow64 + our `wine-patches/` overlaid, Xvfb + null PulseAudio per run, prefixes like `WineFontManager` (Ume/Noto CJK, JP replacements). `run.sh` runs a game with scripted input and screenshots, `screencheck.py` flags black/white/static frames, `vnprobe.sh`, `winetest.sh` (Wine conformance tests with our patches, `--vanilla` to compare). No GPU (llvmpipe), no X++/Box64: media and API behaviour only. `catalog.md` lists free/official-trial VNs per engine. |
| Guest scheduler (affinity) | `core/GuestScheduler.java`, `process_helper.c` (`nativeSetAllThreadsAffinity`) | **Affinity is enforced from Linux**: a `VnAffinity` thread scans `/proc` for guest `.exe` processes (not winhandler/services/explorer/…), applies `sched_setaffinity` to every thread every 0.5 s (first 20 s) then 1.5 s; 32-bit = `/proc/<pid>/maps` has `wow64`. Replaces reliance on winhandler `SetProcessAffinityMask` (that pid is the Unix pid on stock Wine). Task manager affinity dialogs map Windows name → Linux pid (`findPid`); `setManualAffinity` overrides the enforcer. Log lines `[vnsched]`. The experimental "Device simulation" (CPU quota, RAM ballast, profiles) was removed 2026-12-18 (owner: not needed). |
| VN full debug / probe shortcuts | `VnMediaDebug.FULL_PREF_KEY`/`FULL_CHANNELS`/`applyFull`, `core/VnDebugInfo.java`, `VnProbeInstaller.setShortcuts`, Settings → Logs | "VN full debug": media channels + err/warn/fixme all, +seh, module/loaddll/reg, ddraw, warn d3d/win/file/process, audio warnings, +timestamp,+pid; DXVK/VKD3D logs, FEX_OUTPUTLOG, BOX64_LOG/SHOWSEGV/SHOWBT; `[vndebug]` header (device, memory, APK/patch label, settings, simulation, exe PE machine/sections with UNUSUAL names = packer). VN Probe desktop shortcuts are no longer created by default (pref `vn_probe_shortcuts`, Logs toggle adds/removes them in all containers; existing ones are removed at next start). |
| DirectDraw failure help | `core/DDrawWatch.kt` (detection), `core/DDrawAdvisor.kt` (popup), `XServerDisplayActivity.startDDrawWatch` | Works with every log switched off. Every 3 s for the first 15 minutes: does a game process have `ddraw.dll` in `/proc/<pid>/maps`, is at least half of the picture one black or white rectangle (PixelCopy, 160x96), does the game use CPU. Reported: picture empty since the start (12 s idle, 24 s busy), later an empty picture plus a hang for 24 s, `err:ddraw` lines with an empty picture, a message box about DirectDraw (`trace+msgbox` is always on), no window after 45 s, exit within 20 s. The popup lets the user **pick** cnc-ddraw, dd7to9, d7vk or no wrapper; asked once per wrapper the game ran with (`ddrawAsked`). Never changes a wrapper silently. Log lines `[ddraw]`. Wrappers now also work with WineD3D as DX wrapper. |
| Launcher icon | `drawable/ic_launcher_vn{,_background,_mono}.xml`, `branding/vnlator-icon.svg` | "Dark glass" with VN in Rajdhani Bold (OFL), chosen by the owner 2026-12-23. The SVG, the vectors and the `mipmap-*/ic_launcher*.png` share one geometry. |
| Popups | `ui/ThemedAlertHost.kt` (views/Java, over a game), `ui/theme/ThemedAlertDialog.kt` (Compose) | **Never use Android's or Material's `AlertDialog`**: `confirm`, `info`, `pick` (radio list with descriptions), `cpuPicker` (cores as a row of square boxes, `ui/CpuBoxes.kt`, also in the editors), `choice`, `actions`, `multiChoice`, or `ThemedAlertDialog` with `DialogConfirmButton`/`DialogCancelButton`. Back closes the topmost popup (`dismissTop`). `ThemedAlertHostTest` renders popups to PNG with `VN_SHOTS=<dir>`. |
| .reg import | `core/RegFileImport.java` (no Android deps), `components/RegImport.kt` (`RegImportEntry`, Advanced tab of container and shortcut editors), `tests/test_reg_import.py` | "Import .reg file": merges a Windows .reg (REGEDIT4 or v5, UTF-16/UTF-8/Shift-JIS, hex types, `[-key]`, `"name"=-`) straight into the container's `system.reg`/`user.reg` (HKLM/HKCR → system.reg, HKCU/HKU\\S-1-5-21-0-0-0-1000 → user.reg, other hives skipped with a warning), only while no Wine session runs (`ContainerSessionGate.edit`), originals kept as `*.vnreg.bak`. Dialog: "32-bit game" maps `HKLM\SOFTWARE\X` to `Software\Wow6432Node\X` (what a 32-bit program reads; files that already name Wow6432Node or touch `Software\Classes` are left as they are), "64-bit game" writes as is. Verified with the lab Wine: `wine reg query /reg:32` reads every type back, `/reg:64` does not see the 32-bit keys. **Game folder paths** (`core/RegPathFix.java`, `tests/test_reg_path_fix.py`): paths of the PC the file came from are moved to the game's folder here (`C:\Muv-Luv\…` → `D:\VisualNovels\Muv-Luv\…`), only when paths below that folder name files that exist in the shortcut's game folder, or (no such file) its name equals the game folder's. Never: drive roots, Windows, Common Files, user documents/AppData, folders already valid in the container, ambiguous matches. The dialog lists old → new with a checkbox (on). From the container editor every shortcut of the container is tried. Not yet built in CI or run on a device (pushed with `[skip ci]`; Kotlin type-checked locally). |
| HUD | `widget/WinlatorHUD.java`, `widget/hud/*.kt`, `ui/HudOptions.kt`, `ludashix11/include/frame_meter.h` | FPS come from the times of real frames per window (X++ `FrameMeter`, JNI `nativeFrameSources`): GDI strips count as one picture, GPU copies count, hidden windows Wine copies from do not. Shows FPS per window with its interface (DDraw, D3D9, GDI…), frame time and graph, movie format (GStreamer/FFmpeg thread names), CPU usage from `/proc/<pid>/task` of our own processes (Android hides other apps; the load of a core is an estimate from the core a thread last ran on), busiest game thread, power, battery, play time. Presets Minimal/Reading/Normal/Diagnose, line or panel, lock; the HUD panel of the sidebar has the tabs General and Values (groups that fold). The classic HUD uses the same FPS; perf log line `frames:`. Rates checked with `tools/vnlab/hudrates.sh`; `HudTest` renders it to PNG with `VN_SHOTS=<dir>`. Not yet run on a phone. |
| Library batch | `core/{VnEngine,GameScanner,ShortcutCreator,GameArchiveImport}.kt`, `ui/filemanager/GameAdd*.kt` | File Manager: add every game of a folder at once, unpack .zip/.7z with Japanese names (cp932), adding the same exe twice keeps its settings. The game page names the engine with advice (`VnEngine`, file based); nothing is changed by itself. Since 2026-12-25 adding one game opens a VNDB search (`vndb/VndbAddGame.kt`): guesses from folders, exe name, version info and neighbour programs (`core/NameGuess.kt`, pure, `NameGuessTest`), next guess when nothing is found, pick = the game takes the title (`GameRename.rename`: settings, play time, saves, pictures move; a taken name gets "(2)") and cover; "Not now" keeps it. Several games: cleaned folder names, then one "Link to VNDB" list (ticked only for strong fits). "Look up new games" is now **on by default** (VNDB tab switch turns it off); offline: a notice, game added as before. Only the search text is sent. The silent `autoLink` is gone. Not yet run on a phone. |
| In-game tools | `core/TextInput.java`, `core/Screenshot.kt`, `core/GuestClipboard.java`, `core/ClipboardSync`, `tools/vnprobe/vnclip/` | **Type text into the game** (Input panel): each character is sent as an X keysym (X++ `nativeInput` kind 6 binds a spare keycode and sends MappingNotify; verified with Wine 11.9: kana/kanji arrive as WM_CHAR in Unicode windows and as Shift-JIS byte pairs in ANSI windows under the ja locale). **Take a screenshot** (Screen panel): Pictures/VNlator/<game>. **Game clipboard → Android** (off by default): `vnclip.exe` listens for clipboard changes and sends text over the loopback request handler; it marks itself a Wine system process, otherwise it would keep the session open after the game ends. |
| Session control | `XServerDisplayActivity`, `core/PanelRefresh.java` | Back opens the sidebar, exit asks first; the game is paused in the background (GuestScheduler too) unless picture-in-picture is on. While X++ runs without fit-window/zoom the panel is asked for 60 Hz and X++ composites at the game's size. The refresh rate slider (`ui/RefreshRate.kt`, sidebar → Screen and Settings; pref `panel_refresh_rate`, 0 = automatic, for all games) snaps to the rates the screen has at its resolution and wins over the automatic 60 Hz; it replaced "High refresh rate". |
| Data safety | `container/ContainerManager.java`, `container/Shortcut.java`, `core/FileUtils.java`, `core/GameSaveManager.java`, `contents/Downloader.java`, `core/TarCompressorUtils.java` (`confined`) | Settings files are replaced atomically; save backups rotate and include saves in the game folder; downloads check their length and drop partial files; packages the user installs cannot write outside their folder. |
| Share logs | `core/LogShare.kt`, `ui/LogShareUi.kt`, `ui/settings/ShareLogsRow.kt` | Settings → Logs: a picker of the games with logs (last session, number of sessions, size; shortcut name when one matches the folder), plus "VN Probe" and, with no game logs, "App crashes only". The library menu and game page have "Share logs" for a game that has logs. The zip (named after the game) holds its sessions of the 7 days up to its newest one (newest complete, older ones cut or left out past 64 MB, listed in `left-out.txt`), its own shortcut and container settings (e-mails and secrets removed) and app crashes of the last 3 days. Not yet run on a phone. |
| Session log | `core/VnLog{Session,Writer,Filter,Summary,Proc,Game,Media,Pe,Text}.kt`, `core/VnDebugInfo.java` | With a VN debug switch on: `[vn]`/`[vndebug]` header (build, patch set, device, exact guest environment, settings, exe facts, engine, DLLs of the game folder, movie codecs), `[vnwin]` windows and message box texts, `[vnproc]` process start/exit and thread states when no window appears, `[vnengine]` tail of the engine's own log, `[vnsummary]` at the end. Repeats are suppressed; first 10 MB plus a rolling tail are kept. A game waits while its output is read, so `VnLogFilter.drop` (ProcessHelper line gate, only while the filter runs) throws suppressed lines away before any log callback, with no regex or allocation: **a new log consumer must add what it reads to `VnLogFilter.needed`** (`VnLogGateTest`). Dropped lines are also not in the Winlator log's `[process]` copy. A session killed with the app leaves `<log>.summary.txt`. |
| Start help | `core/{ExeFile,StartHelp,ScreenAdvisor,PatchDlls,LastSession}.kt`, `XServerDisplayActivity.prepareGameFiles/checkGameWindow/suggestScreen` | Nothing changes without a tap. A game that closes within 20 s or shows no window for 45 s: the next emulator setting is offered (WoWBox64 0.4.5-vn → FEXCore → FEXCore Compatibility → Stability → WoWBox64 0.4.5-vn Stability, extra `startTried`; the first settings return when all failed). A window or full-screen mode larger than the screen (`vnscreen:` line of `user32/0001`, or QLIE): a larger screen for that game is offered once per size (`screenAsked`). `dinput*/xinput*` patch DLLs in the game folder get `n,b` for that launch (`[patchdll]`). 16-bit and DOS programs are named as such. |
| Hang in an open window | `core/SpinWatch.kt` | One thread uses at least 70% of a core and never gives up the CPU by itself (`voluntary_ctxt_switches` of `/proc/<pid>/task/<tid>/status`) while the picture stands still for 40 s: an endless loop (Bishoujo Mangekyou on WoWBox64 0.4.4). The next `StartHelp` step is offered once. Slow loading (Da Capo) makes the thread wait; a game polling for messages without a pause spends > 20 % of its time in the system (`tools/vnlab/repro/spin-peek.c`); neither is reported. A tap must have been ignored for 10 s; 150 s instead of 40 when `d3dcompiler` is loaded. Works with every log off; not in test runs (the suite has its own). Not yet run on a phone. |
| Crash message | `core/CrashWatch.kt`, `core/LastSession.kt` | Wine's line `wine: Unhandled … starting debugger...` is printed with every log off (checked in the lab). A crash in the last two minutes of a session is told once in the library, in plain words; `0xc0000417` under the Japanese locale offers the English locale for that game (IMHHW); from the second late crash of a game (extra `crashes`) the next `StartHelp` step is offered. Nothing changes without a tap. Not yet run on a phone. |
| Game's own message | `core/GameMessage.kt`, `core/LastSession.kt` | A game that shows a message box in its first three minutes and closes: when the text (English or Japanese) names a missing file, a missing installation/registry or the disc, the library quotes it and says what to do instead of offering another emulator setting (Kamidori's `SYS4INI.BIN`, Muv-Luv's registry). Since 2026-12-29 also an RPG Maker XP/VX/VX Ace game without its RTP ("RPGVXAce RTP is required…"). Messages about DirectX, DLLs, sound and fonts are left to the other helpers. Works with every log off (`trace+msgbox`). A Japanese message shown as Western characters (`ƒtƒ@ƒCƒ‹`, at any time of the session) is decoded back (`readable`) and the Japanese locale is offered for that game: for programs `JapaneseGame` does not recognise. Not yet run on a phone. |
| Small full-screen modes (X++) | `ludashix11/include/fit_window.h`, `NativeScreen::FitArea`, `fitWindowMode()` | While the user has not touched "Fit game window", a borderless window of a standard mode size at (0,0) that is smaller than the screen (a full-screen game in 800x600 on 1280x720) is enlarged to the whole output; touch follows. |
| Patched WoWBox64 | `wowbox64-patches/` (README there), `.github/scripts/build-wowbox64.sh`, `DefaultVersion.WOWBOX64_VN`, `box64/WowBox64Env.java` | CI builds box64 37a6acf7 (main, "0.4.5") + 36 patches as selectable version **0.4.5-vn** (default stays stock 0.4.4; saved "0.4.4-vn" moves to it). **WoWBox64 <= 0.4.4 did not terminate environment values**, so until 2026-12-25 most preset values never applied there (SAFEFLAGS/X87DOUBLE/AVX fell back to defaults in every preset, "Performance (TSO)" ran without TSO, CALLRET was off): the app now ends every `BOX64_` number with a dot, which all builds read correctly. Built-in presets keep CALLRET=0 and Unity detection on WoWBox64, as they ran before. With float x87 (`X87DOUBLE=0`) a timer loop never ends (the QLIE start hang), so Performance now uses 1. **Memory order**: STRONGMEM on 0.4.4 uses barriers (copy and unpack loops 2.4x slower, still 3,500 order violations on ARM hardware), patch 0006 does it with LDAPUR/STLUR and 0 violations: free on one ARM server CPU, up to 8x slower copy loops on a newer one. So the app times it on the phone (`box64/MemoryOrder.java`, log `x86 memory order:`) and "Performance (TSO)" sends STRONGMEM only to 0.4.5+ on phones where it is cheap (`WowBox64Env.preset`, table in the README), else patch 0007's `BOX64_DYNAREC_ORDER=1` (ordered loads only: copy speed unchanged, 68 % wrong order down to 9 % on the slow CPU, 28 % to 0.04 % on the other). **Delphi/Pascal** (0017-0020, from the owner's unconfirmed "EAccessViolation with TSO on 0.4.5-vn", which was not reproduced): `REP CMPS`/`SCAS` with ECX=0 broke flags with SAFEFLAGS=1 (stock too), misaligned `LOCK` raised 0x80000002, `ReadFile` into a code page failed, `pop [reg+big]` wrote elsewhere. qemu and lab only; `ONLY=tso arm-run.sh`. **x87 after a fault** (0016): a fault right after a popping instruction restored the x87 stack one register off (`seh.guard_in_loop`). `cpu.cvt`, `x87_tbyte`, `x87_round_arith` fail only with `FASTROUND=1` and `x87_float24` in every preset: left so on purpose (README). Real ARM measurements: workflow "ARM lab" on `experimental`, `tools/vnlab/wowbox64/arm-run.sh`. **Threads** (0008/0009): a program can stop its own threads (Mono's garbage collector) without a deadlock, GetThreadContext gives the real registers, wake-ups for the program are not lost (`suspend.c`; stock 0.4.4 fails every run). **Self-modifying code** (0010-0015): a new block is checked again when its page was unprotected while it was built (0014, an old Box64 bug: old code ran about once in 2,000-160,000 rewrites on real ARM; 3.1 million rewrites without an error now), no false access violation when threads write beside running code, right EFLAGS and registers in exceptions, pages the program made read-only stay so (`smcthreads.c`, `faultregs.c`); open: a system call that writes into a page with translated code fails. Test evidence: VNprobe `seh.*`/`cpu.*` under qemu + ARM64 Wine 11.9 (qemu gives no write flag for faults: the lab ntdll has to decode it); speed loops `tools/vnlab/wowbox64/bench.c` (ratios only). Not yet run on a phone. **Differential test** (`tools/vnlab/wowbox64/fuzz.c`/`fuzz.py`, `ONLY=fuzz arm-run.sh`): random x86 code against the PC found 0021 (flags of an old CMP came back after a division or a jump over FSIN/POPF; partly our 0002) and 0022; open: misaligned 16-bit LOCK still raises 0x80000002, x87/SSE float differences not sorted out (lab README). |
| CD music | `core/CdTracks.kt`, `VirtualDiscs.import`, `wine-patches/mcicda/0001` | Picking a disc image also reads the .cue/.ccd/.mds next to it (or pick that file itself: several .bin/.wav files, 2448-byte .mdf sectors) and stores its audio tracks as `<disc>/.vncdda/toc.txt` + raw `trackNN.bin`; our `mcicda.dll` answers the CD ioctls of such a drive from them and plays the tracks through DirectSound. Discs added before 2026-12-22 must be deleted and added again. Host tests `CdTracksTest`; lab test `tools/vnlab/repro/cdda-*`. |
| MIDI | `midi/MidiHandler.java`, `midi/MidiManager.java` | On by default (small bundled SoundFont; old containers switched once, `midiDefaultsV2`); a shortcut can override it, "Disabled" is stored as `none`. Notes stop on reset, all-notes-off, pause and after 15 s without any event. The SoundFont is also copied to `drivers\gm.dls` for DirectMusic. |
| Updater | `core/ActionsUpdates.kt` | Looks at "Build debug APK" runs on every work branch (`claude/…`, `ccr-…`) and compares run numbers. Until run 76 it only saw one fixed branch and always said "up to date": builds 73/76 need one manual install. |
| Last start (game page) | `core/{LastStart,StartFiles}.kt`, `ui/library/LastStartCard.kt`, `XServerDisplayActivity.endLastStart` | After a failed start only (crash, game's own error message, closed by itself within 20 s, no window, closed by the player within 3 min of a `SpinWatch`/DDraw hang or empty picture) the game page shows how it ended, after how long, the three strongest reasons (order of `LastStart.Why`) and tap actions (next emulator setting, install component, DirectDraw wrapper, locale, share logs or turn on debug log, Hide). Works with every log off: Wine's `import_dll` lines for the game's own DLLs, `unimplemented function`, `failed to create main module`; file facts read when the page opens (exe gone/damaged/cut off/16-bit, installer or patch folder started, mostly still packed, unfinished or empty files, mojibake names, paths >= 260, < 300 MB free, unreadable folder, `Protection` named only). Debug switches add `VnLogSummary.findings`. Kept as shortcut extra `lastStart`, cleared at each start; hang and no-window are written at once. No new popup. Not run on a phone. |
| Start tweaks per engine | `XServerDisplayActivity.prepareGameFiles`, `core/{VnEngine,Direct3D12,JapaneseGame,N2System}.kt` | Unity: DXVK reports an AMD GPU (`dxgi.customVendorId`), so its video player decodes in software instead of showing black (shortcut extra `unityVideoFix=0` turns it off). Unity 5.2 and older (`Detection.old`, no `UnityPlayer.dll`) get no fix. MAGES.: 60 fps limit. FVP and CMVS: Japanese locale. N2System (`nss.npa` or exe InternalName "Nitroplus system…"): `WINEESYNC=0`, replacing the 1 the container default or the editor wrote (buttons reacted late; extra `n2EsyncFix=0` keeps the user's value). RE Engine games: Direct3D 12 on; other games that ship `D3D12Core.dll` get it as a start help step. All logged as `[start]`. |
| Copy protection notes | `core/Protection.kt` | Says why a copy probably does not start (Steam DRM, Soft-Denchi, SafeDisc, StarForce, SecuROM, ProtectDISC, Alpha-ROM, Ring; PlayDRM may work). Log line `[protect]`. It informs only; **nothing here analyses, fakes or removes a protection**, keep it that way. |
| Patch DLLs next to the game | `core/PatchDlls.kt` | Proxy DLLs of translation patches (dinput8, xinput, version, winmm, d3d9…) load even when they carry Microsoft's version info, which makes Wine prefer its own. Real Microsoft DLLs are recognised by their debug file name and left to Wine. |
| Framed windows | `wine-patches/user32/0002`, `ScreenAdvisor` | A windowed 1280x720 game on the 1280x720 screen loses its bottom line under the caption: once per game the user picks "Fit game window" (at once, extra `fitGameWindow`) or a 1600x900 screen (restart). The same choice appears for windows and modes larger than the screen, there with the larger screen first (`ScreenAdvisor.Kind`). |
| Fonts for DirectWrite | `core/FontRegistry.kt` | Wine's GDI reads `windows/Fonts`, DirectWrite only the registry list. Every font in the folder is added to `system.reg` before the start. Without it NW.js/Electron games and Direct2D engines do not see our Japanese fonts, and Chromium 86 ends at the first character without a font (lab). |
| Movies on DXVK | `wine-patches/evr/0003-0005`, `quartz/0022-0023`, `mfplat/0002`, `winegstreamer/0016-0018` | EVR and VMR9 take RGB32 (NV12 only above 576 lines) instead of YUY2 (DXVK before 3.2 draws YUY2 with wrong colours and converts all planar YUV with the HD matrix) and every frame is uploaded once instead of about four times. |
| ALSA plugin patch | `ALSAComponent.patchPlugin` | 16-byte, hash-guarded fix of `libasound_module_pcm_android_alsa.so`: a failed re-open (app switch, headphones) left a null stream and the next prepare crashed the game. |
| Save folders | `core/GameSaveManager.java` | Folders a game wrote to during a session are remembered for the save backup; NScripter's read-text files count as saves. Not covered: saves in the registry. |
| Lab with the phone's DXVK | `tools/vnlab/dxvk.sh`, `tools/vnlab/xpp.sh` | Runs a lab game on our DXVK 2.3.1 over software Vulkan, or on the app's own X server (X++). Pictures and errors can be judged, speed cannot. |
| Translations | `res/values` (English), `res/values-en` (same text, needed when Portuguese is a secondary locale), `res/values-pt-rBR`; `app/src/test/scripts/test_locales.py` | A new translatable string must be added to all three, with the same placeholders; the `unit-tests` CI job checks it. |
| Per-game logs | `widget/LogView.java` (`setGameName`, `folderName`) | Game and Winlator logs go to `<winlator path>/logs/<Shortcut_Name>/<exe>_<time>.txt` (spaces → `_`, illegal chars removed, 80 chars max; no shortcut name → exe name, else `Other`). |
| Device test | `.github/workflows/device-test.yml` (runs on `experimental`), `tools/devicetest/` | Installs the newest debug APK in an Android emulator and goes through onboarding, library, file manager, editors, settings, rotation, process death. Wine cannot run there (the image's ARM translator refuses the guest's libraries): it says nothing about games. |
| CI | `.github/workflows/{build-apk,wine-patches,vnprobe,wowbox64}.yml`, `.github/scripts/{fetch,publish,package,bundle}-vn-patches.sh`, `wowbox64-vn.sh` | See *Builds* above. No secrets, `contents: write` (release). `publish-vn-patches.sh <part>` takes the other part from the published set and repackages with manifest `run` = previous + 1 (the app compares commit time, then `run`); zip first, then manifest. The APK job rebuilds a part only when its sources differ from the commit it was published from. VNprobe clips cached; ffmpeg only installed on a cache miss. |

Adding a Wine fix: write the patch against `wine-11.9`, put it in
`wine-patches/<dll>/`, add the DLL to `MODULES` in the build script, add a row to
`wine-patches/README.md`. Test the build locally if possible:
`apt-get install gcc-mingw-w64-i686 flex bison` then run the script with `RUNNER_TEMP` set.
VNs are almost all 32-bit; since 2026-12-23 the same patches are also built as 64-bit ARM64X DLLs (`build-wine-patches-arm64ec.sh`, ~5-8 min in CI, not yet run
on a phone). After adding a DLL to `MODULES` run that script once with `--update-reference` and commit `wine-arm64ec-reference.json`, or CI fails. `.exe` modules are built too since 2026-12-24 (`cmd.exe` is ARM64X in the runtime, `powershell.exe` plain ARM64).

## Key findings (evidence from logs)

- **X++ dropped or misdrew core X requests (2026-12 sweep, host tests).** GC clip rectangles were ignored by PutImage, raster functions other than
  copy were drawn as copies, FillPoly/arcs/points/CopyPlane were missing, depth-1 images had the wrong layout, and `CopyArea` with a source
  partly outside failed. Each has a test in `ludashix11/tests`. Clip and raster functions of lines, PutImage and CopyArea followed
  on 2026-12-24; a comparison of GDI drawing with Xvfb found no difference (`research/s30/xpp2.md`). Left: core text requests are ignored (no core fonts; Wine sends none).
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

## Status (update me)

| Game | Engine / movie path | State |
|---|---|---|
| Narcissu 2 | n/a | Works perfectly |
| Hoshi Ori Yume Mirai | SiglusEngine (own movie path) | Works; log clean |
| Sabbat of the Witch | KiriKiri, krmovie → VMR9 renderless (own D3D9 device on a child window); feathers overlay via buffer renderer | Works; movies smoother at ~1.5 W (owner, build 14) |
| White Album 2 | DirectShow `RenderFile`, WM ASF Reader → VMR7 → DirectDraw/wined3d GL (child video window) | Smooth on every display server incl. X++, ~1.4 W during movies (owner, build 21) |
| Senren＊Banka | KiriKiri Z (Yuzusoft), krmovie → Media Foundation (MP4) → EVR | Works incl. opening movie (owner, build 16, evr patch) |
| Grisaia no Kajitsu | CatSystem2 (D3D9 + GDI on one window) | Works perfectly incl. 1080p static CGs and movies with DXVK 2.7.1 (owner, build 26: copy-on-write fixes). Still works with the sweep build (owner, 2026-12-23). Java X server: GDI frames still hidden. Settings property sheet page overflows (font metrics suspected, needs a `+font,+dialog` log) |
| Cyanotype Daydream | CatSystem2 (`cs2.exe`) | Works (owner, build 17) |
| Making Lovers | (smee) | Works out of the box incl. movies (owner, 2026-12-02) |
| Majikoi | DirectShow `RenderFile` MPEG-1 → VMR7, window resized after Run | Works incl. opening movie (owner, build 29: `quartz/0002` + X++ alias fix) |
| Rance 7 | AliceSoft | Works (owner) |
| School Days HQ | (Overflow), 2-disc installer | Installed from ISOs with the virtual CD drive + disc swap; works perfectly (owner, 2026-12-13) |
| Kanon (RealLive, HD/English) | RealLive | Plays perfectly; Font setup box/`????` dialogs = ACP 1252, auto Japanese locale added (APK ≥ 60) |
| Saya no Uta, ATRI, Fureraba, Summer Pockets (Siglus, Steam), 5-toubun (Steam), Kara no Shoujo, Futamata, Find Love or Die Trying, If My Heart Had Wings (AdvHD) | various | Work on the 8 Gen 2 phone (owner, 2026-12-03 logs). X++ threads ≤14%, draw max ~10 ms (Fureraba 33 ms) |
| If My Heart Had Wings (Steam English, AdvHD) | AdvHD; MPEG-1 `.DAT` movies via DirectShow → game renderer (RGB24) | Runs reliably on **FEXCore** (hangs at start on WoWBox64); crashes with the Japanese locale (keep default). Looping movies: 0.4 s freeze per loop fixed by `winegstreamer/0003` (confirmed active); no longer stop (`winegstreamer/0003-0005`, owner, patch set 58); small hitch per loop remains. 3D scene was CPU-bound on the little cores (default affinity 0,1): 25-39 fps on cores 3-7, default changed (APK ≥ 65) |
| Fate/hollow ataraxia (Steam, 64-bit) | OpenGL, fuzz smash::fw engine (`fz*` threads) | Runs; ~20 fps in gameplay on every GL driver, not CPU-bound (see key finding): needs GPU line + limiter 0 + `vnprobe64 timing.` log |
| Muv-Luv (`muvluv16.exe`, Steam copy + SmartSteamEmu) | Age engine (AGES3 / rUGP, `Ages3ResT.dll`, `muvluv16.rio` data archive), own movie path | **Works perfectly incl. movies (owner, 2026-12-20).** Needed: `vcredist2022_dll` (mfc140u), then its registry: `ages.reg` from the game folder imported with **.reg import** ("32-bit game"). Without it AGES5 showed `RuntimeError(1006)` (install incomplete); with the file as shipped its install paths said `C:\Muv-Luv`, giving `RuntimeError(406)` (data not found), so every path in the .reg must be rewritten to the real Wine path (`D:\VisualNovels\Muv-Luv`) (the .reg import offers this itself since 2026-12-22). The emulator was not the problem (no Goldberg re-patch needed). |
| Ever17 (2002 PC + English patch) | KID engine, DirectDraw; MPEG-1 movies via `RenderFile` → VMR7 (owned child video window) | Works perfectly with builtin quartz incl. movies (owner, patch set 50: quartz/0003-0005, winegstreamer/0002, gdi32/0002). Use a container screen larger than 800x600 plus X++ Fit game window for borderless fullscreen |
| Tsukihime (ONScripter build) | ONScripter | Plays correctly; the apparent freeze was ONScripter screen scaling (owner, 2026-12-07) |
| Hoshizora no Memoria (FVP), Nekopara (KiriKiri Z + E-mote), ReLord 1-3, Amizone Revenger, Baldr Sky (NeXAS), Dies irae (malie) | various | Work incl. movies (owner, 2026-12-15, patch set from ff1c0b4) |
| Akatsuki no Goei Trinity CE | KiriKiri 2 (DirectDraw drawer) | Works perfectly incl. movies with DirectDraw wrapper cnc-ddraw or dd7to9; builtin ddraw hangs at the full-screen switch (see Open work) |
| Subahibi FVHD (BGI engine, legit copy) | BGI | Works incl. movies (owner, 2026-12-16); still works with the sweep build (owner, 2026-12-23). BGI itself is fine; only the cracked Daitoshokan copy fails |
| Ever17 | KID, DirectDraw | Also works without a DirectDraw wrapper now (owner, 2026-12-15: `ddraw/0001`); still works with the sweep build (owner, 2026-12-23) |
| Full Metal Daemon Muramasa | N2System (Nitro+), DirectDraw + D3D9 | Worked a few builds before the sweep (reported by the owner 2026-12-23, build not known); not re-checked since |
| Kara no Shoujo | (Innocent Grey) | Works out of the box with the sweep build (owner, 2026-12-23) |
| Doki Doki Literature Club Plus (64-bit) | Unity (Mono) | Works since build 82 with FEX Performance (owner, 2026-12-23; movie not checked). Was a black screen after the loading bar: Wine bug, fixed by the `ntdll.dll` byte patch. Its own dialogs follow the container's locale (ja_JP here): set English in the shortcut |
| Da Capo (BGI 1.69) | BGI | Black for ~33 s at the start (owner, build 86): it looks for ~600 missing files in 8 folders, each a whole folder listing on Android's storage. `ntdll.so` byte patch in APK >= 87 doubled the speed (17 → 40 numbers a second of 5000, owner's logs on #89), still too slow: closed after 80 s. Second byte patch (`fuse-lookup-ntdll.s`): missing short names ("BSA") no longer list the folder (in APK 109, not timed on the phone). Run of 2026-12-25 with the test mode (older build, FEX Performance): starts, two movies played. |
| Evangile | carries Soft-Denchi | Window opened outside the screen (x=2176, a saved place of a second monitor); `user32/0006` in APK >= 87 brings it back; the protection may still stop it 2026-12-25: works on FEX Compatibility incl. `op.mpg`; the window was moved back on the screen. |
| Slow Damage (English) | Nitro+ Mware, D3D11 | Launches and runs at 60 fps on WoWBox64 (owner, build 82). The animations in the log are drawn by the engine; no movie was opened in Wine |
| Kamidori Alchemy Meister | Eushully AGE | Not started yet: the owner ran the exe inside the patch folder `Kamidori 1_1 ENG`, which lacks `SYS4INI.BIN` ("cannot open the initialization file", same on FEX and Box64). Patch files belong into the installed game folder |
| Steins;Gate (Steam + Committee of Zero patch) | MAGES., D3D9 | Launcher and menu animation work at 60 fps (owner, build 80). Black for ~75 s at the start: the game compiles its shaders with `d3dcompiler_43` on one thread, slowed by FEX CUSTOM-1 (full SMC checks) |
| Bishoujo Mangekyou | QLIE | Hung in its first window on WoWBox64 0.4.4 and before, works with the owner's 0.4.5 build (2026-12-25). Likely cause: preset values never reached the emulator, x87 ran in float and a timer loop never ended. Fixed in the app and in 0.4.5-vn; not re-tested on the phone yet 2026-12-25: works on the owner's 0.4.5 build incl. movie. |
| Cartagra | Unity 4.5 (Mono, 32-bit), own movie playback | Works without problems (owner, 2026-12-25). One freeze in a test mode run with VN full debug on: WoWBox64 can leave its own locks held by a suspended thread (reproduced with `tools/vnlab/wowbox64/suspend.c`; fixed by patches 0008/0009 of 0.4.5-vn, APK >= 107) |
| The Most Forbidden Love in the World | AdvHD 1.9.2.5, D3D11 | Crashed or hung after about 50 s (owner, builds 123/124): 32-bit address space used up. Cause: `vcomp140.dll` starts its workers with an empty group affinity mask, Wine lost each thread's 4 MB stack. Fixed by `kernelbase/0001` (lab: x86 and ARM64 Wine with WoWBox64); not yet run on the phone |
| Tomoyo After | (Visual Art's) | Runs on FEXCore (owner, 2026-12-25) |
| Chrono Clock (`cmvs64.exe`) | CMVS | Works on FEXCore up to the story (owner, 2026-12-25); the 32-bit exe crashes, see Open work |
| Evenicle, KoiChoco, Ambition | AliceSoft, Unity, various | Work, the first two incl. movie (owner's test run, 2026-12-25) |
| Hanachirasu | Nitro+ N2System, windowed GDI | Runs at 66 fps. Buttons reacted late; works with `WINEESYNC=0` (owner, 2026-12-26). Automatic since builds 119/120 (that part not yet run on a phone) |
| Aiyoku no Eustia | BGI 1.520, exe wrapped in Themida (says so in its debug output) | **Starts now (owner, 2026-12-26; build and emulator not stated).** Before: FEX fails right at the start; WoWBox64 0.4.5-vn (build of 23 Dec, before patches 0005-0007) runs busy for 110 s, then a legal write into its own code section is reported as an access violation. The matching general emulator bug is fixed by patch 0010 (found with our own programs; the protection itself is not touched): try APK 109/110 on 0.4.5-vn, not proven to be the only cause |
| Daitoshokan no Hitsujikai (copy with changed `BGI.exe` + `kDays.dll`) | BGI 1.566, wrapped exe | **Starts now (owner, 2026-12-26; which copy, build and emulator not stated).** Before, as a black box 2026-12-25: starts on x86 Wine; on ARM a general WoWBox64 bug (patch 0010) crashes it, and past that the protector asks for the original disc. Not pursued beyond that; an original disc or an edition without disc check is needed |
| AIR (Steam, 64-bit) | engine-internal movie decode under FEX | Runs great with the FEX **Performance** preset (owner, 2026-12-03); the cutscene lag was the default FEX preset (TSO on) plus debug logging, not Wine/X++. Earlier startup failure came from a third-party `WINMM.dll` hook in the game folder |

Other branches: `claude/winlator-vn-features-2hu48b` (another agent) adds a VNDB tab,
playtime dialog and Wine font/anti-aliasing setup; it merges this branch periodically.
Media/Wine work stays on `claude/visual-novel-winlator-compat-2xmuv8`.

## Open work

- **State of 2026-12-30** (log, decisions, what was left out: `project-management/PLAN_2026-12-30.md`; reports: `tools/vnlab/research/s30/*.md`). Nothing of it is confirmed on a phone.
      Rule: before every push of Wine patches run `build-wine-patches.sh` **and** `build-wine-patches-arm64ec.sh` locally (clang is stricter than gcc; set 75's first build failed on that).
- [ ] **Owner: check the 30 December work.** Leave a game on a still picture for another app and come back (not black); Majikoi and White Album 2 openings; a Yuzusoft movie: pause, skip;
      Ever17 (sprites, `wined3d/0002`); a RAR/7z with Japanese names; an installer "for all users" appears in the library; a splash screen or launcher that is not rectangular;
      a game started from the home screen; rumble in two games in a row; a longer session on 0.4.5-vn (36 patches).
- [ ] GDI text drawn right after a DirectDraw update of the primary is painted over in the lab (0-11 of 20 kept; Windows 20 of 20, probe `w7-ddgdi`). A working fix waits in `tools/vnlab/trial/`; its cost per update must be measured on a phone first: see `research/s30/gdiperf.md`.
- [ ] Owner, app build of 30 December evening: a MUSICA! game (black at a full-screen start; X++ now keeps the pixels of a resized window and sends no late Expose to a Direct3D window),
      a game that loops short movies (If My Heart Had Wings: restart 20 ms instead of 200, `quartz/0036`; Windows needs 12-37 ms, `ds-pace` on the Windows runner).
- WoWBox64 against FEXCore on real ARM (workflow `fexbox-lab.yml` on `experimental`, report `research/s30/fexbox.md`; four Neoverse-N2, upstream Wine, no phone): failed tests of 60: 0.4.5-vn 9,
      FEX Stability/Compatibility 13, Intermediate/Performance 21, stock 0.4.4 36. FEX is up to about 40 % faster in plain integer code; x87 code runs 25-100x slower than native
      on FEX's exact presets, `_ftol` 29x on Intermediate, 5x on 0.4.5-vn, 31x on 0.4.4. Recommended default 0.4.5-vn: **asked the owner on 2026-12-30, not answered; do not change it without a yes.**
- Movie start (`research/s30/movieperf.md`): the largest part left is a new DirectDraw device for every VMR7 renderer (125-155 ms in the lab, also for the second movie).
- [ ] **Owner: The Most Forbidden Love in the World** after Settings → "Update Wine patches…" (patch set of 2026-12-29 or later; works in app builds 123/124 too).
- [ ] Owner (first app build after 2026-12-29): the emulator and version rows of container and shortcut settings are there at once; "Update Wine patches, WoWBox64…" names both results.
- Owner, builds 123/124: the EAccessViolation of a Delphi game and the hang of a Unity VN are gone on 0.4.5-vn (patches 0021-0031).
- WoWBox64 hang with exceptions in several threads: **fixed by patch 0030**, confirmed on real ARM (lab run 24, 6 machines: 6 hangs in 216 processes without it, 0 in 216 with it;
      its first version gave stale registers in 29 of 72 `suspend` processes, the merged one in 0 of 72). Open: a rarer hang at HLT, seen twice, only under qemu.
- [ ] Owner: "Last start" on the game page after a failed start: does it show the right ending and reasons, and nothing after a normal session? Tests that draw with Compose call `ComposeQueue.wake()` first.
- [ ] Owner: audit 3 (`tools/vnlab/research/night/audit3.md`, lab only): `winmm/0005` (waveOut position no longer 100 ms ahead: lip sync, voice-timed text)
      and `winegstreamer/0020` (XviD/MJPEG AVI now drawn as RGB32 with GDI). Also a game with xWMA voices/music (XAudio2 or XACT): line ends no longer cut
      (`xaudio2_7/0002`; lab only).
- [ ] WoWBox64 random x86 tests (`fuzz.c`): all 34 patches confirmed on real ARM (runs 25-28, six machines, speed as before; only the known `cpu.cvt`, `x87_float24`, `x87_tbyte`, one `faultregs` line and smc `output` differ). Left open on purpose (owner: no new ones): x87/SSE float differences, no thread or page-crossing tests, one qemu loader SIGSEGV without output (`tools/vnlab/wowbox64/README.md`).
- [ ] Owner (build 119/120 or later): a game that repeats short sounds quickly (clicks, voices) and one with CD music: `dsound/0002` (a sound restarted just as it ended stayed silent in 1 of 4 cases,
      our own `dsound/0001`), `mcicda/0003` (last 0.16 s of a track). Recordings against vanilla: `tools/vnlab/research/night/sound-check.md`; the phone's sound output is not in the lab.
- [ ] Owner: a game that plays its sound or voices with MCI `waveaudio` and stops/pauses them (`mciwave/0001`, lab only; `mciwave.dll` is new in the patch set).
- [ ] **Owner: Majikoi's opening and another movie game once more** (`quartz/0032`: calls that move or show the movie window wait for it again, at most 200 ms once; a stuck
      window thread was tested in the lab only). Audit of our own patches against vanilla Wine with open notes: `tools/vnlab/research/night/patch-audit.md`.
- [ ] Owner (APK 113 or later): a CatSystem2 game with a WebM opening, and a windowed DirectDraw game (`ddraw/0003`, `quartz/0030`; lab only, see
      `tools/vnlab/research/night/regress-112.md`). Before `ddraw/0003`, frames drawn through a clipper on another window than the cooperative one were lost.
- **Test suite and compatibility list live in their own repositories** (2026-12-24). `krulAfryki/VNlator-Test-Suite`: all suite code, built there, published as release `suite-latest`,
      downloaded by the app (Settings). `krulAfryki/VNlator-Compatibility-list`: `tested.json`, read by every phone without a key, written only from the owner's phone with a
      fine-grained GitHub token for that repository (`testlab/CompatOwner.kt`, `CompatPublisher.kt`, `CompatList.kt`, `ui/settings/CompatListRow.kt`; stored encrypted, never in the
      repo or a log). `suite/SuiteApi.kt` must be the same file in both repositories. Branch `compat-data` is only read by builds up to 86.
- **Reference runs on real Windows** (GitHub runner, `.github/workflows/windows-reference.yml` and `tools/winref/`, only on `experimental`; pushes with `[probes]` run just the
      small probes): what Windows does, next to our patched Wine. Results and open differences: `tools/vnlab/research/night/windows-diff.md`. Check a doubtful patch there first.
- [ ] **Owner: Cartagra (Unity 4.5), which froze once in a test run** (`RtlpWaitForCriticalSection` in `wowbox64.dll`): run it on **0.4.5-vn** (patches 0008/0009: Mono's
      collector stops threads; stock 0.4.4 has the same deadlock). Test `tools/vnlab/wowbox64/suspend.c`: 108 of 108 runs pass on real ARM machines (stock: none); not run on a phone.
- [ ] **Owner: WoWBox64 check (APK 113 or later, all 16 patches).** Bishoujo Mangekyou on the default (0.4.4) and on 0.4.5-vn, one movie game, and the speed of a heavy scene: "Performance (TSO)" really orders
      memory on 0.4.5-vn only, and only when the phone does it cheaply: send a log, the line `x86 memory order:` tells. If My Heart Had Wings again on WoWBox64: its random start hang fits the missing ordering.
      0.4.5-vn becomes the default when that looks good.
- [ ] Owner: text of games that ask for a missing font (APK after 87) is now smaller and in another face than before in some games; tell us if one looks worse.
- [ ] **HUD crash on build 86 (owner, 2026-12-24): cause not found.** No HUD Java/JNI code changed between builds 82 and 86, and switching it on/off with every preset
      does not fail in unit tests. HUD failures from Java now switch the HUD off and log `[hud]` with the stack trace. Two native suspects are defused: no second Vulkan instance during a game (`GPUInformation.getSystemRenderer`), and the KGSL load reader stays off
      after a native crash within 20 s of its start. `core/CrashReports.kt` keeps Java crashes and Android's own crash records in `logs/app-crashes` (in "Share logs"). If it dies again: ask for that,
      the way it was switched on (sidebar or saved for the start), Classic or Modern, and the display server.
- [ ] **Owner: check the night's patches** with `tools/vnlab/research/night/test-list.md` (10 short tests first). Most at risk: sound (new dsound/FAudio), movies (quartz), a 32-bit game that
      dislikes 4 GB addresses. The test mode can do most of it alone.
- The night's experimental jobs (DXVK shader cache, text log, reading gestures, Windows reference run) are merged into `experimental`; list in `project-management/EXPERIMENTAL.md` there. None is confirmed on a phone.
- [ ] **Owner: second run of the test suite** (app >= 87 + suite >= 1). Check: download in Settings; pointer and yellow cross meet on the button (Evenicle); Start of If My Heart Had
      Wings and a vertical menu (Hanachirasu); a crashing game (Chrono Clock) ends after some seconds; "Mouse" gives the pointer to the user; list token is accepted and "Mark" commits.
- [ ] **Chrono Clock (CMVS, `cmvs32.exe`)**: crashes with the original and the patched exe, WoWBox64 and FEXCore, DXVK and WineD3D: read of 0x11B at 0x406AC6, ~10 ms after the first
      window. In two logs the line before is the font request for MS Gothic. Unproven leads: font setup, or `cmvs.cfg` of another PC (asks for 2048x1152). Next: test with `cmvs.cfg` renamed.
- Compatibility research (2026-12-22/23, branch `ccr-abf9c2bb-2ys1tw`): engine map and state of the VNDB top 300 in `tools/vnlab/research/top300/README.md`,
      movies/GDI+/sound in `research/deep/`, copy protection in `research/drm/`, X++ in `research/xpp-lab.md`, ideas in `research/swarm/README.md`.
      Every never-run engine with a free trial now reaches its story text in the lab. **Waits for the owner:** general Wine fixes that let
      Soft-Denchi's own runtime start (`research/drm/01-soft-denchi.md`; not built, not shipped).
- [ ] Owner: Kamidori from the installed game folder; movies: Danganronpa 1, The Nonary Games, Riddle Joker or Café Stella (suggested 2026-12-23).
- [ ] **Owner: phone test of the December 2026 sweep** (branch `ccr-abf9c2bb-2ys1tw`, state and decisions in
      `project-management/SWEEP_2026-12.md`). First owner results (2026-12-23): Kara no Shoujo, Ever17, Grisaia and Subahibi work; the rest is untested on a device. The log line `[patches]` shows which patch set is active.
      Title list with what each one proves: end of `project-management/SWEEP_2026-12.md`. Groups:
      1. Start: containers and desktop open (64-bit patch DLLs are new), `[patches]` line without FAILED, first start of old containers.
      2. Movies: WA2, Majikoi, Ever17, Senren＊Banka, Sabbat, IMHHW (loops); colours of a Yuzusoft movie; a Unity VN with a movie.
      3. Sound: MIDI or DirectMusic game, music of a mixed-mode CD, sound after switching apps or unplugging headphones.
      4. X++ drawing: Grisaia CGs and settings page, windowed 1280x720 game (larger screen offered), Fit game window, brushes and borders.
      5. Tools: type Japanese text, screenshot, game clipboard, share logs, Back/Exit question, picture-in-picture, 60 Hz request.
      6. Library: add all games of a folder, Japanese .zip/.7z, engine line, save backup and restore, disc mounted while a game runs.
      0. New 2026-12-23: Akatsuki no Goei Trinity without a wrapper: after about half a minute on the black window the popup "DirectDraw problem?" lets
         you pick a wrapper. Working DirectDraw games (Ever17, WA2, Majikoi) must not show it. All popups have the app's design, Back closes them.
      7. WoWBox64 0.4.5-vn on a packed or crashing game (start help offers it): becomes the default if nothing gets worse.
- [ ] Owner (library batch, `core/{VnEngine,GameScanner,ShortcutCreator,GameArchiveImport}.kt`, `ui/filemanager/GameAdd*.kt`): in the File
      Manager try the add-all button on a folder of games, "Extract here (Japanese names)" on a Japanese zip (names readable, game starts),
      adding the same exe twice (settings kept), the "Engine:" line on a game page, and Settings in the VNDB tab "Look up new games"
      (on by default since 2026-12-25). Host unit tests pass; nothing was run on a device.
- Stub pass: `IMediaSeeking::SetRate` works since `winegstreamer/0015` + `quartz/0020` (sample times are divided by the rate; pitch changes with the
      speed). Still stubs: IVideoFrameStep (CanStep E_NOTIMPL), IMediaDet::GetBitmapBits. AVI with MS Video 1, Indeo, MS RLE and PNG plays since
      `winegstreamer/0013-0014`; UtVideo, zlib and raw YUV9 AVI still show no picture. `quartz/0019`: Stop then Run resumes at the stop point like Windows.
      Lab: the default renderer hung in 1 of 60 (before) and 2 of 60 (after) runs, cause unknown.
- [ ] Lab sweep 2026-12-18 (reports in `tools/vnlab/research/trials/`, research in `tools/vnlab/research/0*.md`, 54 verified trial URLs in `03-new-trials.json`): Artemis (Harmonica no Yoru), QLIE (Osanazuma), Softpal (Chinkamo), CMVS, BGI (Kudan no Folklore), Siglus, KiriKiri all start with correct Japanese text; **no new Wine bug found**. Findings: (1) **lab input artifact**: instant xdotool clicks are missed by engines that poll the button once per frame (looked like 'Softpal ignores input'); `run.sh` click/press now hover + hold 150 ms (`clickfast` = old). (2) QLIE needs a desktop >= 1024x768 (Wine hides modes taller than the desktop; default container is 1280x720, owner keeps it): set the container screen to 1366x768+ for such games. (3) zip entries with cp932 names must be re-decoded (`name.encode('cp437').decode('cp932')`), raw cp932 file names are unopenable by Wine. (4) BGI retail trial needs its `Setup.exe` (BGI.exe alone exits). (5) Lab movies through the game's own texture renderer / krmovie VMR9 look black on llvmpipe (BGI logo.mpg, Chiikano op wmv) although the same engines play on the phone: lab cannot judge presentation. (6) App: taps now hold the left/right button 90 ms (was 30) for engines that poll. CMVS (Nora to Oujo 2 trial, 1.15 GB; the 60 MB 'teaser' is only an mp4): works in ja locale incl. CG scenes, but the default en_US locale fails at start (`loadLabel script.dat Invalid argument`, exit 34): check on the phone that `[locale] Japanese program` is logged for its exe; it loads `plugin/TheoraLib.dll` (own Theora movie path). Unverified: movies of Chiikano/Kudan, Daitoshokan official trial (download throttled, partial `/opt/vnlab/dl/bgi_daitosho/trial.zip`).

- [ ] Owner (APK from 2026-12-16 build): (1) affinity: shortcut with own CPUs 3,4,5 → task manager dialog should show only those, log has `[vnsched] affinity set ...`; (2) VN Probe shortcuts gone from desktop, toggle in Settings → Logs; (3) VN full debug log has `[vndebug]` header + FEX/Box64/DXVK lines; (4) Experimental → Device simulation: core/CPU%/RAM limits visible in perf log/`[vnsched]`, import a profile. Nothing was built or run on a device when written; fix compile errors first if CI fails.

- [ ] Owner (APK after 2026-12-13 noexec patch, VN debug on): IMHHW RE_EN start; Yume Miru "registry error" (log now has `reg` lookups);
      G-senjou movie (log shows why krmovie.dll does not load; also check `plugin\krmovie.dll` or `krmovie.dll` next to the exe exists).
      Sharin no Kuni works with a DirectDraw wrapper; ef works on FEX, crashed sometimes on WoWBox64 (no log yet).


- [ ] Owner: Ever17 movies with builtin quartz after `winegstreamer/0002` (should be 30 fps like native). Earlier: Ever17 with patch set 47 (quartz/0004, gdi32/0002): builtin DirectShow + DDraw wrapper dd7to9 or d7vk → movies visible and smooth? Text in MS Gothic (IPAGothic) without a missing-font toast? Also re-check WA2/Majikoi movies (same VMR7 presenter). Game font picker lists container fonts only on APK ≥ 48.

- [ ] Features branch (`claude/winlator-vn-features-2hu48b`, 2026-12-05) added `wine-patches/gdi32/0001` (per-game font scale/face + missing-font report) and publishes Wine patch sets from that branch too. Compat branch: merge that patch and `gdi32` in `MODULES` before the next Wine-patch publish, or gdi32 is dropped from the set.
- [ ] Owner: build ≥ 42 APK reinstalls the system files on first start (ImageFS v23); containers should boot again.
- Alpha prep (2026-12-05, this branch): VN defaults + slim APK + store removal pushed; owner to verify a fresh install (new ImageFS/Wine archives only reach a phone on a fresh install or ImageFS reinstall) and that the library/settings work without stores. Build 41 APK: 433 MB (ImageFS 96, Wine 82, container pattern 40, d3d components 31, Zink 17). Next size candidates: dex is ~70 MB unminified (classes.dex 42 MB; material-icons-extended etc.): R8 for debug needs keep rules for JNI/Gson/Retrofit classes and a device test; then OpenXR (Quest VR), LSFG, old DXVK 1.10.3/VKD3D 2.8/nglide assets.
- [ ] Owner: Muv-Luv on the next APK should offer "Install & close" for the Visual C++ 2015-2022
      runtime; then start it again.
- [x] MF/EVR colour bugs: fixed 2026-12-22 (`evr/0003`, `mfplat/0002`; lab with DXVK 2.3.1), owner to confirm on the phone. History: (1) MF source reader RGB32 output inherited the YUV
      source's `MF_MT_DEFAULT_STRIDE` (640 instead of 2560; pixels fine, readers walked a quarter pitch) → `mfreadwrite/0001`.
      (2) EVR `GetCurrentImage` `96571b` = **DXVK < 3.2** YUY2→RGB shader with integer-divided BT.601 coefficients (R=Y'+V', G=Y',
      B=Y'+2U'); fixed upstream in DXVK 3.2. Wine topology picks YUY2 for the EVR, so MF movies (Senren＊Banka) on DXVK 2.7.1 may
      have slightly wrong colours. Decision pending: offer/default DXVK ≥ 3.2 for MF games, or patch that shader (Grisaia works on 2.7.1).
      (3) AVI XviD/MJPEG to RGB32: `msrle32/0001` + narrowed `winegstreamer/0006` (see lab conformance item). Owner: VNprobe `mf.decode.*`,
      `ds.decode.xvid_mp3.avi`/`mjpeg_pcm.avi` should pass (ds.decode now logs `sub= bpp= sizeImage=`).

- [ ] Owner to test: Sabbat cutscene (white rectangle gone?), WA2 mouse with debug toggle off.
- [ ] Owner to test WA2 movie CPU/power/mouse with the alias path: VN debug OFF, Performance
      log ON; then the same with Box64 preset Intermediate and Performance. Read `[vnperf]` lines.
- [ ] Owner to test Grisaia at 1080p (static CG fps) and send a `+font,+dialog` log of its settings dialog.
- [ ] Owner to test Grisaia 1080p (dirty-row uploads).
- [ ] Java X server lacks the readback, alias, paint-through, pixmap-frame and dirty-row fixes.
- [ ] Owner: Kanon on APK ≥ 61 (ntdll LC_ALL patch): log should show `[locale] Japanese program`, no Font setup box, Japanese dialog text.
      Check that Steam/English releases already working (Sabbat, Senren, Summer Pockets, ATRI, Fureraba…) did not switch
      their text language because of the Japanese locale; if one did, set English in its shortcut (or we add exceptions).
- [ ] Grisaia settings dialog overflow: likely font metrics; the features branch maps JP UI fonts
      to Noto CJK (larger metrics), check together after its merge.
- [ ] Owner: a game that asks for a missing Windows component: the dialog names it, Install works (MFC 2005/2008, mfc42.dll first). Catalog (external) still lacks a real 2012 x86 installer and an installable VB6; codec failures are not detected (`tools/vnlab/research/05-dll-audit.md`).
- [ ] Owner: 64-bit DLLs (first time in an APK): containers and desktop start, `[patches]` without failures, a 64-bit game with a movie and Fate/hollow ataraxia still run. Undo: publish a set without them.
- [ ] New HUD (2026-12-23, branch `ccr-abf9c2bb-2ys1tw`): the owner approved the pictures; it runs on the phone (build 82). Still to compare:
      FPS with a known game (60 fps title, 30 fps movie, Grisaia CG), and check that the DRAW and FILM lines name the right thing.
- [ ] Possible: upstream the Wine patches.
- Ever17 Himmel "fit font was not found" popup: **owner decision (2026-12-08): leave it, click OK.** The game then uses its own text renderer, which looks right. The Consolas replacement and `gdi32/0003`/`0005` were reverted (per-font metric fixes do not scale across VNs).
- [ ] Owner: virtual CD drives (sidebar → Disc drive): School Days: disc 1 in E:, run the installer, at "Please insert Disk 2" tap "Put in E:" on disc 2, then OK (link-only swap, no mountmgr redefine). If an installer checks the volume label, it needs a mountmgr label refresh (64-bit `mountmgr.sys`, arm64ec build not set up).
- [ ] Source audit: quartz `put_FullScreenMode` implemented (`quartz/0006`, VMR7/VMR9/old renderer: borderless owned topmost popup); device results of VNprobe `ds.play.fullscreen.*` and `ds.amstream.ddraw.*` pending. amstream's DirectDraw-stream flow (the one VNs use) already works in 11.9. `IVideoFrameStep` still stubbed.
- Lab conformance run (2026-12-15): our patches failed Wine tests that pass on vanilla 11.9; **fixed** (quartz/qasf/winmm/msvfw32/
  msrle32/avifil32/amstream tests 0 fails, qasf 1 Windows-correct todo). quartz/0004 keeps vanilla QueryAccept, VMR7 windowed connect
  prefers RGB32 when upstream offers it; quartz/0002 updates the default destination rect on the async path; quartz/0006 full screen
  lives in the filter graph's IVideoWindow (renderers return E_NOTIMPL like native); qasf/0001 starts per-stream threads only when
  downstream Receive can block (renderers do → WA2 kept); winegstreamer/0006 only for compressed AVI streams. **The "AVI Decompressor
  RGB24-sized samples" bug was msrle32 copying RGB24 into RGB32 with memcpy** → `msrle32/0001` (depth conversion). Owner: re-check
  Ever17/Majikoi/WA2 movies after this set.
- [ ] Lab swarm stopped 2026-12-15 (hourly task disabled). Trials left: anemoi OP movie, remaining engines in `tools/vnlab/catalog.md`.
      Lab passes: Yakimochi Stream (krmovie Buffer Renderer, 29.94 fps), maukoro (AdvHD), Tri Anthology (NScripter), Hoshimemo (FVP, owner
      confirmed on device). **Found, not fixed (not reproduced 2026-12-22 in a virtual desktop: 1:1 picture, exact clicks, `research/swarm/04`):** fullscreen display mode smaller than the desktop (1280x720 on 1600x900) stretches the
      picture but mouse coordinates are not scaled (winex11 unix side; repro `/opt/vnlab/var/t-src/modeclick.c`). Workaround: container
      screen = game resolution.
- [x] Closed 2026-12-23 (owner: a wrapper is fine; the app now notices the hang and offers one, `DDrawWatch`). Akatsuki no Goei Trinity CE (KiriKiri 2: sys.tpm + layerEx*/windowEx plugins; 2026-12-15 logs, 5 runs): **works perfectly incl.
      movies with DirectDraw wrapper cnc-ddraw or dd7to9** (owner); builtin ddraw and other wrappers that forward to it (`ddraw_.dll`
      → builtin) show the window with its menu bar and a black client, FPS 0. Not a crash: the game's main thread hangs (0% CPU, no
      more log lines) inside `SetWindowPos` of its 1280x701 drawing child (style 0x56000000) while switching to borderless full screen
      (toplevel style 0x96080000), right after `move_window_bits`; the wined3d CS thread's last line is a client-surface geometry update
      of the toplevel. Lab (krkr.exe 2.32 `-drawer=dd`, windowed and `fullScreen=true`) does not reproduce. Next: `+ddraw,+d3d,+win,+seh`
      log of the hang, or reproduce the windowEx-style menu removal + child resize in the lab; check whether `ddraw/0001` (present per
      primary write) is involved. Until then: use dd7to9/cnc-ddraw for this game. **Lab 2026-12-20 (agent aka-, branch worktree-agent-ac461e2b5118131ca): NOT reproduced.** Reproducer `tools/vnlab/repro/aka-ddraw-switch.c` (mingw i686; args: `top` swapchain on toplevel, `xthread`, `pump` owner message loop, `offset` toplevel at 100,60, `gdi` GDI StretchBlt from presenter) runs 1296x839 windowed → SetMenu(NULL) + style 0x96080000 + toplevel 1280x720 + child 1280x720, presenter Blt every 8 ms, 7 variants x 1 run each, all exit 0 with ~1100-1350 presented frames, no stall (builtin ddraw, patched ddraw/0001 present path active: `ddraw_surface_present_primary` traced). KiriKiri probe `tools/vnlab/repro/aka-krkr-borderless.tjs` (borderStyle=bsNone + setPos(0,0)+setInnerSize(1280,720) on `-drawer=dd`) finished cleanly; the border change is only inferred from a 1292x732 resize, not confirmed. Lead, unverified: `win32u` `update_client_surfaces` (under win32u `surfaces_lock`) calls winex11 `client_surface_update_geometry`, which takes the global `win_data_mutex` (`get_win_data`); `client_surface_update` (CS-thread present/swap) takes the same two locks in the same order, so the cycle needs a third lock holder. 2026-12-23: also not reproduced on X++ in the lab (`xpp.sh`, 12 variants, GLX and EGL, all exit 0). Next: a `+ddraw,+d3d,+win,+seh` log of the phone hang.
- [ ] Daitoshokan no Hitsujikai (BGI, Japanese release from an abandonware site + `kDays.dll` next to `BGI.exe`; 2026-12-15, 10 logs):
      never shows a window. Right after `BGI.exe`/`kDays.dll` load (before any Win32 call): WoWBox64 spins at 100% forever (all presets,
      Box64 log adds nothing), FEXCore dies with `virtual_setup_exception stack overflow` in host code. Wine flags `BGI.exe` with
      "disabling no-exec" (unusual sections: packer/protection). Startup code breaks under emulation, not a Wine API gap. Runs with
      `BOX64_DYNAREC=0` crashed Winlator's `winhandler.exe` instead (game never launched). Owner will test other copies later.
      **2026-12-16, 3 more logs (FEX, FEX, WoWBox64; VN debug on):** identical in all three. Wine side is fine: BGI.exe loads, `kDays.dll`
      (native) loads as an import, user32/gdi32/ole32 initialise, fonts and the X11 driver config are read, then the main thread sits at
      99% CPU forever with no further Wine trace (no `err:`/`fixme:` from the game; no window ever created). Run 1 (FEX) died after ~6 s with
      `virtual_setup_exception stack overflow` on the 64-bit stack (0x100110000-0x10020fd20, sp 0x100110630, i.e. the full 1 MB used = runaway
      recursion while handling an exception); FEX run 2 and Box64 spun. **`kDays.dll` is not part of BGI: it is "Visual Art's Game Universal
      Cracker" (no-CD crack), packed with ACProtect** (public sandbox reports), i.e. an anti-debug packer (SEH/trap-flag/timing tricks) that is
      known to misbehave under emulators. Decision: do not chase it (reversing a protection packer is out of scope). Next data point is
      **engine vs crack**: run the official August web trial (`tools/vnlab/catalog.md`, BGI row) or a copy with the original `BGI.exe`
      and no `kDays.dll` under FEX and WoWBox64; if the trial starts, the engine is fine and only this crack is incompatible.
      **2026-12-16 later:** FEX with full SMC checks (`CUSTOM-1`) still spins (same trace). Owner uploaded `BGI.exe` (5.18 MB) and `BGI.hvl`
      (header-only inspection): the exe is **packed and patched**, not a plain rip: sections `rjwkuulw`/`iemfacyk`x2 (random names), entry point in the
      last `iemfacyk`, an added `.detour` section and `.idata ` with `kDays.dll` injected as the 3rd import. `BGI.hvl` (BHV file list) names the retail
      set `BHVC.exe`, `BGI.exe`, `*.arc`, an ESU updater: so the owner's exe is not the retail one. Not pursued (protection packer). Needs an unpatched BGI.exe.
      **+seh log (19:22, FEX CUSTOM-1):** after `kDays.dll` DllMain and ole32 init the packed BGI.exe raises `EXCEPTION_PRIV_INSTRUCTION` at 0x9d30c9 and
      0x6346b9 (inside the packer's own section; its SEH handler at 0x9d30a5 returns ExceptionContinueExecution both times), then an AV writing 0x130000
      with esp=0x130004 (just above the stack top) and ebx=0x240c8b04 (4 code bytes), after which the SEH chain head is a handler at 0x0: Wine calls it, it
      faults (exec AV at 0), and the dispatch repeats forever (spin; FEX run 1: host-stack overflow in `virtual_setup_exception`). So the packer uses
      privileged-instruction exceptions as an anti-emulator/anti-debug check and its derived state is wrong under FEX/Box64. Finding which
      instruction/value differs needs the protector's decrypted code: not done (protection analysis). Possible generic hardening, not done: terminate the process
      instead of looping when a SEH handler address is invalid.
      **BHVC.exe (Buriko Hash Value Checker, 19:32/19:33 logs + screenshot):** runs fine on FEX and Box64 (plain console program, clean log): `BHVC.exe` OK,
      **`BGI.exe` ERROR** ("damaged file detected, reinstall the game"). Confirms the owner's `BGI.exe` is not the retail file (crack-patched, hash differs
      from `BGI.hvl`). Conclusion: engine/Wine/emulator are not the problem; this copy cannot work without an original `BGI.exe`. Closed unless a retail
      copy turns up. (Side note: the console window's Japanese text renders as garbled glyphs, cosmetic.)
- [ ] Compatibility swarm (2026-12-14, this branch, hourly scheduled continuation): Linux lab with our Wine 11.9 + patches (`tools/vnlab/`), Wine conformance tests for media DLLs (`todo_wine` = differs from Windows), per-engine call-sequence replication in VNprobe (`tools/vnprobe/engines/*.md`, `engine.<family>.*` tests), free/trial VN catalogue, MF colour bug.

## Crucial debug info for VN reports (checklist)

Ask for / look at these first: `[vndebug]` header (device, RAM, build, patch set, emulator, presets, screen, exe PE sections: random section names = packer/crack),
`[vnsched]` (affinity really applied, RAM ballast), `[vnperf]` (per-thread CPU, `config:`), `err:module`/`import_dll … not found` (missing redistributable),
`warn:module` (failed LoadLibrary of plugins such as krmovie.dll), `err:seh`/`EXCEPTION_*` + FEX/Box64 lines (emulator or protection), DXVK `info:`/`warn:` lines,
quartz/winegstreamer/mfplat traces for movies, `noexec filesystem?` (game on D:), locale line `[locale]`. Enable via Settings → Logs → VN full debug.
