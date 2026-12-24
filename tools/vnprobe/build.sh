#!/usr/bin/env bash
# Builds VNprobe (32-bit Windows exe, like most VNs, plus vnprobe64.exe) and generates its test clips.
# Needs: g++-mingw-w64-i686, g++-mingw-w64-x86-64, ffmpeg (with libx264, libmp3lame, libtheora, libvorbis).
# Usage: tools/vnprobe/build.sh <output dir>   (default: build/vnprobe)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:-$here/../../build/vnprobe}"
mkdir -p "$out/media"

flags=(-O2 -std=gnu++17 -municode -mwindows -D__USE_MINGW_ANSI_STDIO=1 -static -static-libgcc -static-libstdc++
       -Wall -Wno-unused-function -Wno-missing-field-initializers)
libs=(-lole32 -loleaut32 -luuid -lstrmiids -ldxguid -ld3d9 -lmfplat -lmf -lmfreadwrite -lmfplay -lmfuuid
      -lwinmm -lmsacm32 -lvfw32 -ldsound -lopengl32 -lgdi32 -lmsimg32 -luser32 -lshell32 -lpropsys)
i686-w64-mingw32-g++ "${flags[@]}" -Wl,--large-address-aware "$here"/*.cpp -o "$out/vnprobe.exe" "${libs[@]}"
i686-w64-mingw32-strip "$out/vnprobe.exe"
# Same probe as a 64-bit exe (64-bit games run through Wine's arm64ec/x86_64 path, not wow64).
x86_64-w64-mingw32-g++ "${flags[@]}" "$here"/*.cpp -o "$out/vnprobe64.exe" "${libs[@]}"
x86_64-w64-mingw32-strip "$out/vnprobe64.exe"

# Disc-swap helper for the virtual CD drive (VirtualDiscs.kt); installed next to vnprobe.exe.
i686-w64-mingw32-gcc -O2 -mwindows -static -Wall "$here"/vndisc/vndisc.c -o "$out/vndisc.exe"
i686-w64-mingw32-strip "$out/vndisc.exe"

# Guest -> Android clipboard (GuestClipboard.java); installed next to vndisc.exe.
i686-w64-mingw32-gcc -Os -municode -mwindows -static -Wall "$here"/vnclip/vnclip.c -o "$out/vnclip.exe" -lws2_32
i686-w64-mingw32-strip "$out/vnclip.exe"

# Documents Wine cannot show (GuestFiles.kt); installed next to vnclip.exe.
i686-w64-mingw32-gcc -Os -municode -mwindows -static -Wall "$here"/vnopen/vnopen.c -o "$out/vnopen.exe" -lws2_32 -lshell32 -lshlwapi
i686-w64-mingw32-strip "$out/vnopen.exe"

# Test clips come from media.sh (needs ffmpeg); CI caches them. Skipped when already present
# or with VNPROBE_NO_MEDIA=1 (compile check only).
if [ "${VNPROBE_NO_MEDIA:-0}" != 1 ] && [ ! -f "$out/media/.complete" ]; then
  bash "$here/media.sh" "$out/media"
fi

cat > "$out/README.txt" <<'EOF'
VNprobe - tests the Windows APIs visual novels use (movies, audio, graphics, fonts, locale,
display modes) inside Wine and writes vnprobe-log.txt to D:\ (the Android Download folder),
or next to vnprobe.exe if there is no D: drive. Takes about 5 minutes; windows will open and
close and the screen resolution changes at the end. Send the log file.
Run only some tests: vnprobe.exe ds.play mf.      (prefixes of test ids)
Frame pacing / timers only (~1 min): vnprobe.exe timing.
vnprobe64.exe is the same probe as a 64-bit program (for 64-bit games); it writes vnprobe64-log.txt.
EOF
du -sh "$out"
