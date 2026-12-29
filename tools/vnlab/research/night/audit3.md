# Audit 3: open differences to Windows (2026-12-29)

Lab only (x86 Wine 11.9, i386, Xvfb, PulseAudio null sink). Nothing was run on a phone or on Windows.

## Fixed

| Item | Who meets it | Fix | Before -> after |
|---|---|---|---|
| `waveOutGetPosition` ran ahead of the sound (vanilla too) | lip sync, voice-timed text, MCI position, players that pace on waveOut | `winmm/0005` (`mciwave/0001` no longer subtracts 100 ms itself) | position minus time +73..98 ms -> -46..-36 ms (start delay); paused at 701 ms: 800 -> 700; returned buffer: up to +100 ms -> 0 |
| The AVI splitter refused RGB32 to VMR-7 while connecting | XviD, MJPEG, MS Video 1 AVI movies, above all with a DirectDraw wrapper | `winegstreamer/0020` | connected YV12 (drawn by DirectDraw) -> RGB32 (GDI). Colours were already right; the wrapper case was not run |

Tests with these: winmm `wave mci` 1 failure before and after (`mci.c:1019`, the lab's slow sink); quartz `avisplit filtergraph vmr7 vmr9`
13 failures before and after, the same lines; amstream 0; VNprobe `ds. mci audio` 65 pass, 2 warn (no MIDI synth), 0 fail; `engine.` 50 pass, 2 warn.

## Real, not fixed

* **xWMA loses the end** (XAudio2/XACT voices and music). `tools/vnlab/repro/xwma-check.cpp` with fate-suite's `xwma/ergon.xwma`: sample exact
  up to 956416 of 960000 frames, then silence; `PlayLength` 4800 gives 46 of 100 ms; a 2 s part from the middle loses its end too. PCM of the same
  file is complete. FAudio's log shows that it decodes and hands over all 960512 frames, so the loss is later; cause not found. Tried and dropped,
  no effect: `MFT_MESSAGE_COMMAND_DRAIN` in FAudio and in `wma_decoder.c` (its `ProcessMessage` is a stub).
  A loop region in an xWMA buffer repeats the whole buffer (12 s instead of 4.5 s): FAudio does that on purpose ("WMA only supports looping
  the whole buffer"); what Windows does was not checked.
* **PNG and MS RLE AVI, raw YVU9 AVI: wrong colours** (`avi-colours.cpp`: `e827c3`, `0048d8`, `3360e1` for `c83c28`), also with RGB32. GStreamer 1.24
  alone converts PNG and MS RLE to YV12 correctly and swaps U and V for YVU9. No commercial VN is known to play such AVIs through DirectShow.
* **UtVideo and zlib AVI: no picture** (`RenderFile` 0x80040218). Not looked into. UtVideo comes with a few doujin works' own codec installers;
  zlib and YUV9 are not used by VNs as far as we know.
* **DirectMusic master tempo** is stored and never applied (`GUID_PerfMasterTempo`, note at 1.0 s stays at 1.0 s with x2). No game known.
* **Yu Gothic UI / Meiryo UI labels**: ours (Noto CJK) have base units 7x17 and 180 px for a 17 character label (103 DLU; MS UI Gothic 146 px).
  Microsoft publishes no kana widths (only that Meiryo UI has narrower kana than Meiryo), so no change: any choice would be a guess, and Ume UI
  Gothic would make the lines too low. To settle it, run `tools/vnlab/repro/font-ui-dialog.c` on the Windows reference runner (it has both fonts).

## Left on purpose

* **DirectSound without GLOBALFOCUS keeps playing.** Microsoft documents muting when the application loses focus; Wine has no focus handling
  at all. On the phone the sidebar and Android dialogs do not change Windows focus, and the app pauses the game in the background; only a second
  Windows program in front would show the difference. A wrong focus test would silence a game, so nothing is changed.
* `IFilterGraph2::AddSourceFilter` is **implemented**; the stub is `IMediaControl::AddSourceFilter` (automation for Visual Basic and scripts).
  `IVideoFrameStep` and `IMediaDet::GetBitmapBits` stay stubs [source]: no VN known that needs them. amstream: 0 failures, 9 todo.

## Sound that was recorded

DirectMusic with the app's `wt_210k_G.sf2` as `gm.dls` (`dmusic-check.cpp`): start, `SetRepeats(1)`, stop after 0.3 s, master volume -10 dB
(peak 0.121 -> 0.038) are right. **Not recorded:** `midiOut` and the MCI sequencer (the lab has no synth port; on the phone MIDI goes through the
app), end-of-segment notification.

## For the phone

A game whose text or mouths follow the voice; an XviD or MJPEG AVI movie (picture, smoothness: the colour conversion now runs in GStreamer).
