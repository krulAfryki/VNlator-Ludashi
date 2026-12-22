# Free, doujin and indie VN engines (NW.js, TyranoScript, Ren'Py, Wolf RPG and others)

2026-12-22. Method: Linux lab (Wine 11.9 + our patches, Xvfb, llvmpipe, x86; no phone, no Box64/FEX, no DXVK, no X++), web search, repo source.

## Summary
1. NW.js games on Chromium 112+ quit about 10 s after a video starts. `--disable-features=HardwareMediaKeyHandling,MediaSessionService` stops it [tested].
2. New Chromium also needs `--use-angle=d3d9` (GPU process crashes, WebGL blank); Electron 38 needs `--no-sandbox --use-angle=d3d9` or shows a white window [tested].
3. NW.js 0.29.4 (RPG Maker MV era) and 0.60 run with no switches [tested].
4. Ren'Py 8.3.7, 7.8.7 and 6.99 work: text advance and movies [tested]. Corrects the note in 04-trial-results.
5. Wolf RPG Editor 3.739 sample works; Return advances, a left click did not [tested].
6. Godot 4 may need `--rendering-driver opengl3` if Vulkan fails; HSP works [tested].
7. Stock NW.js cannot decode H.264/AAC although `canPlayType` says it can [tested]; not a Wine fix.

## Findings
### NW.js 0.29.4 (32-bit, the RPG Maker MV generation) runs on Wine 11.9 with no switches [tested]
- `nw.exe --enable-logging=stderr C:\probe`: window, DOM, Japanese text, WebGL (ANGLE on Direct3D11), webm video, ogg decode, WebAudio, click and key all work.
- H.264 video and AAC audio fail (`DEMUXER_ERROR_NO_SUPPORTED_STREAMS`, `decode a.m4a FAIL`) although `canPlayType` says "probably". This is the stock NW.js build (no proprietary codecs), not Wine. [guess] same on real Windows.
- Says nothing about the GPU path on the phone (DXVK/Turnip), Box64 JIT or FEX.

### New NW.js games quit when a video plays: found, and fixed by one switch [tested]
- Breaks: NW.js games with Chromium 112 or newer that play audio/video of 5 s or more (opening movie, and probably long music [guess]). The window vanishes about 10 s after start, exit code 0 or 5.
- Narrowed with four one-element pages on NW.js 0.75.0: only the page with a `<video>` (VP8 webm, 6 s) quits. A looping 2 s `<audio>`, a WebGL canvas and an empty page stay up.
- Log at that time: `err:combase:RoGetActivationFactory Failed to find library for L"Windows.Storage.Streams.InMemoryRandomAccessStream"`. That line is absent in the run with the switch. [guess] Chromium's Windows media-controls support needs this WinRT class, which Wine 11.9 does not have.
- Fix: `--disable-features=HardwareMediaKeyHandling,MediaSessionService` (each of the two alone also works). 0.103.1 then stays up for the whole 45 s run with the video playing.
- Second, separate problem on 0.75+: with the default ANGLE (D3D11) the GPU process crashes 2-3 times (`skia_output_device_gl.cc: Couldn't create surface`) and the WebGL canvas ends up blank. `--use-angle=d3d9` gives no GPU crash and a working WebGL canvas (screenshot checked, 0.103.1).
- Recommended for NW.js games: `--disable-features=HardwareMediaKeyHandling,MediaSessionService --use-angle=d3d9`. Also tested harmless on 0.29.4 ia32 (stays up, WebGL on D3D9Ex).
- Where: per-shortcut "Execution arguments" works today. Better: when `VnEngine` says `nwjs` (or `rpgmaker`/`tyrano` with `nw.dll`), append these when the user has set none. About 15 lines at `XServerDisplayActivity.java:3883`; low risk. This needs the owner's decision, because today detection never changes anything.
- Not tested: Electron, DXVK's d3d9 (the lab uses wined3d), FEX/Box64. A real Wine fix would be that WinRT class; we cannot ship it for x64 games today (only i386 PE DLLs are built).
- Owner check: a game that closes by itself shortly after start: add the arguments and compare.

