# 09: everything that stops a VN before its engine starts (installers, launchers, shop wrappers, patch DLLs)

2026-12-22. Method: reading our app and Wine 11.9 source, listing the bundled runtime (.wcp) and component catalogue, small lab tests (x86 Linux, WineHQ 11.9; no phone, no emulator).

## Summary
1. **[tested]** .NET programs exit silently (no Mono, no dialog) and HTML launchers show a blank page (no Gecko); both are one-line additions to `MissingRuntime` (F5, F6).
2. **[tested]** Our registry override `dinput/dinput8/xinput* = builtin,native` silently ignores patch DLLs with those names in the game folder (F3). All other common proxy names load without any override, unless their version resource says Microsoft (F4).
3. **[tested listing + source]** The phone runtime has no 16-bit support: 16-bit installer stubs and Win16 games cannot run (F1).
4. **[tested]** Inno/NSIS installers work in Wine; the bundled innoextract cannot read current Inno versions, so do not unpack games with it (F7). RAR/SFX with Japanese names is the real unpack gap (F8).
5. Shop DRM is mostly unverified; the app should only say that protection may be the reason (F9).

## Findings
### F1. The phone runtime has no 16-bit support at all
- **[tested]** `tar -tJf wine-11.9-arm64ec.wcp` (SHA-256 a20b6726…, the one `app/build.gradle` pins): no `winevdm.exe`, `krnl386.exe16` or any `*.dll16` (the WineHQ x86 lab build has them).
- **[source]** wine `dlls/ntdll/unix/process.c:249-253` returns `STATUS_INVALID_IMAGE_WIN_16` for an NE file; `dlls/kernelbase/process.c:364-379` then starts `syswow64\winevdm.exe`, which does not exist here. So pre-~1999 installers with a 16-bit stub (InstallShield 3 `_SETUP`/`SETUP.EXE`, old Japanese setup programs) and Win16 games cannot run.
- Not fixable by us (16-bit segments under arm64ec emulation). Fix: app side, see F5 (detect NE, unpack instead, or say so).

### F2. No wine-mono and no wine-gecko in a new container
- **[tested]** runtime and `prefixPack.txz` listing: no `windows/mono`, no gecko runtime (only the `npmshtml.dll` plugin stub). App code sets no `mscoree`/`mshtml` override and installs neither by itself; both exist only as manual catalogue components (`mono`, `mono-10.x`, `gecko`).

### F3. Our own `dinput`/`dinput8`/`xinput*` = `builtin,native` override silently disables patch DLLs with those names
- **[tested]** 36 marker proxy DLLs next to a 32-bit test exe (`LoadLibraryA` by bare name). With no override 26 load from the game folder (version, winmm, d3d8/9/11, dxgi, dinput, dinput8, dsound, ddraw, msimg32, wsock32, winhttp, wininet, dbghelp, dwmapi, uxtheme, xinput1_3, msacm32, msvfw32, opengl32, shfolder, userenv, iphlpapi, wtsapi32, hid). After `DllOverrides` `dinput8=builtin,native` (same for dinput, xinput1_3): all three load **builtin**; `WINEDLLOVERRIDES=dinput8=n,b` brings the game-folder one back.
- **[source]** `core/WineUtils.java` `applySystemTweaks` writes exactly that for dinput, dinput8, xinput1_1..1_4, xinput9_1_0, xinputuap (and `native,builtin` for d3d*, ddraw, dxgi, opengl32 on Adreno, so those proxies work). Wine applies the registry value by base name to game-folder DLLs too (`dlls/ntdll/unix/loadorder.c` `get_load_order`).
- Affects English patches / hooks / mod loaders that ship as `dinput8.dll` (common ASI-loader name) or `dinput.dll`/`xinput1_3.dll`: the game starts but untranslated or unpatched. How many VNs: **[guess]** few, but the failure is silent.
- Fix (app, ~40 lines, low risk): at launch look in the exe's folder for `dinput8/dinput/xinput*.dll`; if the file is a PE without the "Wine builtin DLL" mark and its CompanyName is not Microsoft, add `name=n,b` to that launch's `WINEDLLOVERRIDES` and log `[patchdll]`. Check on phone: log line, translation appears.

