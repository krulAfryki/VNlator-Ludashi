# s30/session: the running game session (2026-12-30)

Looked at: XServerDisplayActivity start/pause/stop/exit, ProcessHelper, XEnvironment and its components, GuestScheduler,
WinHandler, TouchpadView, InputControlsView, MIDI, DebugDialog, SpinWatch/DDrawWatch/CrashWatch/GameMessage, the HUD
(Java and the X++ side it reads). Nothing was run on a phone.

## Fixed (most likely to be met first)

1. **Game started behind the app's back** [source]. Leaving the app during "Starting..." paused nothing (no process yet);
   the setup thread then started Wine, so the game ran and was heard in the background. Now Wine starts when the app is
   back. Also: the activity destroyed during the preparation now stops the setup thread (it started Wine without a
   screen), and every exit waits for the setup thread, not only the preloader's cancel. No unit test (needs the activity).
2. **Registry lost when a paused game is closed** [tested]. Exit while paused (notification Exit from another app, sidebar
   pause, picture-in-picture closed) sent SIGTERM to SIGSTOPped processes, then SIGKILL after 1.5 s: wineserver never
   flushed, so settings/read flags written since its last 30 s save were gone. SIGCONT now follows SIGTERM.
   `tools/vnlab/repro/wineserver-stop.sh PREFIX`: "term: VALUE LOST", "term+cont: value saved".
3. **HUD sampled in the background** [tested]. With the HUD on, leaving the app left its stats thread (/proc every second,
   and on Adreno phones with blocked sysfs the GPU reader, one wake-up per millisecond) and the X++ HUD poll running.
   They stop with the window now. `HudBackgroundTest` failed before, passes now (the X++ poll part has no test).
4. **Quick taps lost** [tested]. The button is held 90 ms after a tap (140 ms in direct touch); a tap ending in that time
   did nothing (the game saw one click). A new finger now brings the pending release forward (20 ms later).
   `TouchpadTapTest` (both modes) failed before, passes now. Needs taps closer than about 90 ms: skipping text fast.

All unit tests pass (see commit), local Gradle.

## Seen, not changed

- HUD crash of build 86: no cause found. FrameMeter is only used under the X server lock, strings passed to Java are
  ASCII-cleaned, Java failures are caught since. Without the crash record from the phone there is nothing more to say.
- `ProcessHelper` output reader: an exception in any log callback would end the thread and the guest would block on a full
  pipe. No callback found that throws.
- `WinHandler`: `RELEASE_GAMEPAD` falls through into the cursor position case (no sender of it found); `deviceToSlot` is a
  plain HashMap also read by the vibration thread.
- PulseAudio (not the default driver) is not paused with the game; its idle wake-ups were not measured.
- Right stick as mouse: losing focus with the stick pushed may leave the pointer moving (not reproduced).

## Owner, on the phone

- Start a game, switch to another app while it loads: silent; it starts when you come back.
- Change a setting in a game, switch away, tap Exit in the notification, start again: the setting is kept.
- Tap through text very fast (both touch modes): every tap counts.

# Second round: sound, gamepad, system events, native code, scheduling

## Fixed

5. **Rumble dead in the second game of a process** [tested on Linux, source for Android]. `LocalServerSocket.close()` does not
   wake `accept()`, so the listener thread stayed, held the socket name and the old activity; the next listener got "address
   in use". `shutdown()` first. `tools/vnlab/repro/listen-close.py` shows both cases. Happens when the process outlives a game
   (opened from a home-screen shortcut).
6. **Crashes around gamepads** [tested]. A controller connecting while a game rumbles: `ConcurrentModificationException` on
   the rumble thread (app dies). Gamepad input while a portrait screen still waits for rotation: NPE. `WinHandlerGamepadTest`
   failed before, passes now. `RELEASE_GAMEPAD` got its `break` (nothing sends it).
7. **Home-screen/launcher shortcut: no keep-alive service** [source]. Only MainActivity started `NotificationService`; the
   shortcuts open the game activity directly, so a backgrounded game was an ordinary cached app (first to be killed, save
   progress lost). The game starts the service now and stops it when it ends. `KeepAliveTest` covers the call, not Android's
   killing.
8. **Game restarted by a system change** [source]. `colorMode`, `fontWeightAdjustment` (bold text switch), `grammaticalGender`
   were not in `configChanges`; each rebuilds the activity, which starts the game anew. Added.
9. **Every Wine process took a lock in write()/close()** [tested]. `libfakeinput.so` is preloaded everywhere; with no
   controller open (every process but the input host) it now takes no lock. Before: a write in a signal handler that
   interrupted a write hung; a child forked while another thread wrote hung (3/3 runs). After: neither.
   `winlator/tests/test_fakeinput_locks.cpp` in the CI test. callgrind, x86: 150 -> 68 instructions per write().
10. Performance log: `thermal: status=N headroom_10s=X` every 3 s.

## Sound: nothing changed, what was found [source: disassembly of the plugin, which has debug info]

The default driver is the prebuilt `libasound_module_pcm_android_alsa.so` (no source here); audio runs in the guest
process, there is no Java/AudioTrack path. winealsa: 10 ms periods, 4 periods buffer, stop threshold = buffer.
- Device change (headphones, Bluetooth): the stream error sets "disconnected", position returns EPIPE, winealsa prepares
  again and the plugin reopens. Handled.
