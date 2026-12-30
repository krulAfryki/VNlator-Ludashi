#!/usr/bin/env bash
# Builds bench.exe, litmus.exe, cpu.exe, seh-first.exe, suspend.exe, smcthreads.exe,
# faultregs.exe, rep.exe, movs.exe, exc.exe, syswrite.exe, smcret.exe, locklit.exe, lockx.exe, vnk.exe, unal.exe, fuzz.exe, join.exe, fpu.exe, lock16.exe, fsmoffs.exe, joinflags.exe,
# faultfpu.exe and fist.exe for arm-run.sh
# with GCC (Clang turns MMX code into SSE2). Usage: build-exes.sh <out dir>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; out=$1; mkdir -p "$out"
i686-w64-mingw32-gcc -O2 -march=i686 -mmmx -mfpmath=387 -fno-tree-vectorize -static "$here/bench.c" -o "$out/bench.exe"
i686-w64-mingw32-gcc -O2 -march=i686 -static "$here/litmus.c" -o "$out/litmus.exe"
i686-w64-mingw32-g++ -O2 -std=gnu++17 -D__USE_MINGW_ANSI_STDIO=1 -mconsole -static -I"$here/../../vnprobe" "$here/runner.cpp" \
  "$here"/../../vnprobe/cpu_tests.cpp "$here"/../../vnprobe/cpu_x87_tests.cpp -o "$out/cpu.exe"
i686-w64-mingw32-gcc -O1 "$here/seh-first.c" -o "$out/seh-first.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/suspend.c" -o "$out/suspend.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -msse2 -static "$here/smcthreads.c" -o "$out/smcthreads.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/faultregs.c" -o "$out/faultregs.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/rep.c" -o "$out/rep.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/movs.c" -o "$out/movs.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/exc.c" -o "$out/exc.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/syswrite.c" -o "$out/syswrite.exe" -lgdi32
i686-w64-mingw32-gcc -O2 -march=i686 -static "$here/locklit.c" -o "$out/locklit.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/lockx.c" -o "$out/lockx.exe"
i686-w64-mingw32-gcc -O2 -march=i686 -mfpmath=387 -fno-tree-vectorize -static "$here/vnk.c" -o "$out/vnk.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/smcret.c" -o "$out/smcret.exe"
i686-w64-mingw32-gcc -O2 -march=i686 -msse2 -mfpmath=sse -mstackrealign -static "$here/fuzz.c" -o "$out/fuzz.exe"
i686-w64-mingw32-gcc -O1 -march=i686 -msse2 -static "$here/join.c" -o "$out/join.exe"
for t in fpu lock16 fsmoffs joinflags faultfpu fist; do
  i686-w64-mingw32-gcc -O1 -march=i686 -static "$here/$t.c" -o "$out/$t.exe"
done
gen=$(mktemp -d)                        # unal.c is large and generated
(cd "$gen" && python3 -I "$here/unal/gen.py" > unal.c)
for f in "$gen/unal.c" "$here/unal/main.c"; do
  i686-w64-mingw32-gcc -O1 -march=i686 -msse3 -I"$here/unal" -I"$gen" -c "$f" -o "$gen/$(basename "$f" .c).o"
done
i686-w64-mingw32-gcc -static "$gen/main.o" "$gen/unal.o" -o "$out/unal.exe"
rm -r "$gen"
