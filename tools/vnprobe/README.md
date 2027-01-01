# VNprobe

Windows test program for the API/media paths visual novels use: DirectShow renderers, Media
Foundation, MCI, VfW/AVI, audio (waveOut/DirectSound/XAudio2/DirectMusic/MIDI), D3D/DirectDraw/
OpenGL, GDI/layered windows, fonts, locale and timing. `engines/` documents the real call
sequences of individual VN engines (`engine.*` tests).

## Build

Needs mingw-w64 (i686 + x86_64), and ffmpeg with libx264/libmp3lame/libtheora/libvorbis to
generate the media clips (CI/cache handles this):

```sh
tools/vnprobe/build.sh <outdir>        # vnprobe.exe, vnprobe64.exe, vndisc.exe, vnclip.exe, vnopen.exe + media
VNPROBE_NO_MEDIA=1 tools/vnprobe/build.sh <outdir>   # compile check only
```

CI builds it in `.github/workflows/vnprobe.yml` (and bundles it into the rolling patch set /
APK). It cannot be built natively in Termux on the phone.

## Run

- **On a phone:** enable the VN Probe shortcuts in Settings → Logs, then run the "VN Probe"
  (or "VN Probe 64") shortcut in a container. The log is `D:\vnprobe-log.txt` (64-bit:
  `D:\vnprobe64-log.txt`). Every test clip has a `#C83C28` centre box; tests check that the
  colour was decoded/presented.
- **In the Linux VN lab:** `tools/vnlab/vnprobe.sh [-- <test-id prefixes>]`, e.g.
  `tools/vnlab/vnprobe.sh -- ds.play mf.`. Full run ~4–10 min; use subsets while iterating.
- **On Windows:** run `vnprobe.exe` directly (reference runs via `.github/workflows/windows-reference.yml`).

Each test runs in its own thread with a timeout; results are `[PASS]/[WARN]/[FAIL]/[INFO]`
lines. Log header lines include build/arch/date and where to send the log. Do not commit built
binaries/media or logs.
