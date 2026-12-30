#!/usr/bin/env bash
# Builds our test programs into $1. Needs gcc-mingw-w64-i686 and gcc-mingw-w64-x86-64.
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd)/testwin.c"; out="$1"; mkdir -p "$out"
flags="-O2 -s -mwindows -static"
i686-w64-mingw32-gcc $flags "$src" -o "$out/vntest32.exe" -lgdi32 -luser32
x86_64-w64-mingw32-gcc $flags "$src" -o "$out/vntest64.exe" -lgdi32 -luser32
i686-w64-mingw32-gcc $flags -DWITH_D3D9 "$src" -o "$out/vntestd3d.exe" -ld3d9 -lgdi32 -luser32
# The stand-in X client of the game screen tests, a static x86_64 Android program.
ndk="${ANDROID_NDK_ROOT:-${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-}}}"
cc=$(ls "$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/x86_64-linux-android28-clang 2>/dev/null || true)
if [ -n "$cc" ]; then
  "$cc" -O2 -s -static -Wall "$(dirname "$src")/xclient.c" -o "$out/vnxtest.exe"
else
  echo "no Android NDK: vnxtest.exe not built, the X server steps will be skipped"
fi