| NW.js | Chromium | Default switches, probe page with video |
|---|---|---|
| 0.29.4 ia32 | 65 | stays up, WebGL works |
| 0.60.0 x64 | 97 | stays up, WebGL works |
| 0.68.1 x64 | 105 | stays up, `webgl: NONE`, 3 GPU FATALs |
| 0.72.0 x64 | ? | one run: no window, no page output; not repeated |
| 0.75.0 x64 | 112 | quits after 11 s (first version seen quitting) |
| 0.85.0 x64 | 122 | main process exits with code 5 |
| 0.103.1 x64 | 140 | quits after 13-23 s |

- Other switches that did not stop the exit: `--in-process-gpu` (adds a FATAL and removes WebGL), `--disable-gpu`, `--no-sandbox`, `--disable-direct-composition`, `--use-angle=gl`, `--use-angle=d3d9` alone, `--disable-accelerated-video-decode`.

### Electron 38 (ia32, Chromium 140): white window without `--no-sandbox` [tested]
- Small app (`BrowserWindow.loadFile`). Default: white window, GPU process exits 3 times with `0x80000003`.
- `--no-sandbox`: the page loads, `webgl: NONE`, GPU still crashes 3 times.
- `--no-sandbox --use-angle=d3d9`: everything works: WebGL, webm, **H.264 mp4 and AAC** (Electron includes these codecs), ogg, Japanese text. No GPU crash. The media-keys switch is not needed (video kept playing).
- Recommended for Electron games (`resources/app.asar`): `--no-sandbox --use-angle=d3d9`. `--no-sandbox` removes Chromium's own protection; acceptable for a local offline game, so say so in the advice.

### Ren'Py 8.3.7 works fully, including text advance [tested] (corrects 04-trial-results)
- `renpy.exe the_question` from the SDK folder: menu, START, then clicks, space and Return all advance the dialogue through a scene change. The earlier "cannot advance" result did not reproduce.
- Renderer `gl2` (llvmpipe) by default; `RENPY_RENDERER=angle2` also starts and runs (ANGLE on Direct3D11, wined3d here).
- `renpy.movie_cutscene`: VP8/Vorbis webm plays. An H.264/AAC mp4 showed nothing (black). [guess] Ren'Py ships no H.264 decoder, so the same happens on Windows.
- CJK text with the SDK's default font is boxes; that is the game's font choice (DejaVuSans), not Wine.

### Ren'Py 7.8.7 and 6.99.14.3 [tested]
- 7.8.7: The Question: menu, Start, click, space and Return all advance. `gl2` renderer.
- 7.8.7 and 6.99.14.3: `movie_cutscene` plays webm (VP8), ogv (Theora) and MPEG-1 one after another; clicks advance. No fix needed.
- Not tested: a Japanese Ren'Py 7/6 game (Python 2 and a non-ASCII install path).

### Wolf RPG Editor 3.739 sample game [tested]
- `Game.exe` (ja and en locale): title, map, Japanese dialogue with ruby, windowed. Return advances.
- A left click in the middle of the window did not advance the text. Not known whether the game, its settings, or Wine causes this.
- Only `err:` seen of note: no MIDI synth (lab only), one `dmsynth` underrun.
- Owner check: does tapping advance text in a Wolf game, or only the Enter key?

### HSP 3.7 runtime demo (`hsp3demo.exe`, ja locale) [tested]
- Menu with Japanese text, mouse click opens the demo, slides advance by click. No error. Movie and audio not judged.

### Godot 3.6 and 4.3 (win32 editor running a small project) [tested]
- 3.6 (GLES3): window, click and key work. Japanese is missing because Godot 3's built-in font has no CJK glyphs; games bundle their own font [guess].
- 4.3 default start fails here: no Vulkan surface, then `D3D12CreateDevice failed`. The lab has no Vulkan, so this says nothing about the phone. `--rendering-driver opengl3` starts, shows Japanese and takes click and key. That argument is the thing to try if a Godot 4 game fails on the phone.
- Theora video did not appear in either; my test script may be wrong. Not judged.

