# Deep pass: sound, saves, audio/video sync (2026-12)

Labels: [tested] [source] [reported] [guess].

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
  `assert(!status)` (mmdevapi_private.h:120). This matches the phone log in docs/FINDINGS.md ("prepare failed" then the
  assertion). Also reachable when the disconnect flag and the stall flag are both set.

Fix (in `ALSAComponent.patchPlugin`): 16-byte patch of the plugin, hash-guarded,
applied in `ALSAComponent` after extraction (marker bumped so existing installs re-extract).
This change is now in the app source.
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

## 3. Saves and system folders

[tested] `repro/au-saves.c` in a prefix laid out like the app's (runtime `prefixPack.txz`, user `xuser`,
real folders, no links), lab Wine 11.9, run twice (en_US and ja_JP), checked again after wineserver restart:

| Item | Result |
|---|---|
| Documents, AppData Roaming/Local/LocalLow, ProgramData, Public Documents, Saved Games, Downloads | exist before the game asks (no CREATE flag needed), writable, persist |
| Environment variables (APPDATA, LOCALAPPDATA, USERPROFILE, ...) | correct |
| Japanese folder names, wide API | ok in both locales |
| Japanese names, ANSI API with Shift-JIS bytes (incl. 0x5C second byte) | ok with ja_JP (932); fails with en_US (1252), as on Windows |
| Path of 268 characters | ok |
| Folder with read-only attribute | new files accepted |
| Program Files (x86), Windows folder | writes go in place (Wine has no VirtualStore/UAC) |
| HKCU/HKLM registry, ini in the Windows folder | persist |

No Wine change needed. Note: saves copied from a Windows PC may sit in `AppData/Local/VirtualStore`
there; here they belong in the game folder. [source]

A fresh `wineboot -u` session writes no files under `users/` [tested], so the session detection below
does not pick up Wine's own files.

### 3.1 Backup (`GameSaveManager`) [source]

| Where the engine saves | Found before | Now |
|---|---|---|
| Folder named like shortcut / exe | yes (name match) | yes |
| Brand or Japanese title folder in Documents / AppData | no | yes: folders written during the session are remembered (in the source; compiles; unit test added, not run: no Android SDK here; the pure function was run separately) |
| `savedata`, `save`, `userdata`, `*.sav`, `save<N>.dat`, `envdata` next to the exe | yes | yes |
| NScripter `kidoku.dat`, `NScrflog.dat`, `NScrllog.dat` (read text, unlocks) [reported: NScripter/ONScripter file names, from memory] | no | yes (in the source; pattern checked in Java) |
| Registry, Windows-folder ini, ProgramData, Public Documents | no | no (custom save folder covers C: folders, not the registry) |

Limits: a session that Android kills records nothing; "rescan" replaces the remembered list with the
name matches (the next session adds the folders again). [source]

## 4. Movie sound sync

Clips with a 100 ms white frame and a beep every second; screen and sound recorded with one clock
(`repro/au-avplay.cpp`, `au-av-run.sh`, `au-av.py`). Value = audio minus video, negative = sound first.
llvmpipe, loaded machine: constant offsets of some tens of ms are the lab; compare rows.

[tested] 190 s clips, 190/190 pairs:

| Player, clip | Median | Change over 180 s |
|---|---|---|
| DirectShow, MPEG-1 | -9 ms | 9 ms |
| DirectShow, WMV | -3 ms | 7 ms |
| DirectShow, H.264/AAC MP4 (two runs) | -60 ms | 15 ms |
| MFPlay, H.264/AAC MP4 | -98 ms | 35 ms |

No drift: the sound clock is fine over 3 minutes.

### 4.1 MP4 with B-frames: picture late (Wine bug, both vanilla and patched)

`winegstreamer` uses the buffer PTS instead of the stream time (`wg_parser.c`, FIXME above
`has_pts`). For MP4 the difference is the edit list: with B-frames the picture is shifted late by the
B-frame delay, the sound only by the AAC priming (23 ms). A normal 30 fps x264 file: sound about
45 ms early. Larger at low frame rates.

[tested] 10 fps clips (B-frame delay 200 ms), 30 s, `au-winegstreamer-stream-time.patch`, unix side
built from the same source with and without the patch, 64-bit test program:

| Player | No B-frames, without / with | B-frames, without / with |
|---|---|---|
| DirectShow | +64 / +36 ms | **-150** / +39 ms |
| MFPlay | +74 / +55 ms | **-98** / +50 ms |

- MPEG-1 and WMV (20 s): +20/+21 ms without, +21/+23 ms with. No change.
- VNprobe64 `ds.` `mf.decode` `mf.session` `mf.mfplay`: same results with and without
  (`mf.session` video never ends in the 64-bit lab build either way; 1080p decode speed varies with load).
- NOT run: winetest, the 32-bit unix library (no i386 GStreamer headers), seeking, a device.
- **Cannot reach the phone through CI**: the fix is in `winegstreamer.so` (NDK built); the PE side
  never sees the segment. Needs the runtime's unix side rebuilt, or a hand binary patch (not done).
- The quality-event path (`wg_parser_stream_notify_qos`) then gets stream time; the error equals the
  edit offset (<= 67 ms at 30 fps). [source]
- What Windows does with MP4 edit lists was not checked. Sync with the list applied is what other
  players give. [guess]

## 5. Not done

- Trial games with sound recording (only test programs were judged).
- MIDI and DirectMusic (no MIDI device in the lab).
- Phone: ALSA plugin patch, latency under FEX/Box64, Bluetooth switching, real movie sync.
- Lab note: `libgstreamer1.0-dev` and `libgstreamer-plugins-base1.0-dev` were installed to build the
  unix library.
