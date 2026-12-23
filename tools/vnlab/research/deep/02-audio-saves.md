# Deep pass: sound, saves, audio/video sync (2026-12)

Labels: [tested] [source] [reported] [guess]. Work in progress; extended during the run.

## 1. Phone audio stack (app code and the ALSA plugin)

Default driver: `alsa-oboe` (`Container.DEFAULT_AUDIO_DRIVER`): Wine `winealsa` -> ALSA ioplug
`libasound_module_pcm_android_alsa.so` (asset `alsa.tzst`, version 99dfef7) -> Oboe (AAudio). No server, no
`plug` layer. Option `pulse-audio-gn`: PulseAudio 17 + `module-oboe-sink`.

### 1.1 Crash: ALSA plugin dereferences a null stream after a failed re-open [source: disassembly]
- `android_alsa_prepare` (module_pcm_android_alsa.cpp:181-194, vaddr 0x2a558-0x2a574): if the "stalled"
  flag is set it calls `stream->close()` without checking that a stream exists.
- The stall flag is set by `android_alsa_pointer` when no audio callback ran for 300 ms (app in background,
  SIGSTOP, device change). It is cleared only after a *successful* open.
- So one failed `openStream` (or the "buffer capacity lower than ALSA buffer" path) leaves flag=1, stream=NULL;
  the next `snd_pcm_prepare` crashes. winealsa then returns an exception status and mmdevapi hits
  `assert(!status)` (mmdevapi_private.h:120). This matches the phone log in CLAUDE.md ("prepare failed" then the
  assertion). Also reachable when the disconnect flag and the stall flag are both set.

Fix (in `ALSAComponent.patchPlugin`): 16-byte patch of the plugin, hash-guarded,
applied in `ALSAComponent` after extraction (marker bumped so existing installs re-extract).
[tested] `au-alsa-plugin-harness.c` runs the plugin's own `android_alsa_prepare` under qemu:

| Case | Original | Patched |
|---|---|---|
| stall flag, no stream | SIGSEGV | returns -1 (open tried) |
| disconnect + stall flags | SIGSEGV | returns -1 |
| stall, re-open fails, prepare again | SIGSEGV on 2nd | -1, -1 |

The Java patch method was compiled and run on the real plugin file (same bytes as the harness copy).
NOT tested on a device.

### 1.2 Other findings in the phone stack [source]
| Item | Detail | Proposal |
|---|---|---|
| Underrun replays old audio | `onAudioReady` copies the ring by its own counter, never checks the write pointer; on a late refill the previous 40 ms repeat until ALSA reports XRUN | only fix if heard: needs a source build of the plugin |
| Small ALSA buffer | winealsa uses 4 x 10 ms periods (40 ms); the DirectSound mixer that feeds it is emulated code | if crackles are reported, try "ALSA buffer size" 16384 (container setting) before code changes [guess] |
| Stale stall timer after first prepare | the 300 ms timer starts at `prepare`, not `start`: a late first start re-opens the stream once (short start delay) | harmless |
| Device change (BT, headphones) | handled: error callback sets a flag, next pointer() returns -EPIPE, winealsa re-prepares, plugin re-opens. This path also reaches bug 1.1 when the re-open fails | covered by the patch |
| Background | guest is SIGSTOPped; on return pointer() sees >300 ms without a callback and re-opens (same path) | covered by the patch |
| Rate / format | plugin takes 8-48 kHz, 1-2 ch, U8/S16/S24/S32/float; mix format is 48 kHz float stereo; Oboe resamples | ok |

## 2. Lab sound tests (Wine side, PulseAudio driver)

Tools: `repro/au-sound.cpp` (known signals), `au-sound-run.sh` (records the null sink monitor),
`au-sound.py` (frequency, length, holes, clicks per channel). This checks Wine's DirectSound/XAudio2/
WASAPI/winmm, not the phone's ALSA plugin, FEX or Box64.

[tested] 26 cases, patched and vanilla 11.9, load average 8-13 on 4 cores:
- All tones have the right pitch and the exact length (1.000 s -> 0.995-1.000 s): 8-bit mono 22050,
  11025, 44100 16, 48000 24, float; 50 ms tiny buffer is not cut; SetFrequency doubles pitch.
- SetVolume -1200 = 0.250 -> 0.0625; pan left/right correct; 50-step fade monotonic to -30 dB.
- Streaming with notifications (500 ms and 100 ms rings) and polling (2 s, 60 ms): 40/40 and 160/160
  notifications, cursor rate within 1.2 %, no holes apart from single 20-30 ms ones that do not repeat
  (load). Loop of 10 periods: seamless in 3 of 4 runs.
- Stop/restart keeps the position; 4 quick restarts fine; 3 voices mix.
- XAudio2 2.7/2.8/2.9 loop region (LoopBegin/Length, LoopCount 9): exact 1.500 s, no click.
  SamplesPlayed reads 0 after an END_OF_STREAM buffer (Windows resets it too).
- WASAPI shared event mode, waveOut (50 ms and 10 ms buffers), MCI wave/mp3: complete.
  10 ms waveOut buffers have one 25-38 ms hole at the very start (both builds).
- Only difference: MCI `mpegvideo` mp3 is silent on vanilla and plays with our patches.
- No Wine sound bug found. MIDI/DirectMusic not judged (no MIDI device in the lab).
