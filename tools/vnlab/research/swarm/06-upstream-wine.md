# Wine upstream and visual-novel bug reports (swarm agent 6)
2026-12-22. Method: git history wine-11.9..12.0-rc3 (4184 commits), wine-staging master, git apply --check against 11.9 + our patches, WineHQ bug pages and wine-bugs list, source reading.

## Summary
1. A WMV/ASF movie seeked, replayed or looped through the Windows Media reader can freeze with our patch set (vanilla 11.9 aborts,
   Wine bug 59748). 3-line PE fix, verified in the lab **[tested]** (F1).
2. Upstream Wine after 11.9 (to 12.0-rc3) holds little else that VNs need and we can ship: the media fixes are already in our
   patches, or sit in unix libraries, or are a large rewrite (F3, F4) **[source]**.
3. Some protected KiriKiri2 games reject Wine because 32-bit `kernel32.dll` reports a `system32` path (open since 2013) (F2).
4. Old-GDI text engines can get a negative `GetGlyphOutline` size for a missing glyph; fixed upstream only in `win32u.so` (F5).

## Findings
### F1. WM reader: stale half-read audio chunk survives a seek: hang (ours) / abort (vanilla)
- Affects: games playing WMV/ASF through the WM reader (DirectShow WM ASF Reader, KiriKiri WMV, WMP-style players) when audio
  buffers are larger than 16 KiB and the game seeks, replays or loops. Wine bug 59748 (Pure White Symphony Remake, KiriKiri,
  assertion in `wg_parser_stream_copy_buffer`) **[reported]** https://bugs.winehq.org/show_bug.cgi?id=59748 (open, no upstream fix).
- **[tested]** `IWMSyncReader`: read until three 16 KiB audio chunks, `SetRange`, read again (clip `wmv2_wma.wmv` re-encoded with
  `ffmpeg -c:v copy -c:a pcm_s16le -af asetnsamples=16384 -f asf`). Lab with our patches: no progress (endless loop) after the
  seek, both SetRange(0) and SetRange(1.5 s). Vanilla 11.9: SetRange(1.5 s) aborts with `Assertion offset < stream->map_info.size`
  (wg_parser.c); SetRange(0) survives. With the unmodified clip (8 KiB audio buffers) nothing happens.
- **[source]** `dlls/winegstreamer/wm_reader.c` `reader_SetRange` seeks without `free_stream_buffers()`; `current_buffer` /
  `current_buffer_offset` survive. Our `0001` makes `wm_reader_get_earliest_buffer` return the stale chunk; `copy_buffer` fails,
  `current_buffer` is not cleared, `GetNextSample` loops on `S_FALSE` holding the reader lock.
- **[tested] Fix** (built i386 `winegstreamer.dll` from 11.9 + all our patches + this, in a private Wine copy): all three rounds read
  and finish, both seek targets. 3 lines, low risk, PE only. New `winegstreamer/0012`, or folded into 0001:
  ```c
  /* reader_SetRange, before wg_parser_stream_seek(): */
      free_stream_buffers(reader);
  /* wm_reader_read_stream_sample, "pin has been flushed" branch, before INSSBuffer_Release(): */
          stream->current_buffer.size = 0;
          stream->current_buffer_offset = 0;
  ```
- Phone check: a WMV-movie game (White Album 2, a KiriKiri WMV title): skip, replay and loop a movie; before the fix a freeze or
  crash at that point would be this. Not reproduced through DirectShow or on a real game.

### F2. Protected KiriKiri2 games: "Authentication failed : unrecognized kernel32 module"
- Games named in the bug: Oni Gokko! Fan Disk, Osananajimi wa Daitouryou, a Mahoyo title. Wine bug 35306, NEW, confirmed on
  Wine 9.5 **[reported]** https://bugs.winehq.org/show_bug.cgi?id=35306
- **[tested]** lab (11.9 + our patches), 32-bit exe: `GetModuleFileNameA(kernel32)` = `C:\windows\system32\kernel32.dll`,
  `IsWow64Process` = 1. The bug says the protection expects `syswow64`.
- Fix: not upstream. The bug mentions a patch reporting `syswow64` under WoW64, which broke winecfg. A per-game switch in a PE DLL
  is conceivable (size and risk unknown, **[guess]**). Cheaper first step: an advice text when this error is shown.
- Phone check: the exact dialog text above.

### F3. Backport candidates after 11.9, ranked
All **[source]** (commit and `git apply --check` on 11.9 + our patches); none tested. "applies" = code hunks, tests excluded.
All DLLs are i386 PE. Symptoms marked (g) are my inference, not a report.

