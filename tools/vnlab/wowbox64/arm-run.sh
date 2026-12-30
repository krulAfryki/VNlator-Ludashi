#!/usr/bin/env bash
# Speed loops, thread order, threads that stop each other and VNprobe's CPU tests on WoWBox64 builds, on a real ARM64 Linux machine (no qemu).
# Usage: arm-run.sh <wine build dir> <dir with the exes> <work dir> <wowbox64.dll> ...
# ONLY=stale: suspend gc/nest and smcthreads except on each DLL in turn (see below).
# ONLY=block: only smcthreads' block mode (or BLOCK_MODE) on each DLL, BLOCK_SECONDS (30) per memory kind, RUNS (1) times.
# A HANG is followed by where each stuck thread stands; builds with hang-diag.patch add [DIAG] lines.
# CALLRET=1 or 2 (default 0) sets BOX64_DYNAREC_CALLRET for any of the modes.
# ONLY=tso (about 6 minutes): rep.c, movs.c, exc.c, syswrite.c, smcret.c, locklit.c, lockx.c and unal on each DLL in each memory order; "<test> <dll> <mode>: PASS 0"
# is a pass, FAIL n or "no answer" a failure (patches 0017-0020, 0024, 0032-0034, 0038 and trial/; stock builds fail movs and syswrite; smcret fails with CALLRET=1 and 2).
# ONLY=fuzz (under 5 minutes for one DLL): random x86 code with every preset against values from an x86 PC (below), then
# "test <name> <dll> <preset>: PASS" or FAIL with the number of x86 lines missing (patches 0023-0029 and 0031, fixed-expected/).
# A stock044.dll next to the first DLL gets the same tests; it is expected to fail some.
# Every phase prints free memory and the largest process; below 1 GB free the Windows processes are killed.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ "$(uname -m)" = aarch64 ] || { echo "needs an ARM64 machine" >&2; exit 1; }
W=$(cd "$1" && pwd)
exes=$(cd "$2" && pwd)                  # from build-exes.sh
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
# A test that eats memory or CPU must not take the machine with it: the runner's own processes keep priority, and a
# watchdog ends the Windows processes before memory runs out. (ulimit -v does not go with Wine's reservations.)
renice -n 5 $$ > /dev/null
free_mb() { awk '/^MemAvailable/{print int($2 / 1024)}' /proc/meminfo; }
largest() { ps -eo rss=,args= --sort=-rss | head -1 | awk '{printf "%dMB %s %s %s %s", $1 / 1024, $2, $3, $4, $5}'; }
phase() { echo "$*" > "$work/phase"; echo "phase $* free=$(free_mb)MB largest=$(largest)"; }
echo start > "$work/phase"
( while sleep 2; do
    f=$(free_mb)
    if [ "$f" -lt 1024 ]; then
      echo "LOW MEMORY $(cat "$work/phase") free=${f}MB largest=$(largest)"
      "$W/server/wineserver" -k || true
      sleep 5
      "$W/server/wineserver" -p60 || true
    fi
  done ) &
watchdog=$!
trap 'kill $watchdog 2>/dev/null; "$W/server/wineserver" -k || true' EXIT
run() { timeout -k 5 "$1" "$W/loader/wine" "C:\\t\\$2" ${3:-} 2>/dev/null | tr -d '\r' || true; }

# What the app sends for "Performance (TSO)" (Box64PresetManager, WowBox64Env); STRONGMEM varies below (1a0: 1 with ALIGNMENT=0).
export BOX64_DYNAREC_SAFEFLAGS=1. BOX64_DYNAREC_FASTNAN=1. BOX64_DYNAREC_FASTROUND=1. BOX64_DYNAREC_X87DOUBLE=1. \
  BOX64_DYNAREC_BIGBLOCK=3. BOX64_DYNAREC_FORWARD=512. BOX64_DYNAREC_CALLRET=${CALLRET:-0}. BOX64_DYNAREC_WAIT=1. BOX64_AVX=0. BOX64_MMAP32=1.
cp "$1" "$c/windows/system32/xtajit.dll"
for dll in "$@"; do cp "$dll" "$c/windows/system32/xtajit.dll"; echo "log $(basename "$dll" .dll)"; BOX64_LOG=1. BOX64_NOBANNER=0. timeout 60 "$W/loader/wine" 'C:\t\cpu.exe' cpu.unaligned 2>&1 | tr -d '\r' | head -40; done
lscpu | grep -E "Model name|^CPU\(s\)" || true
grep -m1 "CPU part" /proc/cpuinfo || true

