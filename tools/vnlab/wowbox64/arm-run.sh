#!/usr/bin/env bash
# Speed loops, thread order and VNprobe's CPU tests on WoWBox64 builds, on a real ARM64 Linux machine (no qemu).
# Usage: arm-run.sh <wine build dir> <llvm-mingw bin dir> <work dir> <wowbox64.dll> ...
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ "$(uname -m)" = aarch64 ] || { echo "needs an ARM64 machine" >&2; exit 1; }
W=$(cd "$1" && pwd); cc="$2/i686-w64-mingw32"
work=$(mkdir -p "$3" && cd "$3" && pwd); shift 3
"$cc-clang" -O2 -march=i686 -mmmx -mfpmath=387 -fno-vectorize -fno-slp-vectorize -static "$here/bench.c" -o "$work/bench.exe"
"$cc-clang" -O2 -march=i686 -static "$here/litmus.c" -o "$work/litmus.exe"
"$cc-clang++" -O2 -std=gnu++17 -D__USE_MINGW_ANSI_STDIO=1 -mconsole -static -I"$here/../../vnprobe" "$here/runner.cpp" \
  "$here"/../../vnprobe/cpu_tests.cpp "$here"/../../vnprobe/cpu_x87_tests.cpp -o "$work/cpu.exe"
export WINEDEBUG=-all WINEPREFIX="$work/pfx" WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"
ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$work"/*.exe "$c/t/"
"$W/server/wineserver" -p60
trap '"$W/server/wineserver" -k || true' EXIT
run() { timeout -k 5 "$1" "$W/loader/wine" "C:\\t\\$2" ${3:-} 2>/dev/null | tr -d '\r' || true; }

# What the app sends for "Performance (TSO)" (Box64PresetManager, WowBox64Env); STRONGMEM varies below.
export BOX64_DYNAREC_SAFEFLAGS=1. BOX64_DYNAREC_FASTNAN=1. BOX64_DYNAREC_FASTROUND=1. BOX64_DYNAREC_X87DOUBLE=1. \
  BOX64_DYNAREC_BIGBLOCK=3. BOX64_DYNAREC_FORWARD=512. BOX64_DYNAREC_CALLRET=0. BOX64_DYNAREC_WAIT=1. BOX64_AVX=0. BOX64_MMAP32=1.
lscpu | grep -E "Model name|^CPU\(s\)" || true
for round in 1 2 3; do
  for dll in "$@"; do
    cp "$dll" "$c/windows/system32/xtajit.dll"
    for s in 0 1 2 3; do
      export BOX64_DYNAREC_STRONGMEM=$s.
      echo "bench $(basename "$dll" .dll) strongmem=$s round=$round $(run 200 bench.exe | tr '\n' ' ')"
    done
  done
done
for dll in "$@"; do
  cp "$dll" "$c/windows/system32/xtajit.dll"
  for s in 0 1 2 3; do
    export BOX64_DYNAREC_STRONGMEM=$s.
    echo "order $(basename "$dll" .dll) strongmem=$s $(run 60 litmus.exe 8 | tr '\n' ' ')"
  done
  export BOX64_DYNAREC_STRONGMEM=1.
  for t in $(run 60 cpu.exe); do
    out=$(run 30 cpu.exe "$t" | grep '^\[[PWFIS]' || true)
    echo "cpu $(basename "$dll" .dll) ${out:-[CRASH/HANG] $t}"
  done
done
