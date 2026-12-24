# Movies: night notes (agent `media`)

Lab = Wine 11.9 + our patches, llvmpipe. Times are from the lab, not from a phone.

## Fixed

| Patch | What was wrong | Who hits it | Proof |
|---|---|---|---|
| `quartz/0028` | Every DirectShow movie started slowly: ten DirectDraw objects made per `RenderFile`, only to read a list | WMV/MPEG-1 games on the default renderer (WA2, Majikoi, Ever17, many older VNs) | [tested] first movie 5.6 s → 2.3 s, next ones ~2.5 s → 0.65 s |
| `quartz/0025` | VMR7/VMR9 `GetCurrentImage` missing, upside down or E_NOTIMPL (screenshots, save thumbnails) | engines that capture the movie picture | [tested] `media-src.cpp` |
| `quartz/0026` | VMR7 windowless: picture position, letterbox, repaint ignored | engines using windowless mode (ranking.md) | [tested] `CHECK=1` |
| `quartz/0027` | Rendering preferences / border colour returned E_NOTIMPL | same | [source] |
| `evr/0006` | EVR `GetCurrentImage` worked once per frame; border colour, fullscreen query failed | Media Foundation engines | [tested] second capture passes |
| `wmp/0002` | WMP control: pause, loop, play count, mute, balance missing; no replay after the end | games that embed the player | [tested] `media-wmp.cpp`: 11 of 15 checks failed before, 0 after |

## Checked and fine

- Movie from a custom `IAsyncReader` source (MPEG-1, AVI, WMV, unknown subtype) and from an `IStream` in Media
  Foundation: pictures, colours, loop, seek all right. Ogg audio inside AVI is silent (video plays); not fixed, rare.
- 62 runs with random pause/seek/stop/window operations: no hang.
- 80 movies in one process (DirectShow, source reader): address space, handles, threads stay flat.
- Odd sizes and codecs (630x354, 642x362, MPEG-1 720p and `.m1v`, WMV1/2, XviD+MP3 VBR, MJPEG+ADPCM mono,
  MS MPEG4 v3, H.264 with B-frames): all right in the default renderer and VMR9 windowless.

## The old "default renderer hangs" note

Caught once more: the main thread sat in `DirectDrawCreateEx` → OpenGL (Unix side) during `RenderFile`. [tested]
With `quartz/0028` there are about 5x fewer GL contexts per movie and 80 movies ran without it. That lowers the
chance; it is not proof the underlying GL hang is gone (it may be llvmpipe only). [guess]

## Lab tip

Attaching `winedbg` to a 32-bit process here makes its break-in threads crash (truncated 64-bit address).
Use `gdb -p` on the Linux process for hung tests.

## Left

- VMR7 presenter still makes one DirectDraw per movie (~0.3 s in the lab).
- Stubs: `IVideoFrameStep`, `IMediaDet::GetBitmapBits`, EVR `GetIdealVideoSize`, parts of EVR `IQualProp`.
- Upstream PE commits after 11.9 that apply: stride sign (`069ed029`), mfreadwrite audio converter order
  (`82fa5e33`), several `mf` robustness fixes, `wmp` fixes. `5b7db73f` needs `wg_parser.c` (Unix side): no.
- `wmvcore` output settings (`IWMReader::Get/SetOutputSetting`) are E_NOTIMPL.

## Check on the phone

- A game that plays movies through the Windows Media Player control: looping, skipping, replaying.
- WA2 / Majikoi / Ever17: movies should start noticeably sooner (the gain depends on how slow Zink makes a GL context).