### RPG Maker 2000/2003/XP/VX/VX Ace: not run
- The RTPs are free and official [reported] (https://www.rpgmakerweb.com/download/additional/run-time-packages): `assets.rpgmakerweb.com/` `rpg2000_rtp_installer.exe`, `rpg2003_rtp_installer.zip`, `xp_rtp104e.exe`, `vx_rtp102e.zip`, `RPGVXAce_RTP.zip`.
- I found no direct official download of a free game or trial editor (VX Ace Lite is listed on Steam; the old free-programs page answered 403). An RTP without a game tests little, so none was run.
- [source] 05-dll-audit and `MissingRuntime.kt` do not cover RTPs: an XP/VX game that needs one has to have it installed by hand.

### Not run
- LiveMaker, Light.vn, Visual Novel Maker, GameMaker, Java/NVList, Shiina Rio, System-NNN: no time.
- Flash standalone projector and Director projector: not downloaded. From general knowledge, Adobe ended Flash in 2020 and no longer offers the projector, and Director is discontinued; I did not check for an official source [guess].

### TyranoScript V6 sample (tyranoscript_v603b) [tested, inconclusive]
- The download has no runtime or `package.json`; I ran it on NW.js 0.29.4 with a minimal `package.json`.
- With Node enabled it stays on "Loading TyranoScript": `HowlerGlobal is not defined`, `Cannot read property 'ipcRenderer' of undefined`. That is an engine/runtime mismatch in my setup [guess], not a Wine gap.
- With `"nodejs": false` the title screen (Japanese) renders, the Start button works and the scene background loads. The script reaches the first `[p]`, but no text is visible, with or without `--disable-gpu`.
- A real TyranoBuilder game ships its own runtime, so test one of those before drawing conclusions.

### Engine detection and arguments (core/VnEngine.kt) [source] + [guess]
- [source] `VnEngine.kt:40-49` already knows Ren'Py, RPG Maker, TyranoScript, NW.js/Electron, Wolf. It only shows hints and never changes settings; keep it so.
- `nwjs`: the two switches from the first finding. `resources/app.asar` (Electron, today also `nwjs`): `--no-sandbox --use-angle=d3d9`; split the id into `electron` for this. Do not add `--in-process-gpu`, often recommended online.
- A `renpy` hint is only useful for black screens: set environment variable `RENPY_RENDERER=angle2` (it runs in the lab) or `gl2`.
- Missing markers, from general knowledge, not verified here: GameMaker `data.win`; Godot `<exe name>.pck`; Director `.dxr`/`.cxt`/`.dir`; Java `.jar`; HSP `.ax`/`data.dpm`. Add only with a hint worth showing.

### Is the Windows build the right choice? [guess]
- NW.js and Ren'Py games are data plus a runtime. Android-native players (for example JoiPlay) avoid x86 emulation; under Box64/FEX a Chromium game also runs a JIT inside a JIT, so expect high memory and CPU use.
- Still worth supporting: games with Windows-only plugins (Greenworks, native modules).

## Checked and fine
- NW.js 0.29.4: window, Japanese text, WebGL (ANGLE/D3D11), webm, ogg, WebAudio, click, key [tested].
- Ren'Py 8.3.7: `renpy.exe the_question` and a small project with `movie_cutscene` webm; boxes for Japanese with the SDK default font are a font choice of the project [tested].
- Wolf RPG: locale does not matter for this sample [tested].

## Open questions
- Do any of these results hold with DXVK, X++, FEX/Box64 on the phone? Nothing here was run on a phone.
- Winlator-specific user reports for NW.js/TyranoScript: one web search found none. General Wine reports suggest `--in-process-gpu` [reported] (https://rayriffy.com/garden/nwjs-crossover-macos/), and a Wine 11 Chromium blank-window report exists [reported] (https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/thread/UDZKZTMP5WYISOAUDGEOMFOSU7X73JND).
- Untested engines are listed under "Not run".
