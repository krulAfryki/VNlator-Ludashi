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