### F4. Which patch DLL names need no override; which can never load
- **[tested]** (same run) Game-folder proxies need no override for the names above. Never loaded from the game folder: ws2_32, comdlg32, gdi32, imm32, kernel32, ole32, setupapi, user32 (all in `HKLM\...\Session Manager\KnownDLLs` of the prefix, as on Windows) and comctl32 (manifest/SxS or already loaded **[guess]**).
- **[tested]** A proxy whose version resource says `CompanyName = "Microsoft Corporation"` (patch authors sometimes copy the original DLL's resources) loads **builtin**, silently (all names except userenv and hid). **[source]** `loadorder.c` `version_heuristics`: no version resource or another vendor → `n,b`, Microsoft → default (builtin). Same auto-fix as F3 applies: a small DLL (< ~2 MB) named like a system DLL next to a VN exe and claiming Microsoft is worth a log line, not an automatic override (real redistributables ship that way).
- So advice like "set winmm/version to native,builtin in winecfg" is not needed here.

### F5. .NET launchers/games die with no message; nothing offers the runtime
- **[tested]** C# `winexe` (x86, built with `mcs`) in a prefix without wine-mono: exits 255, `Main` never runs, only log line `err:mscoree:CLRRuntimeInfo_GetRuntimeHost Wine Mono is not installed`. No dialog at program start.
- **[source]** the install dialog exists only on the prefix-setup path and is skipped in wow64 processes (`mscoree_main.c:846-878`); run-time loading just fails (`metahost.c:421-424`).
- Affects: .NET configuration tools/launchers, XNA titles and some western indie VNs. Ren'Py, KiriKiri, Siglus etc. are native and unaffected.
- Fix (app, small, low risk): in `MissingRuntime` also match `Wine Mono is not installed` → suggest catalogue `mono` (same card/dialog as today). Better still, before launch: exe has a COM descriptor data directory (PE directory 14) and the prefix has no `windows/mono` → offer it. Do not suggest the `dotnet4x` installers first (heavy, run their own setup).
- Phone check: run any .NET config tool; log shows the line; after installing `mono` from Missing components the window appears. Whether mono runs under WoWBox64/FEX was not tested.

### F6. HTML launchers/settings pages (WebBrowser control, HTA) without wine-gecko are blank
- **[tested]** `iexplore file:///…` with no gecko: the window frame draws, the page area stays white, no prompt appeared within 28 s. (The `mshta` script test gave no output either way; not counted.)
- **[source]** `mshtml/nsembed.c` `load_gecko`: tries registry/data dirs, then `control.exe appwiz.cpl install_gecko` (downloads over HTTP from source.winehq.org), else only the log message `Could not find Wine Gecko. HTML rendering will be disabled.`
- Fix: add that message to `MissingRuntime` → catalogue `gecko`. Games can usually be started past such a launcher by choosing the real game exe (GameScanner already penalises "launcher"/"boot" names). WebView2 and AIR exist in the catalogue only as installers that run their own setup (`RUNS_OWN_SETUP`: `webview2`, `aairruntime`), so the app cannot add them offline; **[guess]** WebView2 is unlikely to work anyway.

### F7. Installers run fine; unpacking them on Android is mostly not needed, and our innoextract is too old
- **[tested]** in the lab: official Inno Setup 6.4.3 installer `/VERYSILENT` installs and writes its `Uninstall\Inno Setup 6_is1` key; an NSIS installer built with `makensis` `/S` installs. Disk-space checks: **[source]** `kernelbase/volume.c:678-682` caps `GetDiskFreeSpaceA/W` at 2 GB, so old installers do not overflow.
- **[tested]** `innoextract 1.9` on that same 6.4.3 installer: `Unexpected setup data version` … `Stream error while parsing setup headers!`. The bundled `libinnoextract.so` knows data versions only up to 6.1.0 (strings in the binary). It is used only by the component installer today (`OfflineComponentInstaller.kt:120`), not for games, so: keep "run the installer" as the path; do not build a game unpacker on this binary.
- Bundled `lib7zz.so` is 7-Zip 24.08 (its binary names NSIS and RAR5; cab, msi, iso/udf, lzh are in the lab's 7-Zip 23.01 format list, **[guess]** same here); also only used for components. Missing for VNs: InstallShield `data1.cab` (needs `unshield`, MIT licence, library ~48 KB x86-64), Wise and Setup Factory (**[guess]** no maintained extractor worth bundling).
- InstallShield 5/6/7 32-bit, Wise, Setup Factory, MSI custom actions: **not tested** (no free sample built). Only the 16-bit stubs (F1) are certain to fail; InstallShield 6+ discs often ship a 32-bit `setup.exe` beside `data1.cab` **[guess]**.
- **[source]** File Manager runs `.exe/.msi/.bat` through a temporary shortcut (`FileManagerController.java:716,922`), so the automatic Japanese locale applies only if the installer's own resources are Japanese. **[guess]** Japanese ANSI installers with an English/neutral stub run in code page 1252 and create mojibake folder names; cheap fix: also treat an exe as Japanese when the folder holds Shift-JIS/kana file names, or ask.

### F8. Japanese archives and self-extractors
- **[tested]** zip with cp932 names (no UTF-8 flag) and the same data as `.exe` self-extractor: `7z` 23.01 on Linux writes the raw cp932 bytes as names, with or without `-mcp=932`. Names like that cannot be opened by Wine (already noted in docs/FINDINGS.md).
- **[source]** `GameArchiveImport.kt` handles only `.zip`/`.7z` with a chosen charset: good. Missing: `.rar` (common for Japanese downloads, often as `partN.exe` + `.rar` volumes), `.lzh`, and zip-SFX `.exe`. Running an SFX inside Wine with the Japanese locale is the workaround today. A RAR/LZH path through `lib7zz` must fix names afterwards (re-decode bytes as cp932), medium size; RAR extraction is allowed by 7-Zip's unRAR restriction licence (no RAR *compression*).

### F9. Shop activation and wrappers: recognise and say so (no workarounds)
| What | Status under Wine | How the app could recognise it |
|---|---|---|
| DMM/FANZA client DRM | **[reported]** one user: no DMM-sold game they tried runs ([post](https://lemmy.imagisphe.re/post/119096/419403)); anecdotal | **[guess]** no verified file signature; do not auto-detect |
| DLsite wrappers | **[reported]** same thread: PlayDRM works, other DLsite DRM does not; DLsite also sells DRM-free | **[guess]** no verified signature |
| Disc checks on a disc image | **[reported]** kernel-driver/physical-disc checks fail ([CodeWeavers](https://support.codeweavers.com/my-cd-is-in-the-drive-and-the-game-doesnt-see-it)); our virtual CD gives type, label, serial only | **[guess]** SafeDisc: `secdrv.sys`, `drvmgt.dll`, `00000001.TMP` in the folder |
| Steam DRM stub | **[source]** the app ships no Steam client (docs/FINDINGS.md, Slim APK), so a stubbed exe cannot pass its check; not tested here | **[guess]** PE section `.bind` plus `steam_api*.dll` |
| Protectors (Themida etc.) | **[reported]** (docs/FINDINGS.md, phone logs) a packed/patched BGI copy fails under FEX and WoWBox64; Themida itself not tested | `VnDebugInfo` already flags unusual PE sections |
| AlphaROM, SoftDenchi, MangaGamer, JAST, Denpasoft | no usable source found (two searches); unknown | none |

- Fix (app, ~60 lines): one "this copy has copy protection / needs a shop client; if it does not start, that is the likely reason" line on the game page next to `Engine:`. Word it as a possibility, never block the start, give no bypass advice.

### F10. English patches, translation hooks, locale tools
- Proxy DLL handling: F3/F4 above are the whole automatic detection needed. Proposed rule at launch: for each `*.dll` next to the exe whose base name is a Wine builtin and that lacks the Wine mark: log `[patchdll] name vendor`; add `name=n,b` only for names our registry forces to builtin (dinput, dinput8, xinput*).
- `d3d9.dll`/`ddraw.dll`/`dxgi.dll` in a game folder already win (our override is `native,builtin`), which also means a leftover Windows wrapper there replaces DXVK. Worth the same log line.
- Locale emulators (Locale Emulator, AppLocale): not needed, the app sets the locale itself; point the shortcut at the game exe, not the emulator. **[guess]** not tested.
- xdelta-style patchers are plain command-line/GUI programs; Textractor/VNR hooks: **not tested**.

## Proposed order of work
1. F3 `n,b` for game-folder dinput/dinput8/xinput proxies (small, certain).
2. F5/F6 match the Mono and Gecko log lines in `MissingRuntime` (small; the app's default `WINEDEBUG=-all,err+module` hides the Mono line, so add `err+mscoree`; the Gecko text is a `MESSAGE`, always printed).
3. F1 detect an NE (16-bit) exe before launch (read `e_lfanew` signature `NE`) and say it cannot run (small).
4. F7 locale for Japanese installers; F8 `.rar`/SFX unpacking with cp932 names (medium).
5. F9 honest protection note (small).

## Checked and fine
- **[tested]** Proxy `version/winmm/d3d9/dsound/winhttp/…` DLLs load from the game folder with no override (F4).
- **[tested]** Inno Setup 6.4.3 and NSIS silent installs; uninstall key written.
- **[tested]** `msiexec /i … /qn` of a tiny `wixl` MSI installs (custom actions and Japanese directory names not judged: the test package's folder name came out wrong, cause not examined).
- **[source]** 2 GB cap on `GetDiskFreeSpace` (F7).

## Open questions
- Which of the owner's games actually ship `dinput8.dll`/`xinput1_3.dll` patches?
- InstallShield 5/6/7, Wise, Setup Factory and MSI custom actions need real free samples; a Japanese InstallShield trial would settle F7.
- Does the F5/F6 install of mono/gecko work on the phone (WoWBox64/FEX)? Not testable here.
- Wine version-check installers ("needs Windows XP/7"): default is Windows 10; the catalogue has `winXP`/`win7` components; no failing sample found or tried.
