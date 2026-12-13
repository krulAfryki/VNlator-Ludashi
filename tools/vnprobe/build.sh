#!/usr/bin/env bash
# Builds VNprobe (32-bit Windows exe, like most VNs) and generates its test clips.
# Needs: g++-mingw-w64-i686, ffmpeg (with libx264, libmp3lame, libtheora, libvorbis).
# Usage: tools/vnprobe/build.sh <output dir>   (default: build/vnprobe)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:-$here/../../build/vnprobe}"
mkdir -p "$out/media"

i686-w64-mingw32-g++ -O2 -std=gnu++17 -municode -mwindows -D__USE_MINGW_ANSI_STDIO=1 -static -static-libgcc -static-libstdc++ \
  -Wall -Wno-unused-function -Wno-missing-field-initializers -Wl,--large-address-aware \
  "$here"/*.cpp -o "$out/vnprobe.exe" \
  -lole32 -loleaut32 -luuid -lstrmiids -ldxguid -ld3d9 -lmfplat -lmf -lmfreadwrite -lmfplay -lmfuuid \
  -lwinmm -lmsacm32 -lvfw32 -ldsound -lopengl32 -lgdi32 -lmsimg32 -luser32 -lshell32 -lpropsys
i686-w64-mingw32-strip "$out/vnprobe.exe"

# Disc-swap helper for the virtual CD drive (VirtualDiscs.kt); installed next to vnprobe.exe.
i686-w64-mingw32-gcc -O2 -mwindows -static -Wall "$here"/vndisc/vndisc.c -o "$out/vndisc.exe"
i686-w64-mingw32-strip "$out/vndisc.exe"

# Test clips come from media.sh (needs ffmpeg); CI caches them. Skipped when already present.
if [ ! -f "$out/media/.complete" ]; then
  bash "$here/media.sh" "$out/media"
fi

cat > "$out/README.txt" <<'EOF'
VNprobe - tests the Windows APIs visual novels use (movies, audio, graphics, fonts, locale,
display modes) inside Wine and writes vnprobe-log.txt to D:\ (the Android Download folder),
or next to vnprobe.exe if there is no D: drive. Takes about 5 minutes; windows will open and
close and the screen resolution changes at the end. Send the log file.
Run only some tests: vnprobe.exe ds.play mf.      (prefixes of test ids)
EOF
du -sh "$out"