# Memory order: none, loads only, loads and stores (what the app sends, box64/WowBox64Env.java), and the barriers of stock builds.
modes() { case $1 in stock*) echo none barriers;; *) echo none loads full;; esac; }
mode() {
  export BOX64_DYNAREC_ALIGNMENT=0. BOX64_DYNAREC_STRONGMEM=1. BOX64_DYNAREC_ORDER=0.
  case $1 in none) BOX64_DYNAREC_STRONGMEM=0.;; loads) BOX64_DYNAREC_ORDER=1.;; esac
}
if [ "${ONLY:-}" = stale ]; then
  # Stale thread contexts (suspend.c gc and nest) and the exception hang (smcthreads.c except), build by build in turn.
  # BLOCK_SECONDS (10) per suspend mode, RUNS (6) rounds, SMC_RUNS (3) times "except" for 5 s per round.
  for round in $(seq "${RUNS:-6}"); do
    for dll in "$@"; do
      name=$(basename "$dll" .dll)
      cp "$dll" "$c/windows/system32/xtajit.dll"
      phase "$name stale round=$round"
      mode none
      run $((2 * ${BLOCK_SECONDS:-10} + 250)) suspend.exe "${BLOCK_SECONDS:-10} gc nest" | sed "s/^/suspend $name round=$round /"
      mode full
      for i in $(seq "${SMC_RUNS:-3}"); do
        { timeout -k 5 260 "$W/loader/wine" 'C:\t\smcthreads.exe' 5 except 2> "$work/err.log" | tr -d '\r' || true; } \
          | sed "s/^/smc $name round=$round.$i /"
        { grep -a '\[DIAG\]' "$work/err.log" | head -60 | sed "s/^/smc $name round=$round.$i /"; } || true
      done
    done
  done
  phase end
  exit 0
fi
if [ "${ONLY:-}" = block ]; then
  secs=${BLOCK_SECONDS:-30}
  mode full
  for round in $(seq "${RUNS:-1}"); do
    for dll in "$@"; do
      name=$(basename "$dll" .dll)
      cp "$dll" "$c/windows/system32/xtajit.dll"
      phase "$name ${BLOCK_MODE:-block} round=$round"
      # not run(): its stderr is kept for the [DIAG] lines of a build with hang-diag.patch
      { timeout -k 5 $((2 * secs + 250)) "$W/loader/wine" 'C:\t\smcthreads.exe' "$secs" "${BLOCK_MODE:-block}" \
          2> "$work/err.log" | tr -d '\r' || true; } | sed "s/^/smc $name round=$round /"
      { grep -a '\[DIAG\]' "$work/err.log" | head -120 | sed "s/^/smc $name round=$round /"; } || true
    done
  done
  phase end
  exit 0
fi
if [ "${ONLY:-}" = fuzz ]; then
  # Random x86 programs (fuzz.c) with each preset, against values from an x86 PC (fuzz-expected.txt, "fuzz.py expect").
  # "fuzz <dll> <preset>: PASS" or the first seed of each block of 1000 that differs; then on an x86 PC:
  # fuzz.py run --presets <preset> --groups <g> --seeds <first>:1000 <dll>. "join: PASS 0" is patches 0021 and 0022.
  # Each line of fixed-expected/<test>.txt (values of an x86 PC) must be among the lines the test prints.
  fixed() {
    local t out n
    for t in fpu lock16 fsmoffs joinflags faultfpu fist; do
      out=$(run 30 $t.exe)
      n=$(grep -Fxvf <(printf '%s\n' "$out") "$here/fixed-expected/$t.txt" | wc -l) || true
      if [ "$n" = 0 ]; then echo "test $t $1 $2: PASS"
      else echo "test $t $1 $2: FAIL $n of $(wc -l < "$here/fixed-expected/$t.txt")"
        { grep -Fxvf <(printf '%s\n' "$out") "$here/fixed-expected/$t.txt" | head -3 | sed 's/^/  missing /'; } || true
      fi
    done
  }
  stock="$(dirname "$1")/stock044.dll"
  [ -f "$stock" ] && [ "$(basename "$1")" != stock044.dll ] || stock=
  for dll in "$@"; do
    name=$(basename "$dll" .dll)
    cp "$dll" "$c/windows/system32/xtajit.dll"
    for p in tso loads perf inter compat stab; do
      (
        #     SAFEFLAGS FASTNAN FASTROUND BIGBLOCK STRONGMEM FORWARD WAIT MMAP32 ORDER knobs (fuzz.py)
        case $p in
          tso)    set -- 1 1 1 3 1 512 1 1 0 15;;
          loads)  set -- 1 1 1 3 1 512 1 1 1 15;;
          perf)   set -- 1 1 1 3 0 512 1 1 0 15;;
          inter)  set -- 2 1 0 1 0 128 1 1 0 10;;
          compat) set -- 2 0 0 0 1 128 1 0 0 8;;
          stab)   set -- 2 0 0 0 2 128 0 0 0 8;;
        esac
        export BOX64_DYNAREC_ALIGNMENT=0. BOX64_DYNAREC_SAFEFLAGS=$1. BOX64_DYNAREC_FASTNAN=$2. BOX64_DYNAREC_FASTROUND=$3. \
          BOX64_DYNAREC_BIGBLOCK=$4. BOX64_DYNAREC_STRONGMEM=$5. BOX64_DYNAREC_FORWARD=$6. BOX64_DYNAREC_WAIT=$7. \
          BOX64_MMAP32=$8. BOX64_DYNAREC_ORDER=$9.
        knobs=${10}
        phase "$name fuzz $p"
        bad=
        while read -r k g first sum; do
          [ "$k" = "$knobs" ] || continue
          got=$(run 60 fuzz.exe "run $first 1000 $g $k" < /dev/null | grep -v '^done' | md5sum | cut -d' ' -f1)
          [ "$got" = "$sum" ] || bad="$bad groups=$g,first=$first"
        done < "$here/fuzz-expected.txt"
        echo "fuzz $name $p: ${bad:-PASS}"
        fixed "$name" $p
      )
    done
    mode full
    echo "join $name $(run 60 join.exe | tail -4 | tr '\n' ' ')"
  done
  # stock 0.4.4 for comparison, in the presets the app uses most (its memory order is barriers: STRONGMEM=1)
  if [ -n "$stock" ]; then
    cp "$stock" "$c/windows/system32/xtajit.dll"
    for p in perf full; do
      ( export BOX64_DYNAREC_SAFEFLAGS=1. BOX64_DYNAREC_BIGBLOCK=3.
        mode $([ $p = perf ] && echo none || echo full)
        phase "stock044 tests $p"
        fixed stock044 $([ $p = perf ] && echo perf || echo tso) )
    done
  fi
  phase end
  exit 0
