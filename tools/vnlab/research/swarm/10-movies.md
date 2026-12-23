# Movie formats and playback calls not covered yet
2026-12-22. Lab (Wine 11.9 + our patches, host GStreamer 1.24, llvmpipe): own probe (RenderFile, sample grabber RGB32, VfW AVIFile/ICM, MCI, MF source reader) over ~70 ffmpeg / samples.ffmpeg.org clips; Wine source; phone ImageFS listing. Nothing was run on a phone.

## Summary
Order by likely reach: 1, 2, 3, then SetRate (finding 7: root cause of the known regression found, two lines).

1. AVI with Indeo 3 / Indeo 4 / MS Video 1 plays **sound only** through DirectShow `RenderFile` (common codecs of 1990s titles). Small fix in our winegstreamer patch; **tested: fixes all three**.
2. PNG and MS RLE AVI **kill the process** (assert in winegstreamer) on `RenderFile`. **Tested: fixed**.
3. MS Video 1 decoded to 24-bit through VfW has **red and blue swapped** (msvidc32). **Tested: fixed** (two lines).
4. MCI `open` of an AVI without a video stream crashes (mciavi32). Rare; one-line guard was not enough.
5. MCI/VfW cannot play XviD/DivX/MJPEG/Indeo AVI (no VfW codec in Wine). DirectShow plays them.
6. Everything else in the matrix (MPEG-1/2, VCD .dat, WMV1/2, H.264/HEVC/AV1 MP4, MKV, OGV, FLV, MOV, WAV/MP3/WMA, odd sizes, VFR, short, no audio, no index) played through DirectShow.

## Findings

### 1. AVI video silently dropped: Indeo 3/4, MS Video 1 (also UtVideo, zlib)
- **[tested]** `RenderFile` on `msvc.avi`, IV32 and IV41 samples: hr `0x00040242` (partial render), graph = AVI Splitter + DirectSound only. Same on vanilla 11.9. `err:quartz:get_autoplug_types Failed to enumerate media types, hr 0x8007000e` with `warn: amt_from_wg_format_video Unknown video format`. A sample grabber through decodebin (not the AVI splitter) decodes msvc with the right colour.
- **[source]** `winegstreamer/quartz_parser.c`: the AVI splitter offers the pin's decoded format first; when winegstreamer has no name for it (WG_VIDEO_FORMAT_UNKNOWN), `avi_splitter_source_get_media_type` fails at index 0 and `avi_splitter_source_query_accept` returns E_OUTOFMEMORY, although videoconvert could produce RGB/YUV. Our `winegstreamer/0006` sets `offer_raw_formats` only when the format is known.
- **Fix (in `winegstreamer/0006` or a new 0012, ~10 lines, low risk: only AVI streams whose format was unusable before)**: (a) `avi_splitter_filter_init_gst`: drop `&& format.u.video.format != WG_VIDEO_FORMAT_UNKNOWN`; (b) get_media_type: `if (pin->offer_raw_formats && format.u.video.format == WG_VIDEO_FORMAT_UNKNOWN) index++;` before the raw list; (c) query_accept: in that case start from `hr = S_FALSE` instead of building `pad_mt`.
- **[tested]** with (a)-(c) built out of tree: msvc, IV32, IV41 get a Video Renderer and report the right size; XviD unchanged. UtVideo and zlib AVI still have no video (not investigated further). Wine quartz/winegstreamer conformance tests were NOT run with it. Picture content through the renderer was not checked visually.
- Phone: **[tested on archive]** libavcodec has indeo3/4 and msvideo1. Check: a game with such an AVI shows the movie, not black with sound.

### 2. PNG / MS RLE AVI abort the game
- **[tested]** `RenderFile` exits with code 3, `err:msvcrt:_wassert "ret", quartz_parser.c:1781` (seen for PNG; MS RLE same exit code). Same on vanilla.
- **[source]** `parser_init_stream`: `ret = amt_to_wg_format(pin mt); assert(ret);`.
- **Fix**: on failure use `wg_parser_stream_get_current_format(source->wg_stream, &source->current_format)` instead of asserting. **[tested]** both then play through the Video Renderer.

