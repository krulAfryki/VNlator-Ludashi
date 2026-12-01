# gst-vnnamc: hardware video decoding for Wine

A GStreamer plugin with video decoders backed by Android hardware **MediaCodec** (NDK API).
Wine's media stack (`winegstreamer`: DirectShow, Media Foundation, WM reader) chooses
GStreamer decoders by rank, so these elements (rank PRIMARY+10, above gst-libav) make Wine
decode in hardware without any Wine change.

| Element | Caps | MediaCodec MIME |
|---|---|---|
| `vnnamcdec_h264` | H.264 byte-stream/au | `video/avc` |
| `vnnamcdec_h265` | H.265 byte-stream/au | `video/hevc` |
| `vnnamcdec_vp8` / `_vp9` | VP8 / VP9 | `video/x-vnd.on2.vp8/vp9` |
| `vnnamcdec_av1` | AV1 obu-stream/tu | `video/av01` |
| `vnnamcdec_mpeg4` | MPEG-4 Part 2 | `video/mp4v-es` |
| `vnnamcdec_mpeg2` | MPEG-2 (parsed) | `video/mpeg2` |

Only decoders the device has **in hardware** are registered: each MIME type is probed at
plugin load and Google software codecs (`c2.android.*`, `OMX.google.*`) are skipped.
WMV/VC-1, Theora and WMA have no hardware decoders on current Snapdragons, so those keep
using gst-libav/theora in software (cheap at VN resolutions).

## Design
- No JNI: `libmediandk.so` is `dlopen()`ed, works in Wine's plain native processes.
- Synchronous `GstVideoDecoder`: input queued with the frame number as timestamp, outputs
  polled and matched back (B-frame reordering safe). EOS/`finish()` pushes EOS through the
  codec, collects every frame, then flushes so decoding continues; `wg_transform` drains
  this way (EOS, stream-start, segment).
- ByteBuffer output copied to NV12 using MediaImage2 (`image-data`) when present, otherwise
  color-format/stride/slice-height (NV12, I420, Qualcomm 32m, P010 10-bit → 8-bit).

## Enabling
Settings → Experimental → **Hardware video decoding (MediaCodec, experimental)**. Off by
default. When on, `HwVideoDecode.java` installs the plugin into
`imagefs/usr/lib/gstreamer-1.0-vnnlator/` and appends it to `GST_PLUGIN_PATH`. With the VN
media debug toggle on, the log shows `vnnamc` lines: which codecs were registered (decoder
names), output layout, and errors.

## Build and test
- CI: `.github/scripts/build-gst-vnnamc.sh` runs the host tests, then cross-compiles with the
  NDK against the imagefs' own GStreamer 1.26.1 / GLib 2.84.1 libraries (`-z defs`), and
  stages `assets/gst_plugins/libgstvnnamc.so` (gitignored).
- Host tests (Linux, GStreamer dev packages): `tests/fake_mediandk.c` emulates a hardware
  decoder (latency, input back-pressure, format change, EOS, flush, and the nv12 / qcom32m /
  i420 / MediaImage2 / p010 layouts); `tests/test_vnnamc.c` checks registration, frame
  order/timestamps/pixels, crop, Wine-style drain, flush and EOS. See the script for the
  exact commands.

Not verified on a device yet: whether MediaCodec is reachable from Wine processes on every
Android version (it is from Termux processes), and real decoder output layouts.
