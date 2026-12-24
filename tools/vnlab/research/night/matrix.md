# matrix: which Windows functions real VN engines use, and which of them Wine does not fully do

2026-12-24. Wine 11.9 + our patches.

## Result
**No missing or stubbed function was found that stops a VN.** The DLL exports that 27 engines reference are almost all there; the stubbed ones are mostly
touch, gesture, ETW, DWM, Winsock service and "Transacted" calls that a game can live without. What is left is in COM methods (media and DirectMusic) and in
a few places upstream Wine has changed since 11.9. No patch was made here: nothing had evidence strong enough for a change.

## What was compared
- [tested] exe/dll files of 60 trial/free packages (625 PE files after removing Microsoft redistributables, 27 engines), pulled from the zips with HTTP range
  reads; installers unpacked and deleted. Nothing was executed for this step.
- [source] Import tables, delay imports, `GetProcAddress` name strings, COM GUIDs, checked against Wine's spec files, function bodies, vtables and the lab
  prefix's registry. Full table: `matrix/ranking.md`.
- [tested] Run in the lab with `WINEDEBUG=err+all,fixme+all`, ja locale, about 60 s each, a few clicks: Malie (Tenmon), C,system, KiriKiri, minori (BSF),
  Artemis, YU-RIS, AliceSoft System4, EntisGLS, ExHibit reach title or story. Softpal (Chinkamo) shows its window-mode dialog. QLIE stops at its own
  "screen is below 1024x768" question (known). Anebu (SystemC) says it must be installed first. SiglusEngine.exe started directly showed no window
  (not looked into; `Start.exe` is the normal way). FVP download timed out.

## Limits
- "References" is not "calls": static libraries pull in names and GUIDs. Binaries with more than 200 known GUIDs are not counted for COM.
- Packed exes hide their imports. No installers, movies or settings dialogs were exercised in the runs. 64-bit-only exports are false "missing" entries.
- A function that returns a wrong result without a FIXME is invisible to this method.

## Seen at run time
| Line | Engines | Judgement |
|---|---|---|
| `WINNLSEnableIME` stub, returns TRUE | KiriKiri, QLIE, Malie, minori | harmless (no Windows IME) |
| `HtmlHelpW` HH_INITIALIZE / PRETRANSLATEMESSAGE | minori | harmless (help viewer) |
| `Direct3DShaderValidatorCreate9` stub | Malie | harmless |
| `EnableEUDC` stub, `CreateDCW no driver for L""` | ExHibit | game runs; not checked against Windows |
| `WNetGetUniversalNameA` FIXME | KiriKiri | returns ERROR_NOT_CONNECTED for a local drive, correct |

## For the other owners (ideas, none proven to break a game)
- media: `IVMRWindowlessControl(9)` has many E_NOTIMPL methods (Artemis, Softpal, SystemC reference the IIDs); `ISampleGrabber::GetCurrentSample`
  (5 engines); upstream since 11.9 makes VMR7/VMR9/Video Renderer show the window on `Run()` (2feb9b27, 0615d2fb, 9cf12c83) and has amstream `Render` fixes.
- audio: upstream implements `IDirectMusicPerformance::IsPlaying` (23d161d8) and part of `StopEx` (bb693b93), wave-track stop fixes (5828347c, 134bd0c1).
  `IDirectMusicPerformance8` still has 15 stub methods (Malie, ONScripter, SystemC, minori).
- text2d: upstream gdiplus has a font-family lookup fix after font substitution (e6e9d7627c, affects replaced MS fonts) and vertical text in
  `GdipDrawString`/`MeasureString` (a744bc15f, 8001d73db).
- base: upstream `CharPrevExA` fix (6ae20dbd) is **not** needed: 11.9 does not have the regression it repairs (checked in the source).

## To run it again
`matrix/rzip.py` -> `fetch_all.py` -> `extract.py` -> `classify.py` -> `comrel.py` -> `rank.py`; `fx.py` summarises a Wine log. Paths point to
`/opt/labns/out/matrix`; extract/classify need `pefile` and a built Wine tree. Binaries stay in `/opt/labns/out/matrix/bin` (not in git).

## Owner: nothing to check on the phone from this work
QLIE games need a screen of at least 1024x768 (the app already offers a larger one).