- **Review:** a second PNG AVI (rgb24, 320x240) did not abort but was sound only; with the fix it plays. MS Video 1 sound-only and its fix were
  reproduced with `tools/vnlab/repro/render-graph.cpp`.

### 3. msvidc32: 16-bit MS Video 1 to 24-bit output swaps red and blue
- **[tested]** `AVIStreamGetFrameOpen` asking 24-bit: centre (41,58,206) for a (200,60,40) box; vanilla too. Patched: (206,58,41).
- **[source]** `msvidc32/msvideo1.c` `convert_depth` writes R,G,B; a DIB is B,G,R.
- **Fix**: swap the `0x7c00` and `0x001f` lines; add `msvidc32` to `MODULES`. Trivial, no risk. Affects engines that decode such AVI into their own 24-bit bitmap.

### 4. MCI open of an audio-only AVI crashes
- **[tested]** `mci open` on an AVI holding only MP3: page fault in `MCIAVI_AddFrame` (`mmoutput.c:176`, `wma->inbih` NULL), vanilla too. Guarding that line alone still crashes (a later use). Rare format; low priority. Proper fix: fail the open (or skip video setup) in `MCIAVI_mciOpen` when there is no video stream.

### 5. MCI / VfW need a VfW codec
- **[tested]** `mci open` error 266 and `AVIStreamGetFrameOpen` failure for MP42, DIV3, DIVX, DX50, XVID, MJPG, H264, HFYU, WMV2, IV32, IV41, VP6, LAGS, PNG, ZLIB, UtVideo AVI. MCI works for Cinepak, MS Video 1, MS RLE, IV50, uncompressed.
- **[source]** `loader/wine.inf.in` drivers32: only mrle, msvc, cvid, IV50, i420/iyuv (IV31/32 commented out).
- XviD/DivX also need an installed codec on real Windows; Indeo 3 (IV31/32) and Intel 4 (IV41) shipped with Windows XP-era systems, so old games using MCI with them fail here. **Fix option**: an `ir32_32`-like VfW driver on the `ir50_32` model (ir50_32 decodes through an MF transform in winegstreamer). Not fixable in PE only: the unix `winegstreamer.so` transform side must accept Indeo 3 caps (`wg_format.c` has indeo version 3-5 caps **[guess: may work, not tried]**). Medium size; do only if a game is reported.

### 6. Smaller
- **[tested]** Media Foundation source reader rejects QuickTime RLE, SVQ1, Cinepak MOV and 10-bit H.264 (`0xc00d36bb`); Windows MF does not decode these either **[guess]**. DirectShow plays all of them.
- **[tested]** WMV Image v2 (`WVP2`, Photo Story) has no video (grabber E_INVALIDARG); WMA Pro fails in MCI only (277). Both rare in VNs **[guess]**.
- **[tested]** Lagarith AVI: `RenderFile` 0x80040218 (no decoder in the chain); Windows also needs the codec installed.
- **[tested]** AVIFile on an AVI without `idx1` or truncated: `AVIStreamGetFrame` returns NULL; DirectShow and MCI play it.

### 7. `IMediaSeeking::SetRate`: root cause of the "forwarding makes it slower" regression
- **[source]** `winegstreamer/quartz_parser.c` `send_sample` (upstream code): `start_reftime *= pin->seek.dRate; end_reftime *= pin->seek.dRate;`. DirectShow sample times must be `(time - start) / rate`. Multiplying makes a 2.0x stream play at half speed. `wg_parser` (unix) is not at fault, so no `.so` change is needed.
- **[tested]** `SetRate(2.0)` on the splitter output pins (not the graph, whose method is a stub): time to EC_COMPLETE for 2 s clips before: video-only AVI 4.15 s, MPEG-1 4.06 s, WMV 4.27 s. With `/=`: video-only 1.20 s; clips with audio 2.31-2.35 s (same as rate 1.0).
- Why audio clips stay at 1x: **[source]** `quartz/dsoundrender.c` uses `SetFrequency` only for a format change, never for the segment rate. Audio data is not resampled.
- **Fix**: (a) the two `/=` lines in winegstreamer (tiny, only matters when rate != 1); (b) dsoundrender: on NewSegment rate, `IDirectSoundBuffer_SetFrequency(nSamplesPerSec * rate)` (~10 lines, pitch rises as on native **[guess]**; max 200 kHz); (c) then forward `MediaSeeking_SetRate`/`GetRate` in `quartz/filtergraph.c` to the seeking filters (~30 lines; check renderer position under rate, quartz/0010 computes position from the clock). (b) and (c) are not written or tested. Value: low-medium; games with a movie speed-up/skip that uses SetRate are **[guess]** rare.
- MPEG-1 goes through the same `send_sample`, so (a) covers it.