| # | Commit: title | DLL | VN symptom | Applies | Risk |
|---|---|---|---|---|---|
| 1 | ours (F1), not upstream | winegstreamer | movie freeze/crash on seek or loop | built, tested | low |
| 2 | `e4b6e739` quartz: Fix returned media type when vfw driver returns BI_RGB | quartz | Cinepak/MS Video 1 AVI refused by a game renderer that asks for RGB24/32 (g) | yes | low |
| 3 | `04fc97d0` + `524d234d` Avoid propagating dependent audio media type attributes (bug 60481) | mf, mfreadwrite | MF movie audio type mismatch (g) | yes | low |
| 4 | `37fd158b` mf/sar: Check for null audio client before resetting during flush | mf | crash on seek/stop without a working audio device (g) | yes | very low |
| 5 | wine-staging `mciavi32-resize_position` (bug 60864): Dont resize window if width/height are zero | mciavi32 (new in MODULES) | MCI AVI movie window collapses after a move (g) | yes | low |
| 6 | `57221ccd` quartz: Update current and elapsed positions in Stop() | quartz | wrong position read after Stop (g) | no, hand port | low-medium (overlaps our 0010) |
| 7 | `b4186d57` msvcrt: Save all registers when calling the exception filter on i386 (bug 59914) | msvcrt (new) | crash after a handled exception in MSVC-built games (g) | yes | low code, wide DLL |
| 8 | `9c5c88a3` faudio: Handle odd offsets in decode_mono_adpcm_block (bug 59872) | xaudio2_*, xactengine3_* (new) | noise in ADPCM voices on XAudio2 (g) | not checked (libs/) | low |

Only 1 and 2 are worth a CI run by themselves; 3 and 4 can ride along (their DLLs are already built).

### F4. Looked at and rejected
- **quartz Color Space Converter** (`15fc3196`..`b47f38d3`, about 14 commits): 11.9 has no `CLSID_Colour` filter **[source]**.
  It needs Wine's bundled FFmpeg PE libraries (our CI builds `--without-ffmpeg`) and caused the Ys Origin AVI corruption, fixed only
  in 12.0-rc1 (bug 60546) **[reported]**. Revisit when the runtime moves to Wine 12.
- **video processor / resampler / colour converter rewrites** (move to msvproc, resampledmo, colorcnv): same FFmpeg dependency.
- **CharPrevA** `4dc910bb`/`9c62f14e`: do NOT take alone; it broke DBCS trail bytes, fixed by `6ae20dbd` (12-15). 11.9 walks forward
  from the start and is DBCS-correct **[source]** `dlls/kernelbase/string.c` CharPrevA. It only crashes on a NULL start (bug 59926).
- **Unix side, cannot rebuild:** `80cb420c` PTS rebase and `c4f70c7d` (our 0003 covers the first in PE), `5b7db73f` 256 KiB reads,
  `069ed029` stride sign, winex11/win32u child-window and focus fixes, user32 builtin-class (FNID) series.
- **Not needed, the bug is not in 11.9** (checked with `git merge-base`): `1350cc58` resource language fallback, `45874169` joystick
  reconnect, `ed52d49d` FAudio WMA bitrate.
- quartz fullscreen emulation (we have 0006); GetRestorePosition and auto-show (we have 0015/0016); dsound mixer rework, msxml3
  rewrite, vbscript/jscript/msi hardening: large, no VN symptom found.
- mfreadwrite drain commits `bb33d1d3`, `4534f6cd`, `9a26041b`, `862453b7`, `db5b4feb` do not apply, but most of their added lines
  are already in our backport (line match, not a full review).

### F5. GetGlyphOutline returns a negative size for a glyph taken from a linked font
- VN engines that draw text with `GetGlyphOutline` could drop or crash on a rare symbol **[guess]** for VNs.
- Bug 58314 **[reported]**; upstream `66a1d049` swaps top/bottom in `dlls/win32u/freetype.c` **[source]**.
- Not fixable by source here (win32u.so). A PE-side clamp in gdi32 of negative returns to 0 might work (**[guess]**, about 5 lines);
  only worth it with a failing game.

### F6. Bug reports naming VNs or VN engines
| Bug | What | State for us |
|---|---|---|
| 59748 | KiriKiri WMV assertion (Pure White Symphony) | F1 |
| 35306 | KiriKiri2 kernel32 authentication | F2, open |
| 57777 | AdvHD "Hoshi no Otome": font errors, needs Japanese fonts | open upstream; our font substitutes address it (not tested) |
| 56947 | KiriKiri Direct3D/DirectDraw modes blank (NVIDIA/Wayland reports) | driver/desktop specific, unconfirmed |
| 59016 | old DirectDraw VN black window under Wayland | not our display path |
| 59565 | looping MPEG videos pause each loop | our winegstreamer 0003-0005 |
| 58185, 58709, 56891, 57587, 59158, 56491 | D2D VN crash, KiriKiri fullscreen, Tanuki Soft, dsound renderer, Cinepak end, BURIKO video | reported fixed at or before 11.9 |

## Checked and fine
- WM reader without a seek, and after `SetRange` with 8 KiB audio buffers: both wine builds read normally **[tested]**.
- krkrwine (KiriKiri/BURIKO video workaround) says all relevant parts are upstream **[reported]** https://github.com/Alcaro/krkrwine

## Open questions and limits
- Which real games deliver audio buffers above 16 KiB to the WM reader (decides how often F1 bites). Owner's WA2 did at some point
  (our 0001 history). DirectShow ASF reader reaches `SetRange` through `wmvcore/async_reader.c` **[source]**, not tested.
- Proton patches were NOT reviewed. wine-staging was only screened by patch set name. d3dx9 commits only by title.
- bugs.winehq.org refuses scripted queries, so engine searches used the wine-bugs list search; Japanese blogs and AppDB gave nothing
  usable. Commits of user32, comctl32, comdlg32, riched20, imm32, gdiplus were screened by title only.
