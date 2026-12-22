# 03 CD audio and MIDI music in 1996-2004 visual novels
2026-12-22. Method: Wine 11.9 and app source; the bundled Wine `.wcp` and ImageFS (downloaded and inspected); lab runs (x86, Xvfb,
null PulseAudio, null-sink monitor recorded); a few web lookups. Nothing was run on a phone.

## Summary
1. **MIDI is off in every default container** (`midiSoundFont = ""`), and the per-shortcut SoundFont choice is never read. [source]
2. **DirectMusic MIDI is silent**: Wine finds no `gm.dls`. Copying the SoundFont we already ship to that name gives sound. [tested]
3. **CD-DA music does not work at all** on a virtual disc: `open cdaudio` succeeds, then every track query fails. A ~200-line
   `mcicda.dll` patch plus track extraction at disc import fixes it. [tested prototype]
4. **The Android MIDI synth cuts held notes** after 0.1-0.3 s without new events. [source]
5. MCI `sequencer` and `midiOutOpen(MIDI_MAPPER)` do work once a SoundFont is selected; `midiOutGetNumDevs()` still says 0. [tested]

## Findings

### M1. MIDI is off by default
- **[source]** `Container.java:76` `midiSoundFont = ""`; `XServerDisplayActivity.java:689` starts `MidiHandler` only if it is non-empty.
  Line 551 reads only the container value: the `midiSoundFont` extra written by `ShortcutEditorV2.kt:1048` has no reader.
- Phone MIDI path: game -> winmm MIDI mapper -> **patched `midimap.dll` in the bundled Wine** (imports ws2_32, port
  `winlatorMidiOutPort`) -> UDP 127.0.0.1:7942 -> `midi/MidiHandler.java` (Java soft synth) -> SoundFont. **[source]** The other path
  does not exist: `winealsa.so` uses only the ALSA sequencer, Android has no `/dev/snd/seq` for apps, and `alsa.tzst`'s `alsa.conf`
  defines no `seq` device. Wine's arm64ec `midimap.dll` was not inspected (64-bit games may differ).
- Fix: default to `wt_210k_G.sf2`, migrate empty containers once, honour the shortcut value. Small Kotlin/Java, low risk.
- Phone check: a MIDI BGM game (or VNprobe `audio.midi`, which then passes but cannot hear): music should be audible.

### M2. DirectMusic MIDI is silent without `gm.dls`
- **[source]** `dlls/dmloader/loader.c:900-918,25-28`: the default collection is `GMFilePath` (`system32\drivers\gm.dls`, wine.inf:420),
  else `/usr/share/sounds/sf2/default-GM.sf2` or `/usr/share/soundfonts/default.sf2`. None exist on Android; the container pattern has no gm.dls.
- **[tested]** `IDirectMusicPerformance8::PlaySegmentEx` of a small .mid, RMS of the recorded sink: with the lab's system sf2 648;
  with `/usr/share/sounds/sf2` hidden (`unshare -m` + tmpfs) **0**, `err:dmloader:get_system_default_gm_path Unable to find system path`;
  same, plus `wt_210k_G.sf2` copied to `syswow64\drivers\gm.dls` and `system32\drivers\gm.dls`: **953**.
- Fix: at container start copy the selected (or bundled) SoundFont to both paths if no `gm.dls` is there. ~15 lines Kotlin, low risk.
  This path is Wine's own software synth into DirectSound, independent of M1/M3.
- Not tested: `directmusic=1` (native DLLs; default is 0, `Container.java:40`); native DirectMusic may refuse an SF2 named gm.dls.

### M3. The Java synth chops notes
- **[source]** `MidiHandler.java:162-178`: every 200 ms, if the last short message is older than 100 ms, it sends NOTE_OFF for all
  128 notes on 16 channels. Pads and slow piano BGM are cut. Also `MIDI_RESET` is a stub (hung notes after `midiOutReset`) and
  `MIDI_LONG` (SysEx, e.g. GS reset) is ignored.
