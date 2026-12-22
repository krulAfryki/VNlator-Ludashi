# Free, doujin and indie VN engines (NW.js, TyranoScript, Ren'Py, Wolf RPG and others)

2026-12-22. Method: Linux lab (Wine 11.9 + our patches, Xvfb, llvmpipe, x86; no phone, no Box64/FEX, no DXVK, no X++), web search, repo source.

## Summary
(work in progress)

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
