# Movie formats and playback calls not covered yet
2026-12-22. Lab (Wine 11.9 + our patches, host GStreamer 1.24), ffmpeg/samples.ffmpeg.org clips, Wine source, phone ImageFS listing. Work in progress.

## Summary
(to be filled)

## Findings

### Phone ImageFS codec coverage
- **[tested on the archive, not on a device]** `imagefs.tar.zst` (Other-backup/winlator-imagefs-v2) has the GStreamer plugins libav, asf, avi, isomp4, matroska, ogg, theora, vorbis, flv, mpegpsdemux, mpg123, adpcmdec, videoparsersbad, openh264, realmedia. No vpx or dav1d plugin (libav covers both). libavcodec 61 contains indeo2-5, cinepak, msvideo1, msrle, lagarith, utvideo, huffyuv, vp6/vp6f/vp6a, svq1/3, qtrle, wmv3, vc1, wmapro, wmalossless, hevc, tscc. So missing playback is a Wine-layer problem, not a missing decoder.