- Fix: delete the timer; send all-notes-off on MIDI_RESET/MIDI_CLOSE and when the game pauses. ~30 lines. The comment in the code says
  the synth ignores CC 123, so loop over NOTE_OFF there. Phone check: a held chord must sustain.

### M4. winmm MIDI / MCI sequencer through the patched midimap
- **[tested]** vanilla lab midimap: `midiOutOpen(MIDI_MAPPER)` = 69, MCI `play m wait` of a .mid fails (339). With the bundled
  `midimap.dll` in the lab prefix (native override, builtin marker removed) and a UDP listener on 7942: open = 0, MCI `play wait`
  takes the file length, 9-byte packets arrive with correct timing.
- **[tested]** `midiOutGetNumDevs()` stays **0**. A game that enumerates devices and opens id 0, or greys out MIDI when the count is 0,
  gets nothing (how many VNs do that: unknown). `midiOutLongMsg` returned 64 after a successful prepare: SysEx is not sent.
- Fix for the count: not proposed until a game needs it (needs a winmm/midimap source patch).

### C1. CD audio (CD-DA) does not work
- **[source]** `IsoImage.kt` unpacks the ISO 9660 data track only; audio tracks of a `.bin` are dropped. Wine's `mcicda.c` talks to
  the drive with CD-ROM ioctls (READ_TOC, RAW_READ, ...), which a directory drive cannot answer.
- **[tested]** vanilla 11.9, drive E: = folder, type `cdrom`: `open cdaudio` = 0, `status media present` = true, then
  `number of tracks`, `length`, `type track`, `identity`, `play` all return 272 (MCIERR_DRIVER_INTERNAL), position returns 262,
  mode `not ready`. Recorded audio: silence. So games see a "disc" and then fail; some may show an error box. [guess]
- Fix (prototype tested, below): (a) `wine-patches/mcicda/0001`: if `<drive>:\.vncdda\toc.txt` exists, answer the ioctls from files;
  all MCI logic (time formats, notify, serial) stays Wine's. Add `mcicda` to MODULES. Other drives behave as before.
  (b) app: parse `.cue` at disc import and write `.vncdda/toc.txt` + `trackNN.bin`.
- **toc.txt**: one line per track `<n> audio|data <start LBA> <file or ->`, last line `leadout <LBA>`. `trackNN.bin` = raw 2352-byte
  PCM from this track's INDEX 01 to the next track's INDEX 01. A cue with one FILE per track needs cumulative LBAs.
- App work: the picker must give both `.cue` and `.bin` (multi-select or folder), one `.cue` can reference many files. `.ccd/.img`
  is the same raw layout with an INI-like TOC (~40 lines more); `.mds/.mdf` is a binary TOC: leave for later. `.sub` is not needed.
  Space: up to ~700 MB per disc (raw; OGG/FLAC would need a decoder in the DLL). Size: DLL ~200 lines, Kotlin ~150. Risk low-medium.
- Phone check: mount a mixed-mode disc, start the game, BGM plays and loops; `+mcicda` in the log shows `IOCTL_CDROM_* -> Return 1`.

**Prototype test [tested]**: synthetic disc (data track + 3 tracks of 3 s: 330, 440, 550 Hz), `cd_t.exe` (mciSendString like a game),
patched DLL placed as native `mcicda.dll`.
- 4 tracks; type track 1 `other`(1089), 2 `audio`(1088); identity 5195; TMSF length 00:10:24; track 2 length 00:03:00;
  ms/MSF position of track 2 = 3334 / 00:03:25; mode stopped/playing/paused/stopped; position advances in TMSF.
