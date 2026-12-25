#!/usr/bin/env bash
<<<<<<< HEAD
# Builds bench.exe, litmus.exe, cpu.exe, seh-first.exe and suspend.exe for arm-run.sh with GCC (Clang turns MMX code into SSE2). Usage: build-exes.sh <out dir>
=======
# Builds bench.exe, litmus.exe, cpu.exe, seh-first.exe, suspend.exe, smcthreads.exe and faultregs.exe for arm-run.sh
# with GCC (Clang turns MMX code into SSE2). Usage: build-exes.sh <out dir>
>>>>>>> fix/box-smc
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; out=$1; mkdir -p "$out"
i686-w64-mingw32-gcc -O2 -march=i686 -mmmx -mfpmath=387 -fno-tree-vectorize -static "$here/bench.c" -o "$out/bench.exe"
i686-w64-mingw32-gcc -O2 -march=i686 -static "$here/litmus.c" -o "$out/litmus.exe"
i686-w64-mingw32-g++ -O2 -std=gnu++17 -D__USE_MINGW_ANSI_STDIO=1 -mconsole -static -I"$here/../../vnprobe" "$here/runner.cpp" \
  "$here"/../../vnprobe/cpu_tests.cpp "$here"/../../vnprobe/cpu_x87_tests.cpp -o "$out/cpu.exe"
i686-w64-mingw32-gcc -O1 "$here/seh-first.c" -o "$out/seh-first.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/suspend.c" -o "$out/suspend.exe"
<<<<<<< HEAD
=======
i686-w64-mingw32-gcc -O1 -march=i686 -msse2 -static "$here/smcthreads.c" -o "$out/smcthreads.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/faultregs.c" -o "$out/faultregs.exe"
>>>>>>> fix/box-smc
