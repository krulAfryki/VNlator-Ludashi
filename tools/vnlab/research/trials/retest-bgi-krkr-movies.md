# Retest: BGI (Kudan no Folklore trial, prefix bgi1) and KiriKiri 2 (Chiisana Kanojo no Serenade trial, prefix krkr1)

Date: 2026-12-18. Lab Wine 11.9 + our patch set, `--locale ja`, default 1280x720 desktop. Input = new human-like click/key
(hover 0.3 s, hold 120-150 ms). Only lab result folders are cited; no repo files changed except this report.

## Verdicts

| Game | Input works | Title reached | Movie reached | Movie plays correctly |
|---|---|---|---|---|
| Kudan no Folklore (BGI) | **yes**, first try on START (the earlier 30 s ignored-input report did not repeat) | ~24 s (disclaimer ~8 s, fade, title) | **yes**: `logo.mpg` (5.9 s) plays after START; `op_movie.mpg` not reached | **unclear, probably not**: decoder and renderer run, but screens show pure black where the logo has content |
| Chiisana Kanojo no Serenade (KiriKiri 2) | **yes**, START click and text clicks first try | ~15 s (disclaimer ~10 s) | **yes, started**: `chiikano_op.wmv` (krmovie + VMR9 + WMV decode) runs ~96 s | **unclear, probably not**: 96 s of pure black, no frame content seen; could not extract the file to compare |

## Kudan no Folklore (BGI)

Setup as before: installed with `Setup.exe` into `C:\SukeraSparo\クダンノフォークロア体験版`, run `BGI.exe` from there.

- Run `bgi1-retest` (`/opt/vnlab/var/results/bgi1-retest/`): clicks at screen centre before/at the title did nothing (the centre is
  not a button). Title art clean at t0024 (`shots/t0024.png`). Title then static for ~200 s because the script never hit START.
- Run `bgi1-start` (`/opt/vnlab/var/results/bgi1-start/`): click on START (1100,338) at 28 s → after ~6 s the text box is up
  (`shots/t0044-t1.png`, Japanese text correct, `shots/t0124-t8.png`). Text advances on click. Input works. Screens 33-37 s are black
  (the movie, see below).
- Run `bgi1-movie` (`/opt/vnlab/var/results/bgi1-movie/`, `+quartz,+winegstreamer,warn+all`, shots `m1`-`m13` at 1-5 s spacing from 27 s):
  - wine.log: `FilterGraph2_RenderFile(L"")` with a custom `TEXTURERENDERER_BURIKO` filter (the game's own renderer), `MPEG-I Stream
    Splitter` → `MPEG Video Decoder` → renderer, `MPEG Audio Decoder` → `Default DirectSound Device`. `NewSegment stop 5.904` and
    `EndOfStream` on all pins = the 5.9 s movie finished normally. 145 video samples received, every `Receive()` returned `S_OK`.
    No `err:` lines from quartz/winegstreamer.
  - Extracted from `data02000.arc` to `/opt/vnlab/var/scratch-bgi-movies/logo.mpg` (MPEG-1 1280x720, 5.98 s, decodes fine). Its
    per-frame luma is black (Y 16) for the first ~0.6 s and last ~0.4 s, but 0.6-4.3 s has a bright glitch logo (`logo_2s.png`).
  - On screen, shots at 28, 30, 32, 34 s (≈ 0.5, 2.5, 4.5, 6.5 s into the movie) are all pure `#000000` (screencheck `black`,
    100 %). The 2.5 s and 4.5 s shots should show the logo. **Strong suspicion: frames reach the game's texture renderer but are
    not shown** (lab: llvmpipe/wined3d GL, no GPU). Not proven: could be the game's own fade or the renderer copying to a texture
    that is only drawn later.
- `op_movie.mpg` (2.2 s, 1280x720 MPEG-1 60 fps, extracted to `/opt/vnlab/var/scratch-bgi-movies/op_movie.mpg`): not seen in any run.
  Its frames are mostly black (Y 16-82). It was not triggered by the scripted route.
