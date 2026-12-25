#!/usr/bin/env bash
# Speed loops, thread order and VNprobe's CPU tests on WoWBox64 builds, on a real ARM64 Linux machine (no qemu).
# Usage: arm-run.sh <wine build dir> <dir with the exes> <work dir> <wowbox64.dll> ...
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ "$(uname -m)" = aarch64 ] || { echo "needs an ARM64 machine" >&2; exit 1; }
W=$(cd "$1" && pwd)
exes=$(cd "$2" && pwd)                  # bench.exe, litmus.exe, cpu.exe from build-exes.sh
work=$(mkdir -p "$3" && cd "$3" && pwd); shift 3
export WINEDEBUG=-all WINEPREFIX="$work/pfx" WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"
ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$exes"/*.exe "$c/t/"
# wineboot (not in this Wine) writes the CPU's ID registers to the registry, where WoWBox64 reads its features.
cat > "$work/id.c" <<'C'
#include <stdio.h>
#define R(name, reg) { unsigned long v; __asm__("mrs %0, " reg : "=r"(v)); printf("\"CP " name "\"=hex(b):"); \
  for (int i = 0; i < 8; i++) printf("%02lx%s", v >> (8 * i) & 255, i < 7 ? "," : "\n"); }
int main(void) { R("4030", "ID_AA64ISAR0_EL1") R("4031", "ID_AA64ISAR1_EL1") R("4039", "ID_AA64MMFR1_EL1") R("403A", "S3_0_C0_C7_2") }
C
gcc "$work/id.c" -o "$work/id"
{ printf 'WINE REGISTRY Version 2\n;; All keys relative to REGISTRY\\\\Machine\n\n#arch=win64\n\n[Hardware\\\\Description\\\\System\\\\CentralProcessor\\\\0] 1700000000\n'; "$work/id"; } > "$WINEPREFIX/system.reg"
cat "$WINEPREFIX/system.reg"
"$W/server/wineserver" -p60
trap '"$W/server/wineserver" -k || true' EXIT
run() { timeout -k 5 "$1" "$W/loader/wine" "C:\\t\\$2" ${3:-} 2>/dev/null | tr -d '\r' || true; }

# What the app sends for "Performance (TSO)" (Box64PresetManager, WowBox64Env); STRONGMEM varies below (1a0: 1 with ALIGNMENT=0).
export BOX64_DYNAREC_SAFEFLAGS=1. BOX64_DYNAREC_FASTNAN=1. BOX64_DYNAREC_FASTROUND=1. BOX64_DYNAREC_X87DOUBLE=1. \
  BOX64_DYNAREC_BIGBLOCK=3. BOX64_DYNAREC_FORWARD=512. BOX64_DYNAREC_CALLRET=0. BOX64_DYNAREC_WAIT=1. BOX64_AVX=0. BOX64_MMAP32=1.
cp "$1" "$c/windows/system32/xtajit.dll"
for dll in "$@"; do cp "$dll" "$c/windows/system32/xtajit.dll"; echo "log $(basename "$dll" .dll)"; BOX64_LOG=1. BOX64_NOBANNER=0. timeout 60 "$W/loader/wine" 'C:\t\cpu.exe' cpu.unaligned 2>&1 | tr -d '\r' | head -40; done
lscpu | grep -E "Model name|^CPU\(s\)" || true
for round in 1 2 3; do
  for dll in "$@"; do
    cp "$dll" "$c/windows/system32/xtajit.dll"
    for s in 0 1 2 3 1a0; do
      export BOX64_DYNAREC_STRONGMEM=${s%a0}. BOX64_DYNAREC_ALIGNMENT=1.; case $s in *a0) export BOX64_DYNAREC_ALIGNMENT=0.;; esac
      echo "bench $(basename "$dll" .dll) strongmem=$s round=$round $(run 200 bench.exe | tr '\n' ' ')"
    done
  done
done
for dll in "$@"; do
  cp "$dll" "$c/windows/system32/xtajit.dll"
  for s in 0 1 2 3 1a0; do
    export BOX64_DYNAREC_STRONGMEM=${s%a0}. BOX64_DYNAREC_ALIGNMENT=1.; case $s in *a0) export BOX64_DYNAREC_ALIGNMENT=0.;; esac
    echo "order $(basename "$dll" .dll) strongmem=$s $(run 60 litmus.exe 8 | tr '\n' ' ')"
  done
  # ALIGNMENT=0 is what the app sends; 1 has blocks rebuilt after a misaligned ordered access.
  for a in 0 1; do
    export BOX64_DYNAREC_STRONGMEM=1. BOX64_DYNAREC_ALIGNMENT=$a.
    for t in $(run 60 cpu.exe); do
      out=$(run 60 cpu.exe "$t" | grep '^\[[PWFIS]' || true)
      echo "cpu $(basename "$dll" .dll) alignment=$a ${out:-[CRASH/HANG] $t}"
    done
    ok=0; for i in $(seq 20); do run 60 cpu.exe cpu.unaligned_threads | grep -q PASS && ok=$((ok + 1)); done
    echo "cpu $(basename "$dll" .dll) alignment=$a cpu.unaligned_threads passed $ok of 20"
  done
done

# What single settings cost or save, and which CPU tests they change (last DLL only).
export BOX64_DYNAREC_ALIGNMENT=0.
base=$(for t in $(run 60 cpu.exe); do run 60 cpu.exe "$t" | grep '^\[[PWFIS]' | cut -d' ' -f1,2; done)
for set in NONE=0 X87DOUBLE=2 FASTROUND=0 FASTROUND=2 FASTNAN=0 SAFEFLAGS=0 SAFEFLAGS=2 CALLRET=1 CALLRET=2 BIGBLOCK=2 FORWARD=1024 WEAKBARRIER=0 NATIVEFLAGS=0; do
  for round in 1 2; do echo "set $set round=$round $(export "BOX64_DYNAREC_$set."; run 200 bench.exe | tr '\n' ' ')"; done
  now=$(export "BOX64_DYNAREC_$set."; for t in $(run 60 cpu.exe); do o=$(run 60 cpu.exe "$t" | grep '^\[[PWFIS]' | cut -d' ' -f1,2); echo "${o:-[CRASH] $t}"; done)
  diff <(echo "$base") <(echo "$now") | sed -n "s/^> /change $set /p" || true
done