- `play from 2 to 3 notify`, pause (position frozen), resume; `play from 2 to 3 wait` blocks 2.95 s; `seek to 4`; `play notify` sends
  MM_MCINOTIFY SUCCESSFUL at 2.99 s; `stop` during a notify play sends ABORTED. Recorded tones: 330 Hz and 550 Hz segments at the
  right times, silence while paused. The 440 Hz track was never in a played range.
- Not tested: real game, looping over many tracks, disc swap, multi-file cue, a native build of the importer.
- Limits: `pause` sends ABORTED and the pending notify is lost after `resume` (upstream logic, Windows behaviour not checked); TOC is
  read at `open`, so a disc swap needs a re-open; `play ... wait` cannot be interrupted by another command.

**Essential code** (changes to `dlls/mcicda/mcicda.c`; full 418-line diff:
`tools/vnlab/repro/mcicda-cdda-prototype.patch`, not built by CI):
```c
/* struct: */ BOOL virtual; WCHAR drive; DWORD pos, endframe; CDROM_TOC vtoc; DWORD vlba[100]; WCHAR vfile[100][40];
/* device_io(HANDLE,..) becomes device_io(wmcda,..) at its 16 call sites: */
BOOL ret = wmcda->virtual ? vn_ioctl(wmcda, code, in, out, outsize, retsize)
                          : DeviceIoControl(wmcda->handle, code, in, insize, out, outsize, retsize, overlapped);
/* vn_load_toc(): parse toc.txt; TrackData[i].Address = MSF of LBA+150, Control 4 for data, lead-out entry 0xaa,
   FirstTrack 1.  vn_ioctl(): */
  case IOCTL_CDROM_READ_TOC:  copy vtoc;
  case IOCTL_CDROM_RAW_READ:  lba = vlba[0] + (DiskOffset >> 11);   /* zero-fill, then read trackNN.bin
                                 at (lba - vlba[i]) * 2352, crossing track borders */
  case IOCTL_CDROM_READ_Q_CHANNEL: AUDIO_STATUS_NO_STATUS, track and MSF from wmcda->pos;
  case IOCTL_CDROM_SEEK_AUDIO_MSF: wmcda->pos = M*4500 + S*75 + F;
  case IOCTL_CDROM_PLAY_AUDIO_MSF: return FALSE;  /* only reached without DirectSound */
  default: return TRUE;
/* MCICDA_Open: without a drive letter, first CD drive that has toc.txt; if virtual, skip CreateFileW(\\.\X:), pos = start of track 1.
   MCICDA_Play: pos = start; endframe = end; after IDirectSoundBuffer_Play: if (MCI_WAIT) WaitForSingleObject(hThread).
   MCICDA_Close: CloseHandle only if !virtual. */
/* playLoop: */
  played += (curPos - prevPos + size) % size; prevPos = curPos;
  wmcda->pos = min(first + (DWORD)(played / 2352), wmcda->endframe);
  ...after the loop, only if stopEvent was not set (played to the end):
  wmcda->pos = wmcda->endframe; SetEvent(wmcda->stopEvent);
  if ((cb = InterlockedExchangePointer(&wmcda->hCallback, NULL)))
      mciDriverNotify(cb, wmcda->wNotifyDeviceID, MCI_NOTIFY_SUCCESSFUL);
```
The end-of-track notification is needed by games that loop BGM on MM_MCINOTIFY. Upstream deliberately sends none (comment at the end of
`MCICDA_playLoop`); that Windows XP+ digital playback does send one for non-`wait` play is **[guess]**, so keep this one line easy to drop.

### C2. CD volume controls do nothing
- **[tested]** `auxGetNumDevs()` = 0 in the lab (Wine has no aux device with winepulse). A game's CD volume slider via `aux*` has no
  effect; a game that requires an aux CD device could disable music. **[guess]** Mixer-line CD volume was not tested.
- Fix only if a game needs it (winmm patch).