### 8. Other stubs and CLSIDs
- **[source]** `qedit/mediadet.c:620-700`: `GetBitmapBits`, `WriteBitmapBits`, `EnterBitmapGrabMode` are E_NOTIMPL. `quartz/filtergraph.c:5761`: `IVideoFrameStep::Step/CanStep` E_NOTIMPL. No VN is known to call either **[guess]**; `CanStep` answering "no" is what engines must already handle. Not recommended without a game log. `GetBitmapBits` would be a private graph with a sample grabber (~80 lines).
- Third-party filters created by CLSID (ffdshow, Haali, LAV, CoreAVC, On2 VP6, QuickTime): **not researched or tested** here. **[guess]** games that need them install them from their own setup; if a log shows `CoCreateInstance ... class not registered` followed by a movie skip, handle that case then. QuickTime (`qtmlClient.dll`) is a separate runtime DirectShow cannot replace; MOV files themselves play through DirectShow (tested above).

### Phone ImageFS codec coverage
- **[tested on the archive]** plugins libav, asf, avi, isomp4, matroska, ogg, theora, vorbis, flv, mpegpsdemux, mpg123, adpcmdec, videoparsersbad, openh264, realmedia; no vpx/dav1d plugin (libav covers). libavcodec 61 has indeo2-5, cinepak, msvideo1, msrle, lagarith, utvideo, huffyuv, vp6/f/a, svq1/3, qtrle, wmv3, vc1, wmapro, wmalossless, hevc, tscc. Missing playback is a Wine-layer problem, not a missing decoder.

## Checked and fine
- **[tested]** DirectShow RenderFile + grabber with correct centre colour: Cinepak, MP42, DIV3, DIVX, DX50 with B-frames, XviD, MJPEG, H.264/WMV2/HuffYUV in AVI, raw 24/32/YUY2, odd sizes (322x242, 318x238, 321x241, 324x244), 0.2 s clip, truncated, no idx1, MPEG-1/2 PS (MP2, AC3), VCD .dat, WMV1/2, H.264 baseline/high/10-bit, HEVC, AV1, MKV, OGV, FLV, MOV (Cinepak, RLE, SVQ1, MJPEG), VFR MP4. ADPCM/PCM/WMA1/WMA Lossless audio; MCI waveaudio/mp3/wma.
- **[tested, content not verified]** VC-1 (WVC1), WMV3, VP6 AVI, Indeo 5, packed-B XviD reach the renderer / deliver frames.

## Open questions
- Why MS Video 1 (decoded to RGB15, a format winegstreamer knows) still reports an unknown format on the splitter pin. Fix 1 works around it without the explanation.
- UtVideo and zlib AVI: still no video with fix 1.
- Fix 1, 2, 3, 7a were built as PE DLLs out of tree and run with the probe only. Before shipping: put them in `wine-patches/`, run `winetest.sh quartz` and `qasf`, and VNprobe `ds.` / `engine.`. Not tested: x86_64/arm64ec builds (64-bit games use unpatched DLLs).
- WMP control was not tested separately (it plays through the same graph).
- The tested source diff (on top of the current patched tree; covers fixes 1, 2, 3, 4-attempt, 7a): now `wine-patches/winegstreamer/0013-0015`, `msvidc32/0001`, `quartz/0018`.
