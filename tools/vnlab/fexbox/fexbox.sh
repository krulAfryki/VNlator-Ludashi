#!/usr/bin/env bash
# FEXCore and WoWBox64, as the app sets them, on one ARM64 machine: the same ARM64 Wine 11.9, the same 32-bit programs.
# Usage: fexbox.sh <wine build dir> <dir with the programs> <dir with fex.dll vn045.dll vnx87.dll stock044.dll> <work dir> speed
#        fexbox.sh ... <work dir> correct <config>...          (configs: env.sh)
# speed prints "speed <config> <round> <what> <values>", correct prints "test <config> <name> PASS|FAIL|INFO <detail>".
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; wb="$here/../wowbox64"
[ "$(uname -m)" = aarch64 ] || { echo "needs an ARM64 machine" >&2; exit 1; }
W=$(cd "$1" && pwd); exes=$(cd "$2" && pwd); dlls=$(cd "$3" && pwd); work=$(mkdir -p "$4" && cd "$4" && pwd); what=$5; shift 5
. "$here/env.sh"
export WINEDEBUG=-all WINEPREFIX="$work/pfx" WINEDLLOVERRIDES="winemenubuilder.exe=d;mscoree=d;mshtml=d"
c="$WINEPREFIX/drive_c"
mkdir -p "$c/windows/system32" "$c/windows/syswow64" "$c/t" "$WINEPREFIX/dosdevices"
ln -sfn ../drive_c "$WINEPREFIX/dosdevices/c:"; ln -sfn / "$WINEPREFIX/dosdevices/z:"
for d in "$W"/dlls/*/aarch64-windows/*.dll; do cp "$d" "$c/windows/system32/"; done
for d in "$W"/dlls/*/i386-windows/*.dll; do cp "$d" "$c/windows/syswow64/"; done
cp "$exes"/*.exe "$c/t/"
# wineboot (not in this Wine) writes the CPU's ID registers to the registry, where both emulators read the features.
gcc -O1 "$here/idregs.c" -o "$work/idregs" || exit 1
{ printf 'WINE REGISTRY Version 2\n;; All keys relative to REGISTRY\\\\Machine\n\n#arch=win64\n\n[Hardware\\\\Description\\\\System\\\\CentralProcessor\\\\0] 1700000000\n'; "$work/idregs"; } > "$WINEPREFIX/system.reg"
cat "$WINEPREFIX/system.reg"
renice -n 5 $$ > /dev/null
server() { "$W/server/wineserver" -p60; }
kill_wine() { "$W/server/wineserver" -k 2>/dev/null || true; sleep 1; server; }
free_mb() { awk '/^MemAvailable/{print int($2 / 1024)}' /proc/meminfo; }
( while sleep 2; do
    if [ "$(free_mb)" -lt 1024 ]; then echo "LOW MEMORY $(cat "$work/phase" 2>/dev/null)"; "$W/server/wineserver" -k; sleep 5; server; fi
  done ) &
watchdog=$!
trap 'kill $watchdog 2>/dev/null; "$W/server/wineserver" -k 2>/dev/null || true' EXIT
server

# use <config>: its variables and its DLL as the 32-bit CPU of Wine
use() {
  emulator_env "$1" || exit 1
  cp "$dlls/$dll_name.dll" "$c/windows/system32/xtajit.dll"
  echo "$1" > "$work/phase"
}
run() { local t=$1 exe=$2; shift 2; timeout -k 5 "$t" "$W/loader/wine" "C:\\t\\$exe" "$@" 2>/dev/null | tr -d '\r' || true; }
now() { date +%s%N; }

# peak and current resident memory (MB) of the process that runs $1, while it waits
memory() {
  : > "$work/mem.out"
  "$W/loader/wine" "C:\\t\\$1.exe" 8000 > "$work/mem.out" 2>/dev/null &
  local job=$! i pid=
  for i in $(seq 100); do grep -q . "$work/mem.out" && break; sleep 0.2; done
  sleep 0.5
  pid=$(pgrep -f "t.$1\.exe 8000" | while read -r p; do echo "$(awk '/^VmRSS/{print $2}' /proc/$p/status 2>/dev/null) $p"; done | sort -rn | awk 'NR==1{print $2}')
  [ -n "$pid" ] && awk '/^VmHWM/{h=$2} /^VmRSS/{r=$2} END{printf "peak=%.0f now=%.0f", h/1024, r/1024}' "/proc/$pid/status"
  kill_wine; wait $job 2>/dev/null
}

if [ "$what" = speed ]; then
  native() { gcc -O2 -march=armv8.2-a -fno-tree-vectorize "$wb/vnk.c" -o "$work/vnk"; }
  native || exit 1
  gcc -O2 -march=armv8.2-a -fno-tree-vectorize -fno-math-errno "$here/x87k.c" -o "$work/x87k" || exit 1
  gcc -O2 -march=armv8.5-a "$here/x87seq.c" -o "$work/x87seq" || exit 1
  lscpu | grep -E "Model name" || true
  for round in 1 2 3; do
    echo "speed native $round vnk $("$work/vnk" | tr '\n' ' ')"
    echo "speed native $round x87k $("$work/x87k" | tr '\n' ' ')"
    echo "speed native $round x87seq $("$work/x87seq" | tr '\n' ' ')"
    for cfg in $CONFIGS; do
      use "$cfg"
      kill_wine
      run 60 hello.exe > /dev/null                                     # the DLLs are in the page cache after this
      starts=
      for i in 1 2 3 4 5 6 7; do
        a=$(now); run 60 hello.exe > /dev/null; b=$(now); starts="$starts $(( (b - a) / 1000000 ))"
      done
      echo "speed $cfg $round start-ms$starts"
      for i in 1 2 3; do echo "speed $cfg $round $(run 120 cold.exe)"; done
      echo "speed $cfg $round vnk $(run 400 vnk.exe | tr '\n' ' ')"
      echo "speed $cfg $round x87k $(run 400 x87k.exe | tr '\n' ' ')"
      echo "speed $cfg $round bench $(run 400 bench.exe | tr '\n' ' ')"
      echo "speed $cfg $round memory-hello $(memory hello)"
      echo "speed $cfg $round memory-cold $(memory cold)"
    done
  done
  exit 0
fi

# correct: every test with one config at a time
result() { echo "test $cfg $1 $2 ${3:-}"; }
summary() {     # summary <name> <output>: programs that end with "<name>: PASS n" or "<name>: FAIL n"
  local line bad
  line=$(printf '%s\n' "$2" | grep -E "^$1: " | tail -1)
  bad=$(printf '%s\n' "$2" | grep -E "^(BAD|FAIL|HANG|EXCEPTION)" | head -5 | tr '\n' ';')
  case $line in
    *": PASS"*|*": 0 failed"*) result "$1" PASS "${line#*: }";;
    "") result "$1" FAIL "no answer (crash or hang) $bad";;
    *) result "$1" FAIL "${line#*: } $bad";;
  esac
}
for cfg in "$@"; do
  use "$cfg"
  kill_wine
  result probe INFO "$(run 60 probe.exe)"
  # cpu.* and seh.* of VNprobe (the parts that need no screen and test the CPU)
  list=$(run 60 cpu.exe)
  [ -n "$list" ] || result cpu FAIL "does not start"
  for t in $list; do
    out=$(run 60 cpu.exe "$t" | grep '^\[' | head -1)
    case $out in
      "[PASS]"*) result "$t" PASS;;
      "") result "$t" FAIL "crash or hang";;
      "[WARN]"*|"[INFO]"*|"[SKIP]"*) result "$t" INFO "$out";;
      *) result "$t" FAIL "$out";;
    esac
  done
  ok=0; for i in 1 2 3 4 5; do run 60 cpu.exe cpu.unaligned_threads | grep -q PASS && ok=$((ok + 1)); done
  [ $ok = 5 ] && result unaligned-threads-5x PASS || result unaligned-threads-5x FAIL "passed $ok of 5"
  n=$(run 60 seh-first.exe | grep -cE 'handler|round')
  [ "$n" = 6 ] && result seh-first PASS || result seh-first FAIL "$n of 6 lines"
  out=$(run 60 faultregs.exe)
  line=$(echo "$out" | grep '^faultregs:')
  case $line in *" 0 failed"*) result faultregs PASS;; "") result faultregs FAIL "no answer";;
    *) result faultregs FAIL "$line $(echo "$out" | grep WRONG | head -4 | tr -s ' ' | tr '\n' ';')";; esac
  summary smcthreads "$(run 900 smcthreads.exe 5)"
  for t in smcret exc syswrite rep movs locklit; do summary $t "$(run 120 $t.exe)"; done
  summary unal "$(run 300 unal.exe)"
  summary join "$(run 60 join.exe)"
  out=$(run 600 suspend.exe 10)
  bad=$(echo "$out" | grep -E '^(DEADLOCK|FAIL)|stale:|waits for ever' | head -5 | tr '\n' ';')
  n=$(echo "$out" | grep -c '^PASS')
  [ "$n" -gt 0 ] && [ -z "$bad" ] && result suspend PASS "$n modes" || result suspend FAIL "${bad:-no answer}"
  for i in 1 2 3; do result "litmus-$i" INFO "$(run 90 litmus.exe 8 | tr '\n' ' ')"; done
  for t in fpu lock16 fsmoffs joinflags faultfpu fist; do
    out=$(run 60 $t.exe)
    n=$(grep -Fxvf <(printf '%s\n' "$out") "$wb/fixed-expected/$t.txt" | wc -l)
    if [ "$n" = 0 ]; then result $t PASS
    else result $t FAIL "$n of $(wc -l < "$wb/fixed-expected/$t.txt") lines of the x86 PC missing, first: $(grep -Fxvf <(printf '%s\n' "$out") "$wb/fixed-expected/$t.txt" | head -2 | tr '\n' ';' | cut -c1-200)"
    fi
  done
  # random x86 code against the x86 PC: seeds that differ. knobs 8 compares everything, 15 leaves out what
  # SAFEFLAGS=1 and FASTROUND may drop (fuzz.py); groups 27 integer, strings, MMX, SSE integer; 4 x87; 32 SSE float
  for k in 8 15; do for g in 27 4 32; do
    out=$(run 120 fuzz.exe run 1 1000 $g $k | grep -v '^done')
    bad=$(echo "$out" | awk '{print $2}' | paste -d' ' - "$here/fuzz-ref/k$k-g$g.txt" | awk '$1 != $2 {printf "%d ", NR}')
    n=$(echo "$bad" | wc -w)
    [ "$n" = 0 ] && result "fuzz-k$k-g$g" PASS || result "fuzz-k$k-g$g" FAIL "$n of 1000 seeds differ: $(echo "$bad" | cut -d' ' -f1-8)"
  done; done
done
