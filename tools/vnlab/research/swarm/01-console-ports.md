# Console-VN PC ports on our stack (Wine 11.9): what to expect

2026-12-22. Method: ProtonDB report dump (bdefore/protondb-data `reports_nov1_2026`, filtered to about 45 VN app ids),
umu-protonfixes, Proton's `proton` script, web pages, Wine 11.9 source, lab tests with own test programs.
No game was downloaded or run. Nothing was tested on the phone. ProtonDB reports are about x86 Steam Deck/desktop, not Android.

## Summary
1. Most "video does not play" reports for these ports come from Proton not shipping WMV/H.264 decoders. They do not transfer to us.
2. Proxy DLLs in the game folder load with no WINEDLLOVERRIDES in plain Wine [tested], **but the CoZ patches for MAGES games use
   `dinput8.dll`, and our app forces `dinput8` to builtin, so on the phone they are ignored** (see `09-launchers-installers.md` F3) [source].
3. MAGES games: several reports say they run too fast above 60 fps; cap to 60. [reported]
4. ANONYMOUS;CODE: voices missing with the builtin XAudio 2.9 on Proton; the official redistributable in the game folder helps. [reported]
5. WITCH ON THE HOLY NIGHT is the riskiest title: Proton-only heap hack, videos/text glitches with DXVK. [reported]
6. No new Wine bug was found or proven here, and no patch is proposed. The fixes are advice text and one optional component.

## Findings

### F1. Proxy DLLs from fan patches: no override needed in plain Wine, but `dinput8` is blocked by our app
- **Correction (review):** the lab prefix lacks the app's registry tweak. `WineUtils.applySystemTweaks` sets `dinput`, `dinput8` and
  `xinput*` to `builtin,native`, so the CoZ patches (`dinput8.dll`) do nothing on the phone until file 09's fix F3 is made. Until then:
  shortcut environment variable `WINEDLLOVERRIDES=dinput8=n,b` [tested in file 09, lab]. The other names are not affected.
- [tested] Lab, i386 test exe with fake `winmm/version/dinput8/dsound/d3d9/dxgi/xinput1_3/d3dcompiler_47/xaudio2_9.dll` beside it,
  `run.sh` with no overrides: all 9 `LoadLibrary` calls and the static imports of winmm/version/dinput8 got the folder copy.
- ProtonDB users of SG/SG0 use `WINEDLLOVERRIDES=dinput8=n,b` for the CoZ/Russian patches [reported]; on our app it **is** needed
  (correction above). Caveat: DLLs that the app itself overrides (DXVK d3d9/dxgi, installed wincomponents) were not tested in the phone setup.
- [source] CoZ LanguageBarrier builds `dinput8-Release|Win32` (LanguageBarrier.vcxproj), so these MAGES exes are 32-bit although
  Steam lists a 64-bit OS as the requirement.
- Owner check: install the CoZ patch into a MAGES game, start it; the patched title/text shows without any env var.

### F2. MAGES./5pb. (Steins;Gate, 0, Chaos;Child, Chaos;Head Noah, Robotics;Notes, Anonymous;Code): frame rate and D3D
- Game speed: SG0 and Chaos;Head Noah reports: fullscreen/high refresh makes animations too fast; fix `DXVK_FRAME_RATE=60`
  [reported, ProtonDB 825630, 1961950]. Fix here: advice text, or the X++ FPS limiter at 60. Zero code risk.
