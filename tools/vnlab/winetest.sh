#!/usr/bin/env bash
# Builds Wine 11.9's own conformance tests (with our wine-patches applied) as i386 executables and
# runs them in a lab prefix on a private Xvfb, then summarizes failures and todo_wine counts.
#
#   winetest.sh [options] <dll> [test ...]      e.g. winetest.sh quartz filtergraph vmr7
#   winetest.sh --list <dll>                    list the test units of <dll>
#
#   --vanilla         run against pristine Wine 11.9 (copy /opt/vnlab/wine-vanilla) instead of the
#                     patched lab install: compare the two to see what a patch changes
#   --wine NAME|DIR   run against another install (e.g. a private apply-patches.sh --clone NAME)
#   --no-apply        do not rebuild/re-overlay our patched DLLs first (default: apply-patches.sh runs,
#                     incremental, so the install matches the patches in this checkout)
#   --no-build        do not rebuild the test executable
#   --prefix NAME     prefix (default "winetest", a plain prefix without the VN settings;
#                     --vn-prefix uses "winetest-vn" with fonts/replacements/desktop like the app)
#   --timeout SEC     per test unit (default 180); a hung unit is killed and reported as TIMEOUT
#   --winedebug STR   WINEDEBUG for the tests (default -all: only test output)
#   --windows         WINETEST_PLATFORM=windows: todo_wine checks count as normal checks, so every
#                     Wine-vs-Windows difference is printed as "Test failed" with its line
#   --locale ja|en    as run.sh (default en)
#   --results DIR     default /opt/vnlab/var/winetest/<dll>-<time>
#   --env VAR=VALUE   extra environment (repeatable)
#
# Output: <results>/<test>.log per unit, summary.txt (table: exit, executed, todo, failures, skipped,
# then the failure / todo-success lines and the todo locations), printed at the end.
# Legend: "todo" = todo_wine checks that failed as expected (known Wine bugs); "failures" include
# "Test succeeded inside todo block" (a todo_wine that now passes: remove the todo_wine).
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"

dll=""; tests=(); list=0; vanilla=0; winearg=""; apply=1; build=1; prefix=winetest; vn=0
per=180; winedebug=-all; platform=""; locale=en; results=""; extra_env=()
while [ $# -gt 0 ]; do
    case "$1" in
        --list) list=1 ;;
        --vanilla) vanilla=1 ;;
        --wine) winearg="$2"; shift ;;
        --no-apply) apply=0 ;;
        --no-build) build=0 ;;
        --prefix) prefix="$2"; shift ;;
        --vn-prefix) vn=1; prefix=winetest-vn ;;
        --timeout) per="$2"; shift ;;
        --winedebug) winedebug="$2"; shift ;;
        --windows) platform=windows ;;
        --locale) locale="$2"; shift ;;
        --results) results="$2"; shift ;;
        --env) extra_env+=("$2"); shift ;;
        -h|--help) sed -n '2,29p' "$0"; exit 0 ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) if [ -z "$dll" ]; then dll="${1%.dll}"; else tests+=("$1"); fi ;;
    esac
    shift
done
[ -n "$dll" ] || { sed -n '2,6p' "$0"; exit 2; }
bld="$VNLAB/build/i386-tests"
exe="$bld/dlls/$dll/tests/i386-windows/${dll}_test.exe"
[ -d "$VNLAB_SRC/dlls/$dll/tests" ] || [ ! -d "$VNLAB_SRC/.git" ] || { echo "Wine has no tests for $dll (dlls/$dll/tests)" >&2; exit 2; }

if [ "$vanilla" = 1 ]; then wine="$(vnlab_lock; vnlab_make_clone vanilla)"; apply=0
else wine="$(vnlab_wine_dir "$winearg")"; fi

if [ "$build" = 1 ]; then
    (
        vnlab_lock
        vnlab_prepare_src > /dev/null
        vnlab_configure "$bld" || exit 1
        echo "Building $dll tests..."
        make -C "$bld" -j"$VNLAB_JOBS" "dlls/$dll/tests/i386-windows/${dll}_test.exe" > "$bld/make-$dll-test.log" 2>&1 \
            || { tail -30 "$bld/make-$dll-test.log"; echo "build failed: $bld/make-$dll-test.log" >&2; exit 1; }
    ) || exit 1
fi
[ -f "$exe" ] || { echo "no test executable $exe" >&2; exit 1; }

if [ "$apply" = 1 ]; then
    if [ -n "$winearg" ]; then "$here/apply-patches.sh" --wine "$wine" > /dev/null || exit 1
    else "$here/apply-patches.sh" > /dev/null || exit 1; fi
fi