- Logs: only known noise (`RtlpWaitForCriticalSection` blocked by 0024, `MIDIMAP` no synth, `winebth`, `MediaSeeking` stubs).
  Audio init: no `err:dsound`/mmdevapi lines.

## Chiisana Kanojo no Serenade (KiriKiri 2, krkr1)

Game folder `drive_c/game/chiikano`, `game.exe`. The plugin load fix from before is still in place (no plugin dialog now).

- Title art and disclaimer correct (`/opt/vnlab/var/results/krkr1-retest/shots/t0010.png`, `t0025-title.png`). Title at ~15 s.
- START at (278,592) on the 1280x720 desktop (the old note's (158,790) is for 1280x960) → story text at ~27-33 s, clicks advance
  it (`/opt/vnlab/var/results/krkr1-start/shots/t0033-s3.png`, `t0076-p7.png`). Input works first try.
- The movie is `video/chiikano_op.wmv` (in `data.xp3`, 127 MB, the index says so). Not reached by normal clicking.
  Found with Ctrl held (skip) in `krkr1-skip` (`/opt/vnlab/var/results/krkr1-skip/`): screens **black from ~29 s to ~125 s**
  (`shots/t0029-a1.png` … `a22`), then story CG at 130 s (`t0130-a23.png`). `krkr1-movie` (`/opt/vnlab/var/results/krkr1-movie/`,
  `+quartz,+wmvcore,+winegstreamer`) shows the same black period (`shots/b2`-`b26`).
  - Loaded: `krmovie.dll` (plugin, native), `QUARTZ` (builtin), `wmvcore`/`wmvdecod` builtin, `asfdemux4` (GStreamer), `wmadec`.
  - VMR9 renderless: `VMR9SurfaceAllocatorNotify_AllocateSurfaceHelper ... size 1280x960, format 22 (X8R8G8B8)`, then ~3000
    `NotifyEvent code 0x8001` and ~2000 video samples with 0.033 s duration (30 fps): the movie decodes and is pushed.
  - Not verified: the movie is black. `chiikano_op.wmv` in the XP3 is not a plain ASF file (first bytes `2d3baf68…`, not
    `3026b275`), so the game encrypts/filters it (KiriKiri crypt, the `.tpm` plugin). Could not decode it in the lab, so I cannot say
    whether the movie starts black. **Unclear.**
  - Other trace: `VMR9FilterConfig_SetNumberOfStreams` stub (fixme), `WNetGetUniversalNameA` stub for savedata (harmless).
- No `err:` lines from quartz/winegstreamer/mfplat in any run.

## Not verified / limits

- Movie playback on both: not proven either way (BGI: black where logo frames have content; KiriKiri: 96 s pure black). A frame
  dump of the renderer (or a `+d3d,+ddraw` / `+dxgi` trace on the texture path) would settle it.
- BGI `op_movie.mpg` and any KiriKiri movie other than `chiikano_op.wmv` were not reached.
- Audio: no audible check (null sink); only the absence of errors.
- The KiriKiri movie may need the in-game Gallery (greyed on title) or the start-of-game path; not explored.
- Lab uses llvmpipe, not Adreno/Turnip. Black output here may be lab-specific (texture path on llvmpipe).

## Evidence paths

- `/opt/vnlab/var/results/bgi1-retest/` (title, centre clicks)
- `/opt/vnlab/var/results/bgi1-start/` (START works, text, black 28-37 s)
- `/opt/vnlab/var/results/bgi1-movie/` (quartz trace of logo.mpg, `m1`-`m13` shots)
- `/opt/vnlab/var/scratch-bgi-movies/` (logo.mpg, op_movie.mpg, stats, stills)
- `/opt/vnlab/var/results/krkr1-retest/`, `krkr1-start/`, `krkr1-skip/`, `krkr1-movie/` (+ `*.out` summaries)
