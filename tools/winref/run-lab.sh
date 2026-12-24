#!/usr/bin/env bash
# Runs the programs of the "Windows reference" workflow (artifact winref-programs) on our patched Wine, so that
# compare.py can put the two side by side. Run it through /opt/labns/run; the lab must have the patches applied.
#   run-lab.sh <programs dir> <results dir> [probes|vnprobe|all]
set -uo pipefail
root="$(cd "$1" && pwd)"; mkdir -p "$2"; out="$(cd "$2" && pwd)"; what="${3:-all}"
. "$(cd "$(dirname "$0")/../vnlab" && pwd)/lib.sh"
export LC_ALL="${WINREF_LOCALE:-en_US.UTF-8}" LANG="${WINREF_LOCALE:-en_US.UTF-8}"
pfx="$VNLAB_TMP/prefixes/winref"
[ -f "$pfx/.vnlab-prefix" ] || "$(dirname "$0")/../vnlab/prefix.sh" winref --desktop 1024x768 || exit 1
vnlab_wine_env "$pfx" "$(vnlab_wine_dir "")"
export WINEDEBUG=-all
vnlab_isolate_fonts
trap vnlab_cleanup EXIT
vnlab_start_x "$out" 1024x768 && vnlab_start_pulse "$out" || exit 1
cd "$root"
if [ "$what" != vnprobe ]; then
    while IFS='|' read -r name limit cmd _; do
        case "$name" in ''|\#*) continue ;; esac
        case "$cmd" in *.bat) cmd="cmd /c $cmd" ;; esac
        cmd="${cmd//\\//}"
        # shellcheck disable=SC2086
        timeout "$limit" wine $cmd > "$out/$name.txt" 2> "$out/$name.err" < /dev/null; r=$?
        echo "exit=$r" >> "$out/$name.txt"; [ -s "$out/$name.err" ] || rm -f "$out/$name.err"
    done < tests.list
    [ -f font-metrics.out ] && cp font-metrics.out "$out/font-metrics.out.txt"
fi
if [ "$what" != probes ]; then
    (cd vnprobe && timeout 1200 wine ./vnprobe.exe > "$out/vnprobe-run.txt" 2>&1 < /dev/null)
    find "$root/vnprobe" "$pfx/dosdevices/d:/" -maxdepth 1 -name 'vnprobe-log.txt' -exec cp {} "$out/" \; 2>/dev/null
fi
ls "$out" | wc -l
