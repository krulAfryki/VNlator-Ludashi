# com: installers, launchers, shell/COM/script layer (2026-12-24)

Lab (WineHQ 11.9 + our patches, x86, no phone). Labels: [tested] ran it, [source] read it, [guess].

## Result in short
Installers work. Two real problems were found and fixed; a few small gaps are left.

## Fixed
1. **`for /f` in batch files garbled Japanese text** (`wine-patches/cmd/0001`, `cmd.exe` added to MODULES). [tested]
   `for /f` over a file or over a command (`dir /b`, `reg query`, `type`) widened every byte, so cp932 and UTF-8 text came
   out as garbage. Affects `.bat` launchers and patch installers that read a Japanese file name or install path. Before:
   4 of 4 lines garbled; after: 4 of 4 right (`tools/vnlab/repro/cmd-forf.sh`). Wine cmd tests: same 4 failures with and
   without the patch (2740 tests), directory 0 failures. **32-bit cmd only** (the build script makes `.exe` modules for i386
   only): a `.bat` started by a 32-bit installer uses it, a `.bat` started from the app/explorer uses the 64-bit cmd and is
   still unfixed. An arm64ec cmd.exe would close that.
2. **Japanese self-extractors ran under code page 1252** (app: `JapaneseGame.kt`, one line in `XServerDisplayActivity`). [tested]
   The extracted folder got a garbage name (`wˆ—ƒ}ƒ}...`), so the game in it could not start. Causes: the SFX stub has no
   language (Lhaplus), or it has Japanese and English dialogs in equal number (LZH/zip SFX of several makers). Now also
   Japanese: an exe carrying a zip whose names are Shift-JIS kana; an exe with exactly half Japanese, half English text
   resources and no `steam_api` next to it. New test `GameStartTest.japaneseSelfExtractors`; run here with a plain Kotlin
   compiler (not Gradle). On real files: 4 of 4 self-extractors detected, Inno and InstallShield multi-language not.

## Installer matrix [tested, ja locale]
| What | Result |
|---|---|
| Inno Setup 2.0.19, 4.2.7, 5.5.8 (dialogs), 6.x | start, correct text (also Japanese) |
| InstallShield 10.5 InstallScript (Nitroplus patch, Japanese) | wizard runs, correct text, correct "game not installed" box |
| Lhaplus / LZH / zip self-extractors (Raid, Frontwing) | dialogs right, extraction works |
| MSI with Japanese folder, file, shortcut and registry names (built here), quiet install | all names right, shortcut and uninstall key written |
| MSI VBScript and JScript custom actions with Japanese properties | run |
| Batch idioms (chcp, `%~dp0` with Japanese/parentheses, xcopy, copy, start, reg add, set /a, mklink, certutil, wmic) | work, except `for /f` (fixed) |

Earlier: Inno 6 and NSIS silent install, `.msi` (`research/swarm/09`). Not tested: Wise, Setup Factory, InstallShield 5-9
full game installers, CD installers that run DXSETUP.

## Shell, registry, folders
- All CSIDLs and known folders that matter exist, also under ja (Saved Games, LocalLow, Documents). [tested]
- Small difference: `SHGetPathFromIDList(CSIDL_PERSONAL)` ends in a backslash (upstream `ad7a877d` fixes it). Harmless in
  nearly all programs; not taken, it would add shell32 to the patch set.
- The phone's prefix has `.txt`, `.htm`, `.pdf`, `.chm` associations (checked in the runtime's prefixPack). **The lab prefix
  does not** (ShellExecute of a .txt returns 31 there): do not report that as a phone bug.
- Registry values games check (DirectX 4.09, WMP 12, IE 9.11, .NET 4 key) are present in the phone prefix. [source]

## Left, with reasons
- **A VN's "manual" button with a .pdf or local .html does nothing on the phone** [source, not run on a device]: winebrowser
  hands `file:///...` to the app and `WineRequestHandler` takes only http(s). Idea: open local .pdf/.txt through a
  FileProvider and `ACTION_VIEW`. Not done: cannot be built or checked here.
- `.chm` manuals and HTML launchers need Wine Gecko, .NET launchers need Wine Mono (the app already offers both).
- `WScript.Shell.SpecialFolders` knows only Desktop, AllUsersDesktop, AllUsersPrograms; `MyDocuments`, `StartMenu`,
  `AppData`... raise an error (`wshom.ocx/shell.c`). `CreateObject("MSXML2.XMLHTTP")` fails in cscript (no
  `IServiceProvider` on the script site). Rare in VNs; not fixed.
- Upstream after 11.9 (msi, ole32, combase, oleaut32, shell32, setupapi, cmd): mostly robustness; nothing seen that a VN
  installer or launcher is known to hit.

## Owner: check on the phone
1. Run a Japanese self-extracting trial (`.exe`) from the File Manager: the log should say `[locale] Japanese program` and the
   new folder should have a readable Japanese name.
2. If a `.bat` launcher misbehaves with Japanese names, say whether it was started by hand (64-bit cmd, not patched).