- Robotics;Notes DaSH: crashes at start or scene changes, black boxes; WineD3D helps (DXVK issue 1318, 32-bit address space
  exhaustion, https://github.com/doitsujin/dxvk/issues/1318) [reported, 2020-2022; may be better with DXVK 2.7.1].
  R;N Elite and C;H Noah: a few "needs PROTON_USE_WINED3D=1" reports, many report no problem. Advice: if it crashes, try WineD3D.
- CoZ patches ask for VC++ 2015-2022 (MSVCP140_1) and DirectX end-user runtimes [reported, sonome.dareno.me/projects/ac-patch.html].
  [source] Wine 11.9 has builtin msvcp140/msvcp140_1, and our default `direct3d=1` component installs native d3dx9/d3dcompiler_43/47.
  Expected to work.
- Movies: classic Steins;Gate uses `.wmv` [reported]; we decode WMV. Verdict: **expected to work**.
- SG classic: some keyboards with several HID interfaces give a stuck Up arrow in the menu [reported]; Proton-side joystick
  detection, unknown here.
- Launcher: SG/SG0 start `boot.bat` -> `launcher.exe`; reports of crashes are Proton 5 specific [reported]. Unknown here.

### F3. ANONYMOUS;CODE: voices and videos
- Voices missing / cut out; users copy Microsoft's XAudio 2.9 redistributable (NuGet `Microsoft.XAudio2.Redist`) as
  `XAudio2_9.dll` [reported, ProtonDB 2291020 2023-2026; https://github.com/ValveSoftware/Proton/issues/7083].
  CoZ 1.0.1 notes say audio now works on Linux [reported], though later reports still use the DLL. Root cause unknown.
- [source] Our `xaudio` component holds only xaudio2_0..2_7, so it does not cover this. Builtin FAudio decodes xWMA through
  Media Foundation (`libs/faudio/Makefile.in` HAVE_WMADEC), so "no xWMA" is not the obvious reason.
- Videos: H.264+AAC, Media Foundation; on Proton blank because of two Wine gaps (1088-row buffer, missing
  MF_MT_MINIMUM_DISPLAY_APERTURE) [reported, issue 7083]. Both are fine in 11.9, see "Checked and fine". **Expected to work**;
  MF H.264 under FEX/Box64 with `winegstreamer` is untested.
- Fix here: advice "if voices are missing, put the XAudio2 redistributable DLL next to game.exe" (F1 shows it loads); or an
  optional component (small; check the redistribution terms first). Phone check: first voiced lines.

### F4. WITCH ON THE HOLY NIGHT (HuneX port, 64-bit, D3D11)
- [source] Proton's `proton` script adds `heapdelayfree` for app 2052410 (with a few other games): freed heap blocks are reused
  late, which hides a use-after-free. Wine 11.9 has the ring buffer (`dlls/ntdll/heap.c:888`) but no env switch; its
  GlobalFlag free-checking path also overwrites freed memory with a pattern (heap.c:474), so it is not equivalent.
- [reported] One 2026-04 report: endless error dialogs after chapter 1. Others play the whole game. Whether it happens with
  vanilla Wine or under FEX is unknown.
- [reported] With DXVK: already-read text flickers / minor artifacts, and some users see the videos skipped;
  `PROTON_USE_WINED3D=1` helps some (ProtonDB 2052410, 2025-2026). Reports disagree.
- Fix here: the heap hack would need an arm64ec `ntdll.dll` build, which our pipeline does not make: **not fixable here now**.
  Advice only: if text flickers or videos are skipped, try dxwrapper = WineD3D (D3D11 over Turnip/Zink is untested).
- Verdict: **unknown**. Good candidate for an owner test if they have it.

### F5. Zero Escape (Nonary Games, Zero Time Dilemma)
- ProtonDB: color-bar test videos and silent cutscenes on newer Proton; Proton 6.3 + LAV filters fixed them [reported], so the
  path is DirectShow with WMV. We have the decoders and our quartz patches. **Expected to work**; cutscene audio is the thing to check.
- Random crashes (ZTD, VLR) on newer Proton, Proton 4.11 better; in VLR switching the launcher from DirectX to OpenGL helped
  [reported]. Cause unknown.
- ZTD launcher often fails; users edit `Documents\...\config.json`, or skip it: run `ze2.exe` with args such as
  `render=0 window=2 width=1920 height=1080` [reported]. Our shortcut exec args can do this. umu-protonfixes 311240 disables
  `libglesv2` [source: gamefixes-steam/311240.py] (same as `WINEDLLOVERRIDES=libglesv2=d` if the launcher shows nothing).

### F6. Other ports: short verdicts
| Game / engine | What users report | On our stack |
|---|---|---|
| AI: The Somnium Files 1/2 (Unity, 64-bit D3D11) | videos only fail on old Proton; small launcher window; rare crashes also on Windows | expected to work; Unity MF video under FEX untested |
| Utawarerumono trilogy (64-bit D3D11) | Prelude: DXVK crash at title in 2022, later fine; 720p/30 fps cap is the game | expected to work |
| Danganronpa 1/2 (32-bit DX9) | run fine; DR2 needs d3dx11_42/43, d3dcompiler_43 | expected (in `direct3d` component) |
| Danganronpa V3 (64-bit D3D11) | many reports: opening movie freezes/crashes or green bar on Proton 10/11; old GE builds work | unknown (Proton media code differs); watch the first movie |
| planetarian HD (Luca System) | popup: font Consolas missing, pick another font in settings (2022) | likely same here (our Consolas replacement was removed by owner decision) |
| Summer Pockets / Siglus | MS Gothic required | covered by our font replacements; works on phone (docs/FINDINGS.md) |
| LOOPERS (64-bit D3D11), Little Busters EN (D3D11) | run; Little Busters fails with WineD3D ("DirectX11 initialization failed") | expected to work, keep DXVK |
| Root Double (DX9) | only the videos need GE on Proton | expected to work |
| Clannad / Rewrite+ (WMV movies) | codec-only video failures | expected to work (WMV) |
| Nekopara vol. 4 | Proton needs native quartz/wmp for OP/ED | likely works (other Nekopara works on phone); check OP |
| Ace Attorney / Apollo trilogies | mixed: cutscene stuck or startup crash on some Proton versions | unknown |
| CHAOS;CHILD | works; in-game text very small on 7-inch screen | expected; readability, not Wine |
| Famicom Detective Club, Tsukihime remake, Cartagra Rebirth | no PC Steam port found, or no reports (Cartagra) | unknown |

## Checked and fine
- [tested] 1920x1080 H.264 MP4 and WMV2 through `IMFSourceReader` (NV12 and RGB32 with video processing): correct size,
  stride, buffer length and last row; no green bar. (Lab, x86, host GStreamer.)
- [tested] H.264 decoder MFT, 1080p: after the stream change Wine reports FRAME_SIZE 1920x1088 with
  MINIMUM_DISPLAY_APERTURE 1920x1080, and the NV12 buffer is laid out for 1088 rows. This matches Wine's own
  `test_h264_decoder_alignment` in `mf/tests/transform.c`, so the Proton 7083 cause is gone.
  (An app that reads the size before the first stream change sees 1080; that is normal for this API.)
- [source] Our default `direct3d=1` covers the d3dcompiler_47 fix in umu-protonfixes (Project MIKHAIL 1557480) and the
  Robotics;Notes "d3dcompiler_47/_43" report.
- Senren*Banka protonfix `-vomstyle=layer` is for Proton audio stutter; our EVR path already works on the phone.

## Open questions
- Does WitH crash on vanilla Wine under FEX without delayed free? Needs the game.
- What exactly fails in ANONYMOUS;CODE voices (XAudio 2.9 format or behaviour)? A `+xaudio2` log from an owner copy would tell.
- Video formats of Danganronpa V3, WitH, AI Somnium were not established from a reliable source.
- Which player API the Nonary Games use (DirectShow is inferred from the LAV fix only).
- visualnovelwiki.org was not reachable (network policy), so its per-game codec page was not read.

## Proposed actions, ranked
1. Advice text (VnEngine) for MAGES games: cap 60 fps; if DaSH crashes, try WineD3D. (tiny)
2. Advice for missing voices in Anonymous;Code: XAudio2 redistributable beside the exe. (tiny)
3. Owner tests, if they own them: one MAGES game with CoZ patch, Nonary Games opening cutscene, WitH opening and first chapter.
