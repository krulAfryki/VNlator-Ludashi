# Trial: ちいさな彼女の小夜曲 (feng, KiriKiri 2 + krmovie.dll), lab run 2026-12-18

Prefix: `krkr1` (`/opt/vnlab/var/prefixes/krkr1`), Wine 11.9 + our patch set (lab install), `--locale ja`, desktop 1280x960.
Game folder: `drive_c/game/chiikano/` (renamed from the Japanese folder name; exe renamed `game.exe`).
Trial source: https://feng11.nyanta.jp/chiikano_trial.zip (752 MB), unpacked with `unzip -O cp932`, zip deleted.

## Answers
- **Engine starts: YES** (after one fix, below). Title screen, START/LOAD/System menus, story scenes run.
- **Text: YES.** Japanese dialogue, names and menus render correctly (no boxes or mojibake) in the title and story screenshots.
- **Images: YES.** Title art, backgrounds, character sprites and CGs correct.
- **Movie: NOT VERIFIED.** `krmovie.dll` loads from `plugin\`, but no movie was seen in ~10 minutes of play (text skipped with Ctrl). The trial's movie scene was not reached. Next step: find the movie trigger (extras/gallery, or the scene after the first story section).
- **Audio: not checked** (headless PulseAudio null sink; no audible check).

## Bug found and worked around (lab, not Wine)
**Symptom:** the game shows the dialog `プラグイン C:\game\chiikano\plugin\??????...@?????.tpm を読み込めません` (cannot load plugin) right after the title, then quits when OK is pressed.

**Cause:** the file name of the Japanese plugin `ちいさな彼女の小夜曲　体験版.tpm` was stored on the Linux disk as raw CP932 bytes, not UTF-8. `unzip -O cp932` in this shell wrote the names without re-encoding. Wine converts Unix names to UTF-8, so the directory listing returned `U+FFFD` for those bytes, `FindFirstFile` returned the mangled name, and the `.tpm` could never be opened. The game's own error box then printed the mangled name. Evidence: `/opt/vnlab/var/results/krkr1-20261218-214046/wine.log` (lines with `\fffd` in `append_entry` and `NtQueryAttributesFile ... not found (c0000033)`), dialog screenshot `/opt/vnlab/var/results/krkr1-20261218-213947/shots/t0012-dlg.png`.

**Fix (lab only):** re-encoded the non-UTF-8 names to UTF-8 (python, in place) and renamed the folder/exe to ASCII. After that the plugin loads (`Loaded ... ちいさな彼女の小夜曲　体験版.tpm`, then `PackinOne`, `KAGParserEx`, `motionplayer`, `windowEx`, `wuvorbis`, `win32dialog`, `extrans`, `psbfile`, `krmovie`, ...).

**Phone-side question (not verified):** if the app's own zip import or extraction writes entry names with the wrong charset, the same break happens on device. Check how the app unpacks zips (Java `ZipInputStream` defaults to UTF-8, so a CP932 zip without the UTF-8 flag would get garbled names). Worth a unit test with a CP932 zip.

## Checks
| Check | Result | Evidence |
|---|---|---|
| Window appears | yes (1280x960 desktop; game draws 1280x720 letterboxed in black) | `shots/t0027.png` (run 214132) |
| Title screen | yes, correct art and Japanese menu text | run 214132 `t0027.png`, `t0073.png` |
| Click START | yes (click at 158,790 on the menu button; clicks at the centre do nothing on the title) | run 214323 `t0017-start.png` |
| Story text | yes, advances on click; Japanese correct | run 214323 `t0030.png`, `t0055.png`; run 214958 `t0287.png`, `t0310.png` |
| Story CG / sprites | yes | run 214541 `t0166-b.png`, `t0234-c.png` |
| Movie | not reached | none |
| Crash / exit | no crash markers; exit only after the plugin dialog's OK | `summary.txt` runs 213912 (exit code 0 after 18 s, plugin error) |
| err: lines | only `ZwLoadDriver winebth c00000e5` (no Bluetooth in the lab; harmless) | all runs |
| fixme: | `NtQuerySystemInformation SYSTEM_PERFORMANCE_INFORMATION` (harmless), `WNetGetUniversalNameA stub` for `savedata` (the game's save path, saves go to the local folder) | run 213912 `wine.log` |
| krmovie.dll | loads from `plugin\`, `alloc_module disabling no-exec` (normal for plugins) | run 214541 `wine.log` line 321-323 |
| Plugin symbol warnings | `LdrGetProcedureAddress ... not found` for KAG optional exports (`GetPicture`, `GetFile`, `CreateWaveUnpacker`, ...) on every plugin: normal probing | run 214541 `wine.log` (74 such lines) |
| Exceptions | the `+seh` trace of the failed run shows many `EXCEPTION_*` (`0xeefface` C++ throw, `0x6ba` RPC) inside the game and `RtlUnwindEx` chains; the game kept running, so these are probably the game's own handling | run 213947 `wine.log` (not analysed further) |

## Logs and runs (all under /opt/vnlab/var/results/)
- `krkr1-20261218-213912`: first run, plugin dialog (before the file-name fix).
- `krkr1-20261218-213947`: `+loaddll,+module,warn+module,+seh`, plugin dialog still up.
- `krkr1-20261218-214046`: `+file,+nls` trace that shows the `\fffd` name.
- `krkr1-20261218-214132`, `-214323`, `-214541`, `-214958`: after the fix, title and story (`-214541` and `-214958` with `+loaddll,warn+module`).

## Issues ranked by severity
1. **(High, if it applies on device) Non-UTF-8 file names in a zip break a KiriKiri game's plugin load.** Confirmed in the lab from bad file names; the app's unzip path is not checked yet.
2. **(Medium, not verified) Movie path not reached.** `krmovie.dll` loads, so the rest of the krmovie path (`tools/vnprobe/engines/kirikiri.md`) is untested on this title.
3. **(Low) Harmless noise:** winebth service failure, SYSTEM_PERFORMANCE_INFORMATION fixme, WNetGetUniversalNameA stub, plugin symbol probes.

## Not done / could not verify
- Movie playback and audio (no trigger reached in the time budget; no audible check).
- The scripted input is coordinate-based (menus at fixed positions); a longer or manual session would be needed to reach extras and the movie.
- No `--winedebug +quartz` run: the movie was never reached, so the 2nd-stage debug was not needed.