pfx="$VNLAB_TMP/prefixes/$prefix"
if [ ! -f "$pfx/.vnlab-prefix" ]; then
    if [ "$vn" = 1 ]; then "$here/prefix.sh" "$prefix" --wine "$wine" || exit 1
    else "$here/prefix.sh" "$prefix" --plain --wine "$wine" || exit 1; fi
fi
case "$locale" in ja) LOC=ja_JP.UTF-8 ;; en) LOC=en_US.UTF-8 ;; *) LOC="$locale" ;; esac
export LC_ALL="$LOC" LANG="$LOC"
vnlab_wine_env "$pfx" "$wine"
export WINEDEBUG="$winedebug" WINETEST_COLOR=0 WINETEST_REPORT_SUCCESS=0
[ -n "$platform" ] && export WINETEST_PLATFORM="$platform"
[ "$vn" = 1 ] && vnlab_isolate_fonts
for e in "${extra_env[@]}"; do export "$e"; done

if [ "$list" = 1 ]; then
    WINEDEBUG=-all wine "$exe" --list 2>/dev/null | sed -n 's/^    //p'
    wineserver -k 2>/dev/null; exit 0
fi
[ ${#tests[@]} -gt 0 ] || mapfile -t tests < <(WINEDEBUG=-all wine "$exe" --list 2>/dev/null | sed -n 's/^    //p' | tr -d '\r')
wineserver -w

results="${results:-$VNLAB_TMP/winetest/$dll-$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$results/run"
exec 8>"$pfx/.vnlab-run.lock"
flock -n 8 || { echo "prefix $prefix is in use by another run" >&2; exit 1; }
trap 'vnlab_cleanup' EXIT
trap 'exit 130' INT TERM
vnlab_start_x "$results/run" 1280x720 || exit 1
vnlab_start_pulse "$results/run" || exit 1

patched=""
for f in "$VNLAB/wine-orig/i386-windows/"*.dll; do
    [ -e "$f" ] || continue
    cmp -s "$f" "$wine/lib/wine/i386-windows/$(basename "$f")" || patched="$patched $(basename "$f" .dll)"
done
{
    echo "winetest $dll: ${#tests[@]} unit(s), wine $wine, prefix $pfx"
    echo "patched i386 DLLs:${patched:- none}${platform:+  WINETEST_PLATFORM=$platform}  locale $LOC  WINEDEBUG $WINEDEBUG"
    printf '%-24s %-8s %6s %5s %6s %6s %5s\n' unit exit tests todo fail skip sec
} > "$results/summary.txt"
tot=(0 0 0 0)
for t in "${tests[@]}"; do
    s=$(date +%s)
    timeout -k 5 "$per" wine "$exe" "$t" > "$results/$t.log" 2>&1
    rc=$?
    if [ $rc = 124 ] || [ $rc = 137 ]; then rc=TIMEOUT; wineserver -k 2>/dev/null; fi
    wineserver -w
    read -r n td fl sk < <(grep -aE ' tests executed \(' "$results/$t.log" | sed -E \
        's/.* ([0-9]+) tests executed \(([0-9]+) marked as todo, [0-9]+ as flaky, ([0-9]+) failures?\), ([0-9]+) skipped.*/\1 \2 \3 \4/' \
        | awk '{a+=$1;b+=$2;c+=$3;d+=$4} END{print a+0,b+0,c+0,d+0}')
    tot=($((tot[0]+n)) $((tot[1]+td)) $((tot[2]+fl)) $((tot[3]+sk)))
    printf '%-24s %-8s %6s %5s %6s %6s %5s\n' "$t" "$rc" "$n" "$td" "$fl" "$sk" "$(( $(date +%s) - s ))" | tee -a "$results/summary.txt"
done
{
    printf '%-24s %-8s %6s %5s %6s %6s\n' TOTAL "" "${tot[0]}" "${tot[1]}" "${tot[2]}" "${tot[3]}"
    echo
    echo "== failures (Test failed / succeeded inside todo / unhandled exceptions), first 60 =="
    grep -aHE 'Test failed|succeeded inside todo|unhandled exception|Unhandled exception|crashed|timeout' "$results"/*.log \
        | sed "s|^$results/||" | head -60
    echo
    echo "== todo_wine locations (count file:line), first 40 =="
    grep -ahoE '[A-Za-z0-9_]+\.c:[0-9]+: Test marked todo' "$results"/*.log | sed 's/: Test marked todo//' \
        | sort | uniq -c | sort -rn | head -40
    echo
    echo "logs: $results/<unit>.log"
} >> "$results/summary.txt"
sed -n '/^TOTAL/,$p' "$results/summary.txt"
echo "summary: $results/summary.txt"
