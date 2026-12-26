# Sound check: what our DLLs really play (2026-12-26)

Lab only: x86 Wine 11.9, our patches against `wine-vanilla`, recording of a null PulseAudio sink (48 kHz float,
`resample-method = trivial`, `norewinds=1`; without the last two the recording itself is distorted). Tools in
`tools/vnlab/repro/`: `snd-media.sh <dir>`, `snd-check.sh`, `snd-check.py`, `snd-check.cpp`, `dsound-end.c`, `snd-cd-end.sh`.

## Fixed

| Patch | Bug | Before | After | Vanilla |
|---|---|---|---|---|
| `dsound/0002` | `SetCurrentPosition(0)` + `Play` as a sound ends is silent (from our `0001`) | lost 49 and 46 of 200 | 0 of 200 | 0 |
| `dsound/0002` | end of 8 / 11 kHz one-shots cut (from our `0001`) | up to 6.7 ms (8 kHz), 2 ms (11 kHz) | complete | complete |
| `mcicda/0003` | end of a CD track or range cut; 48 kHz frames for 225/230/233/234 sectors, expected 144000/147200/149120/149760 | 141961/141961/141961/149813 | 144054/147251/149174/149813 | no virtual CD |

`Play` without a new position as a sound ends stays silent in about a third of calls, as in vanilla: it continues
the sound that is still running.

`mciwave/0001` (noise at 48 kHz, `mci_wave_stop`: play, stop at about 0.6 s, play): the recording goes on at sample
28320 after 28560 (5 ms repeated), before at 48000 after 28800 (400 ms lost). `status position` 590 ms (was 1000).
`winmm mci` test: passes with a null sink loaded with `norewinds=1` (the position check of `mci.c:1012` now succeeds
inside its todo: 480-490 ms, vanilla 1000); with `winetest.sh`'s default sink, which plays such a stream at about
0.6 of real time, `mci.c:1019` fails (310-320 ms, wants 350).

## Cases

| Case | Ours | Vanilla | Verdict |
|---|---|---|---|
| dsound static, 22.05/44.1/48 kHz, 8/16 bit, mono/stereo | pitch, gain, channels right | same | same |
| dsound streaming, loops, notifications, seek (noise) | sample exact | same | same |
| notification events, stop status | events ~10 ms later, both stop ~40 ms early | | same enough |
| GetCurrentPosition write lead | 0..60 ms | 10 ms | upstream behaviour, see below |
| Stop/Play | repeats 4.5 ms (goes on from the play cursor) | 0 | as Windows |
| volume, pan, frequency, fades, 2/8/32 voices | same levels, no clicks | same | same |
| duplicate replaces a released buffer (tone) | 3 ms hole | none | resampler delay of a new voice, left |
| cooperative levels, primary format, return codes | identical | | same |
| window without focus, no GLOBALFOCUS | keeps playing | keeps playing | both differ from Windows, left |
| XAudio2 2.7-2.9 static, loop, queue, ratio, submix, voices, ADPCM | exact | same | same (9.6 ms at an ADPCM loop is block padding) |
| waveOut double buffer, loop, pause, Reset, ADPCM | exact | same, more underruns on pause | same or better |
| PlaySound | last 5 ms missing | same | both |
| ACM mp3 and ADPCM decode | same sample counts and levels | | same |
| MCI waveaudio play, seek, from-to | complete | same | same |
| MCI waveaudio Stop, then Play | complete (was 400 ms skipped), `mciwave/0001` | 400 ms skipped | ours right |
| MCI mp3 `play wait` / `play repeat` | plays / 254 ms loop gap | silent / 245 ms | ours better / same |
| MCI CD play, pause, resume | works | no device | only ours |
| DirectShow mpg/wmv/mp4/avi/ogg/wav/mp3 | complete, starts after 250-290 ms | same, mpg 837 ms | same or better |

Single 5-15 ms holes (dsound static, focus case, DirectShow) did not return in three repeats of either build: load.

## Conformance tests (ours / vanilla failures)

dsound `capture ds3d ds3d8 dsound duplex` 0/0, `dsound8` 11/0: all eleven are `todo_wine` checks that now pass
(upstream rework in `dsound/0001`), same count without `0002`. winmm `capture joystick mci midi mixer timer wave` 0/0,
`mmio` 2/2; `mcicda` 7 with `0003`, 8 without it, on the lab's virtual CD (vanilla has none and skips).
msacm32 0/0. dmusic 0/7. dmime 0, vanilla does not finish (exit 5). xaudio2 tests are not built in the shared lab: not run.

## Unconfirmed

- The growing dsound write lead may disturb an engine that streams just behind the write cursor; no case fails.
- A 25 ms gap right after CD resume (seen once).

## Not covered

- The phone: ALSA plugin, AAudio, Box64/FEX, the ARM64EC build of the two patches.
- MIDI and DirectMusic recordings (only their tests), XAudio2 2.0-2.6 playback (objects created only).
- xWMA: silent in both builds, but the test data was ffmpeg WMA, which is not valid xWMA; needs a real file.
- Picture-to-sound sync (measured before, `research/deep/02-audio-saves.md`).