### Prior art and licences (don't copy code blindly)
- ogg-winmm (winmm.dll proxy, `Music\TrackNN.ogg`): [ayuanx fork](https://github.com/ayuanx/ogg-winmm) has LICENSE.txt **GPL-2.0**
  (page fetch). Other forks not checked. GPL code cannot go into LGPL Wine sources; my prototype copies none of it.
- [cdaudio-proxy](https://sourceforge.net/projects/cdaudio-proxy/) is derived from [DxWnd](https://sourceforge.net/projects/dxwnd/);
  DxWnd also emulates CD audio. Neither page states a licence: treat as unknown.
- A proxy `winmm.dll` per game is the no-build fallback (the user drops it in the game folder), but needs manual ripping.
- No existing Wine patch that plays CD audio from files was found (web search only; not exhaustive).

### SoundFont / synth: nothing new is needed
`assets/soundfonts/wt_210k_G.sf2` (1.3 MB, "SONiVOX EAS GM Wavetable", licence file = CC BY 3.0) and the Java synth
(`app/libs/MidiSynth`) are already in the APK. Do not add FluidSynth. Better sound is optional: the user can already install an .sf2 in
Settings. Candidates to bundle, **from memory, licences and sizes not checked**: GeneralUser GS (~30 MB, permissive),
TimGM6mb (~6 MB, GPL-2), FluidR3 (~140 MB, MIT).

## (C) Which VNs need this
| Title / engine | Music | Evidence |
|---|---|---|
| Kizuato 痕, old Windows version (Leaf) | CD-DA (DOS: FM/MIDI; 2002 remake: PCM) | [reported] [ja.wikipedia](https://ja.wikipedia.org/wiki/%E7%97%95) |
| Kanon, original 1999 CD edition (AVG32) | CD-DA (later editions PCM, RealLive) | [reported], a user answer, weak ([chiebukuro](https://detail.chiebukuro.yahoo.co.jp/qa/question_detail/q1186151181)) |
| Some AVG32/RealLive/Siglus-family games (VisualArts) | CD-DA; publisher has a "CD-DA games only" help section | [reported] [visual-arts.jp](https://visual-arts.jp/avg-support/top2.html), names no titles |
| AliceSoft System 3.x, "many" games | CD audio tracks; some MIDI | [reported] [xsystem35-sdl2 README](https://github.com/kichikuou/xsystem35-sdl2), names no titles |
| AIR (CD edition), Shizuku, To Heart, Elf, KID, Circus | **not established** | searches found nothing usable |
Modern re-releases (Steam, "Standard Edition", the owner's tested library) use WAV/OGG and are not affected. CD-DA matters only for
original discs imaged as `.cue/.bin`; a plain `.iso` has already lost the music.

## Checked and fine
- MCI `open ... type sequencer`, `status length/mode/position`, `play`, `play wait` with the patched midimap. [tested]
- winmm opens `cdaudio` and finds a virtual `cdrom` drive; `GetDriveType` = 5; `status media present` = true. [tested]
- Wine's mcicda already plays digitally through DirectSound and does TMSF/MSF/ms, so only the data source had to be replaced. [tested]
- DirectMusic reads an SF2 file under the name `gm.dls`. [tested]

## Open questions
1. Which CD-DA / MIDI titles does the owner actually have as original discs? That decides whether C1 is worth ~350 lines. M1-M3 are cheap.
2. Do real games expect MM_MCINOTIFY at track end, and what after pause/resume? Needs a real title or a Windows test.
3. Do any need `midiOutGetNumDevs() > 0` or `midiStreamOut`? (`midiStreamOut` was not tested.)
4. Java synth audio vs. Wine audio on the phone (focus, pause in background, latency): untested.

## Proposed order
1. MIDI default on + read the shortcut value (M1). 2. SoundFont as `gm.dls` (M2). 3. Remove the note-killing timer (M3).
4. `wine-patches/mcicda` + `.cue` import (C1). 5. Count/aux (M4, C2) only on a concrete game.