fi
if [ "${ONLY:-}" = tso ]; then
  for dll in "$@"; do
    name=$(basename "$dll" .dll)
    cp "$dll" "$c/windows/system32/xtajit.dll"
    for m in $(modes "$name"); do
      mode "$m"
      phase "$name tso $m"
      for t in rep movs exc syswrite smcret locklit lockx unal; do
        out=$(run 90 $t.exe)
        { echo "$out" | grep -E "^(BAD|EXCEPTION)" | head -8; } | sed "s/^/  /" || true
        summary=$(echo "$out" | grep -E "^$t: " | cut -d' ' -f2- || true)
        echo "$t $name $m: ${summary:-no answer}"
      done
    done
  done
  phase end
  exit 0
fi
for round in 1 2; do
  for dll in "$@"; do
    cp "$dll" "$c/windows/system32/xtajit.dll"
    phase "$(basename "$dll" .dll) bench round=$round"
    for m in $(modes "$(basename "$dll")"); do mode "$m"; echo "bench $(basename "$dll" .dll) $m round=$round $(run 200 bench.exe | tr '\n' ' ')"; echo "vnk $(basename "$dll" .dll) $m round=$round $(run 200 vnk.exe | tr '\n' ' ')"; done
  done
done
# Threads that stop each other (suspend.c): a build without patches 0008 and 0009 says DEADLOCK or FAIL.
for dll in "$@"; do
  name=$(basename "$dll" .dll)
  cp "$dll" "$c/windows/system32/xtajit.dll"
  mode none
  phase "$name suspend"
  for i in 1 2 3; do run 600 suspend.exe 10 | sed "s/^/suspend $name round=$i /"; done
done
# Threads that run and rewrite the same code pages (smcthreads.c), and the state exceptions show (faultregs.c).
for dll in "$@"; do
  name=$(basename "$dll" .dll)
  cp "$dll" "$c/windows/system32/xtajit.dll"
  mode full
  phase "$name smcthreads"
  run 900 smcthreads.exe 5 | sed "s/^/smc $name /"
  # stock builds may hang in it and say nothing
  { run 60 faultregs.exe | grep -E "WRONG|faultregs" || echo "no answer"; } | sed "s/^/faultregs $name /"
done
for dll in "$@"; do
  name=$(basename "$dll" .dll)
  cp "$dll" "$c/windows/system32/xtajit.dll"
  for m in $(modes "$name"); do
    mode "$m"
    phase "$name cpu $m"
    echo "cpu $name $m seh-first: $(run 60 seh-first.exe | grep -cE 'handler|round') of 6 lines"
    for i in 1 2 3; do echo "order $name $m $(run 60 litmus.exe 8 | tr '\n' ' ')"; done
    for t in $(run 60 cpu.exe); do
      out=$(run 60 cpu.exe "$t" | grep '^\[[PWFIS]' || true)
      echo "cpu $name $m ${out:-[CRASH/HANG] $t}"
    done
    ok=0; for i in 1 2 3 4 5; do run 60 cpu.exe cpu.unaligned_threads | grep -q PASS && ok=$((ok + 1)); done
    echo "cpu $name $m cpu.unaligned_threads passed $ok of 5"
  done
done
