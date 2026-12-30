#!/usr/bin/env bash
# Builds our test programs into $1. Needs gcc-mingw-w64-i686 and gcc-mingw-w64-x86-64.
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)/testwin.c"; out="$1"; mkdir -p "$out"
flags="-O2 -s -mwindows -static"
i686-w64-mingw32-gcc $flags "$src" -o "$out/vntest32.exe" -lgdi32 -luser32
x86_64-w64-mingw32-gcc $flags "$src" -o "$out/vntest64.exe" -lgdi32 -luser32
i686-w64-mingw32-gcc $flags -DWITH_D3D9 "$src" -o "$out/vntestd3d.exe" -ld3d9 -lgdi32 -luser32
