# Free, doujin and indie VN engines (NW.js, TyranoScript, Ren'Py, Wolf RPG and others)

2026-12-22. Method: Linux lab (Wine 11.9 + our patches, Xvfb, llvmpipe, x86; no phone, no Box64/FEX, no DXVK, no X++), web search, repo source.

## Summary
1. NW.js 0.29.4 (32-bit, RPG Maker MV era) starts and renders with **no switches** on Wine 11.9 [tested]. No default NW.js arguments are justified.
2. NW.js 0.103.1 (x64, Chromium 140) starts, draws, then quits by itself within 10-25 s. None of five switch sets fixed it [tested]. New NW.js games may be broken on Wine 11.9; this is the most important open item.
3. Ren'Py 8.3.7 works: menu, text advance, webm movie, `gl2` and `angle2` [tested]. This corrects the "text does not advance" note in 04-trial-results.
4. Wolf RPG Editor 3.739 sample runs with correct Japanese text in `ja` and `en` locale; Return advances, a left click did not [tested].
5. Stock NW.js cannot decode H.264/AAC although `canPlayType` says it can [tested]. Games that rely on it need their own `ffmpeg.dll`; not a Wine fix.
6. TyranoScript V6 sample: title and first scene draw, but no message text appeared on NW.js 0.29.4; cause not separated from my test setup [tested, inconclusive].

## Findings
### NW.js 0.29.4 (32-bit, the RPG Maker MV generation) runs on Wine 11.9 with no switches [tested]
- `nw.exe --enable-logging=stderr C:\probe`: window, DOM, Japanese text, WebGL (ANGLE on Direct3D11), webm video, ogg decode, WebAudio, click and key all work.
- H.264 video and AAC audio fail (`DEMUXER_ERROR_NO_SUPPORTED_STREAMS`, `decode a.m4a FAIL`) although `canPlayType` says "probably". This is the stock NW.js build (no proprietary codecs), not Wine. [guess] same on real Windows.
- Says nothing about the GPU path on the phone (DXVK/Turnip), Box64 JIT or FEX.

### NW.js 0.103.1 (x64, Chromium 140) does not stay running on Wine 11.9 [tested], cause not found
- Same probe. The page loads and draws, then every process is gone 10-25 s after start (exit code 0 or 5).
- Default flags: GPU process dies repeatedly (`DCompositionCreateDevice3 failed: Not implemented`, `Couldn't create surface`, `GPU process exited unexpectedly`), WebGL falls back or is missing.
- `--in-process-gpu`: browser process hits `FATAL ... skia_output_surface_impl.cc:1272`, `webgl: NONE`. Worse.
- `--disable-gpu`, `--no-sandbox --disable-gpu`, `--disable-direct-composition`: still exits. With `--disable-gpu` WebGL is SwiftShader and there is no FATAL or GPU crash, so the GPU is not the only reason.
- `+seh,+process` trace: no unhandled exception. The reason for the exit is unknown.

### Ren'Py 8.3.7 works fully, including text advance [tested] (corrects 04-trial-results)
- `renpy.exe the_question` from the SDK folder: menu, START, then clicks, space and Return all advance the dialogue through a scene change. The earlier "cannot advance" result did not reproduce.
- Renderer `gl2` (llvmpipe) by default; `RENPY_RENDERER=angle2` also starts and runs (ANGLE on Direct3D11, wined3d here).
- `renpy.movie_cutscene`: VP8/Vorbis webm plays. An H.264/AAC mp4 showed nothing (black). [guess] Ren'Py ships no H.264 decoder, so the same happens on Windows.
- CJK text with the SDK's default font is boxes; that is the game's font choice (DejaVuSans), not Wine.

### Wolf RPG Editor 3.739 sample game [tested]
- `Game.exe` (ja and en locale): title, map, Japanese dialogue with ruby, windowed. Return advances.
- A left click in the middle of the window did not advance the text. Not known whether the game, its settings, or Wine causes this.
- Only `err:` seen of note: no MIDI synth (lab only), one `dmsynth` underrun.
- Owner check: does tapping advance text in a Wolf game, or only the Enter key?

### TyranoScript V6 sample (tyranoscript_v603b) [tested, inconclusive]
- The download has no runtime or `package.json`; I ran it on NW.js 0.29.4 with a minimal `package.json`.
- With Node enabled it stays on "Loading TyranoScript": `HowlerGlobal is not defined`, `Cannot read property 'ipcRenderer' of undefined`. That is an engine/runtime mismatch in my setup [guess], not a Wine gap.
- With `"nodejs": false` the title screen (Japanese) renders, the Start button works and the scene background loads. The script reaches the first `[p]`, but no text is visible, with or without `--disable-gpu`.
- A real TyranoBuilder game ships its own runtime, so test one of those before drawing conclusions.

### Engine detection and arguments (core/VnEngine.kt) [source] + [guess]
- [source] `VnEngine.kt:40-49` already knows Ren'Py, RPG Maker, TyranoScript, NW.js/Electron, Wolf. It only shows hints and never changes settings; keep it so.
- **No default execArgs.** `--in-process-gpu`, often recommended online, made NW.js 0.103 fail with a FATAL error here and removed WebGL.
- Small addition (~10 lines + 3 string files, low risk): a `nwjs` hint such as "If the window stays black or closes, try `--disable-gpu` in Execution arguments; new versions may not run yet". `--disable-gpu` gave software WebGL with no GPU crash in the lab.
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
- Why does NW.js 0.103.1 quit? Next steps: bisect NW.js versions (0.64, 0.72, 0.86, 0.103) to find where it starts, and compare with an Electron build of the same Chromium.
- Do any of these results hold with DXVK, X++, FEX/Box64 on the phone? Nothing here was run on a phone.
- Winlator-specific user reports for NW.js/TyranoScript: one web search found none. General Wine reports suggest `--in-process-gpu` [reported] (https://rayriffy.com/garden/nwjs-crossover-macos/), and a Wine 11 Chromium blank-window report exists [reported] (https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/thread/UDZKZTMP5WYISOAUDGEOMFOSU7X73JND).
- Not tested at all (time and disk): Ren'Py 6/7, Electron, Light.vn, Visual Novel Maker, LiveMaker, RPG Maker 2000/2003/XP/VX/Ace (RTP, RGSS), GameMaker, Flash/AIR, Java/NVList, Director, HSP, Shiina Rio, System-NNN, Godot.