- The plugin calls a callback silent for 300 ms a stall and reopens. `lastPointerUpdate` is only set by callbacks in state
  RUNNING and at open, so a position poll right after a restart from XRUN can count as a stall (a ~100 ms gap). Wine
  writes silence while stopped, so XRUN is rare. Not reproduced.
- prepare() on an open stream keeps the frame counter while ALSA resets its pointers (up to one buffer, 40 ms, played from
  the wrong place after Reset). Not reproduced.
- The callback copies whether or not data was written: on underrun the last 40 ms repeat until winealsa notices.
- The position Wine reports counts frames handed to Oboe, not heard: output latency (Bluetooth: 150 ms and more) is not
  in it, so voice-timed text and lips run ahead by that much. Fixing any of these means replacing the plugin.
- No audio focus is requested: other music keeps playing with the game. Left as is (a behaviour choice).
- PulseAudio is not paused with the game and has no suspend-on-idle: its silent stream should keep running in the
  background [guess, not measured]. Not the default.

## System events

Rotation, size, dark mode, locale, keyboards are handled without restart. After Android kills the app the activity starts
the game anew from its intent; a running Wine cannot be kept. Portrait containers wait for a configuration change before
starting: a device that ignores the orientation request (split screen, some foldables) would stay on "Starting" (not
reproduced).

## Native code outside ludashix11

fakeinput: host tests with ASan/UBSan (above). kgsl_busy, process_helper, memory_order_cost: read, no defect; they need the
phone's driver or are trivial. sysvshared/xconnector: read only, used by the non-default paths. Small leaks seen in
fakeinput (`stat`/`inotify_add_watch` on an event node, EVIOCGNAME): per device query, left.

## Performance hints (ADPF): not added

No evidence either way: no phone measurements, and a hint session needs the per-frame work time of the game thread, which
the app can only estimate. The new thermal line shows first whether throttling happens; if it does not, the thread is
already at what the governor gives it under a pinned affinity, and that is measurable with the existing `clocks` line.

## Owner, on the phone (second round)

- Open a game from a home-screen shortcut, switch to a browser for some minutes, return: the game is still there.
- With a gamepad that rumbles: two games one after the other from shortcuts, both rumble.
- Performance log during a long session: send the `thermal:` and `clocks` lines.

# Third round (2026-12-30): sound formats, idle CPU

There is no ALSAClient/AudioTrack path: ALSAComponent only installs the plugin, the Oboe stream lives in the game process.

## Sound, measured in the lab with a model of the plugin

`tools/vnlab/repro/alsa-phone-model.c` (the plugin's limits: U8/S16/S24_3/S32/float, 1-2 ch, 8000-48000 Hz,
ALSA_BUFFER_SIZE exact) under Wine 11.9 with `sound-formats.exe`. Time to play 0.5 s of sound [tested in the model]:

| waveOut format | default | 1536 B | 2048 | 3072 | 3584 | 4096 | 8192 |
|---|---|---|---|---|---|---|---|
| 44.1k stereo 16 bit | 494 | 3814 | 501 | 500 | 518 | 502 | 481 |
| 48k stereo float (DirectSound's) | 491 | 2501 | 1061 | 2253 | 4384 | 522 | 501 |

- **Fixed:** the buffer setting goes down to 512 B; below one period (3840 B) sound is slow and broken. Choices now
  start at 4096 (`AudioOutputSettingsTest`). Whether 4096 is enough with the phone's burst-wise callback: unproven.
- 22.05k mono 8/16 bit, 24 bit: right length. 48k 6-channel plain PCM: open fails (error 11), also with `plug`.
- **Open:** 96 kHz waveOut plays at half speed (989 ms): winealsa takes the nearest rate and nothing resamples.
  `pcm.!default { type plug slave.pcm "android_alsa" }` in android_alsa.conf fixed it in the model (490 ms, mix format
  unchanged). Not shipped: it puts a layer under every game's sound, and that the phone's libasound has `plug` is
  unchecked. DirectSound and XAudio2 resample themselves, so only waveOut/WASAPI above 48 kHz is affected.
- PulseAudio latency setting (1-120 ms) and audio focus: nothing provably wrong, not measured.

## What runs while a game shows a still picture [source]

| Thread / timer | Interval | Work |
|---|---|---|
| VnAffinity | 1.5 s (0.5 s first 20 s) | list /proc, one cmdline each, sched_getaffinity per thread; stops in background |
| VnDDrawWatch | first 15 min: 1 s, 3 s once ddraw is loaded | memory map of every game process; PixelCopy when ddraw is loaded |
| VnSpinWatch | 5 s | stat+status of every game thread, PixelCopy 160x96, (maps: only at a hang now) |
| MIDI stuck-note check | 1 s while MIDI is open | a comparison |
| playtime save | 60 s | preferences write |
| CursorLocker | native X server: thread blocked; Java X server: 60 Hz | |
| HUD, perf log, debug log, task manager, FG status, stick-mouse timer | only when switched on / in use | |

Changed: DDrawWatch compares line endings instead of a regex (JVM, x86, 3000 map lines: 2.5 ms and 630 KB down to
0.07 ms, nothing; reading the file itself stays) and drops to 3 s after the first minute. SpinWatch reads the maps
for `d3dcompiler` only when it is about to report (`SpinWatchTest`). Phone gain not measured; it is small (well
under one core percent by estimate). Skipping SpinWatch's PixelCopy when no thread spins was left: it would delay
detection and saves little.
