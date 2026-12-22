# 03 CD audio and MIDI music in 1996-2004 visual novels
2026-12-22. Method: Wine 11.9 and app source, the bundled Wine `.wcp` and ImageFS (downloaded, hashes as in build.gradle), lab runs.

(Work in progress: findings are added as they are confirmed.)

## Findings

### M1. MIDI is off by default: every new container is silent for MIDI
- **[source]** `Container.java:76` `midiSoundFont = ""`; `XServerDisplayActivity.java:689` starts `MidiHandler` only if non-empty.
- **[source]** The phone's MIDI path is: game -> winmm MIDI mapper -> **patched `midimap.dll` in the bundled WinNative Wine** (imports
  ws2_32, `winlatorMidiOutPort`) -> UDP 127.0.0.1:7942 -> `MidiHandler.java` (Java soft synth) -> SoundFont
  `assets/soundfonts/wt_210k_G.sf2` (1.3 MB). No ALSA sequencer exists on Android.
- Fix: default new containers to `wt_210k_G.sf2` and migrate empty ones once (small Kotlin/Java).

### M2. MidiHandler cuts every held note after about 0.1-0.3 s
- **[source]** `MidiHandler.java:162-178`: every 200 ms, if no short message arrived for 100 ms, it sends NOTE_OFF for all 128 notes on
  16 channels. Long chords, pads and slow piano BGM are chopped. `MIDI_RESET` (midiOutReset) is a stub, `MIDI_LONG` (SysEx) is ignored.
- Fix: delete the timer; send all-notes-off on MIDI_RESET and MIDI_CLOSE instead (~30 lines, low risk).

### M3. DirectMusic MIDI is silent (no `gm.dls`); copying our SoundFont there fixes it
- **[source]** `dlls/dmloader/loader.c:900-918,25-28`: default collection = `GMFilePath` (`system32\drivers\gm.dls`, wine.inf:420), else
  `/usr/share/sounds/sf2/default-GM.sf2` or `/usr/share/soundfonts/default.sf2`. Android has none of these; the container pattern has no gm.dls.
- **[tested]** `dm_t.exe` (IDirectMusicPerformance8 playing a small .mid), recording the null sink: with the lab's system sf2
  max RMS 648; with `/usr/share/sounds/sf2` hidden (`unshare -m`, tmpfs) RMS **0** and
  `err:dmloader:get_system_default_gm_path Unable to find system path`; with `wt_210k_G.sf2` copied to
  `syswow64\drivers\gm.dls` and `system32\drivers\gm.dls`, RMS **953**. So dmusic reads our SF2 under the name gm.dls.
- Fix: at container start copy (or symlink) the chosen SoundFont to both `drivers\gm.dls` paths if missing (~15 lines Kotlin, low risk).
  Also covers `directmusic=1` (native DLLs, default is 0) as far as native DirectMusic accepts it: not tested (needs a real DLS).

### M4. winmm MIDI and MCI `sequencer` work through the patched midimap (when M1 is fixed)
- **[tested]** vanilla lab midimap: `midiOutOpen(MIDI_MAPPER)` error 69, MCI `play m wait` of a .mid fails with 339. With the bundled
  midimap.dll copied into the lab prefix (native override, builtin marker removed) and a UDP listener on 7942: open = 0, MCI `play wait`
  lasts the file length (5.5 s), 9-byte packets (code, status, d1, d2) arrive with correct timing.
- **[tested]** `midiOutGetNumDevs()` stays **0** (only the mapper works). Games that enumerate devices and open id 0, or show a device list,
  get no MIDI. **[guess]** how many VNs do that: unknown. Also `midiOutLongMsg` returned 64 (MIDIERR_UNPREPARED) after a prepare that
  returned 0: the midimap patch does not send SysEx. MidiHandler ignores it anyway.
