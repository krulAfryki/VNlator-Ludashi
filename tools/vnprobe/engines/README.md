# Engine media call patterns

How visual novel engines (KiriKiri: see [kirikiri.md](kirikiri.md)) reach Windows media,
graphics and text APIs, with the evidence for each claim, and the VNprobe tests (`engine.<family>.*`)
that replay those exact call sequences. "Verified" = read from source code or from a binary's
imports/disassembly; "from logs" = seen in owner logs (docs/FINDINGS.md key findings); "unverified" = common
knowledge not checked here.

| Family | Movie / media path | Evidence | VNprobe |
|---|---|---|---|
| [KiriKiri 2 / Z](kirikiri.md) | `krmovie.dll`: own async reader + hand-built MPEG/AVI/WMV graphs into a buffer renderer (layer), VMR9 renderless mixing (mixer, KAG3 default) or VR window (overlay); krkrz MF + EVR | verified (krkr2/krkrz source, real krkr.exe + krmovie.dll in the lab) | `engine.krkr.*`, `engine.ds.seek_own_renderer.*` |
| [HSP3](hsp.md) | MCI strings: `open` (`type MPEGVIDEO` for .mpg), `window handle`, `put destination`, `play from 0 wait/notify` | verified (OpenHSP source) | `engine.hsp.*` |
| [YU-RIS](yuris.md) | `mciSendCommand` MCI_OPEN "MPEGVideo" with parent + child style, MCI_PUT, MCI_PLAY+NOTIFY | verified (yu-ris.exe 0.495 disassembly) | `engine.yuris.*` |
| [Generic MCI idioms](mci.md) | replay from MM_MCINOTIFY, `seek to`, `play from to`, MCIWnd | MSDN + HSP/YU-RIS | `engine.mci.*`, `engine.vfw.mciwnd.*` |
| [AdvHD / own renderer filters](advhd-texrenderer.md) | DirectShow graph into the game's own RGB24 renderer (DirectX SDK Texture3D9 pattern) | from logs (IMHHW) + DX SDK sample | `engine.ds.texrenderer24/32.*` |
| [RenderFile engines](dshow-renderfile.md) | `RenderFile` → default renderer, owned child video window, drain, WM_GRAPHNOTIFY, loop/skip | from logs (Ever17/KID, Majikoi, White Album 2/Leaf) | `engine.ds.notifywindow/click_skip/position_loop.*` |
| [NScripter / ONScripter](nscripter.md) | NScripter: `avi`/`mpegplay`/`movie` commands (Windows media); ONScripter: SDL + own decoders | ONScripter-EN source; NScripter API reference | covered by `mci.*`, `ds.play.*` |
| [AliceSoft System 4](system4.md) | HLL `PlayMovie`/`DrawMovie`: MPEG-1 PS | xsystem4 source | `ds.decode.mpeg1*` |
| [Others](others.md) | Siglus, RealLive, CatSystem2, BGI, Ren'Py, TyranoScript, Unity, Artemis, VfW/DrawDib | mixed, see file | `engine.vfw.drawdib*` |

## Lab results (Wine 11.9 + patch set, Linux lab `/opt/vnlab`, 2026-12-15)

`vnprobe.exe engine.` before / after `mciqtz32/0001-0002`, `msvfw32/0001`, `quartz/0007-0009`:
20 pass / 2 warn / 14 fail before, 31 pass / 1 warn / 4 fail after (36 tests) (the `ds.play.` group, run with it
as a regression check, passes except audio-only clips).

- Fixed: `engine.hsp.mmplay_wait.{mpg,wmv}`, `engine.hsp.put_destination.mpeg1` (window hidden and
  rect convention), `engine.mci.notify_replay.mpeg1`, `engine.mci.seek.mpeg1`,
  `engine.ds.position_loop.*`, `engine.ds.notifywindow.*` (warn → pass),
  `engine.vfw.drawdib_compressed.*`.
- Still failing: `engine.ds.texrenderer32.xvid_mp3.avi` (AVI Decompressor offers no RGB32 for XviD,
  see `winegstreamer/0006` work); `engine.mci.*.tone.{mp3,wav}` are a lab limit (no audio device:
  MCIERR_INTERNAL on open), not a Wine finding.
- Warn: `engine.mci.seek.mpeg1_mp2.mpg`: `play from 1000 to 2000 wait` returns after ~0.6 s with
  position 2000 (the segment end is reached early; avivideo takes 1.0 s).
