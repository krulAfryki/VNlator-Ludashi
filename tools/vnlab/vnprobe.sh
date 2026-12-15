#!/usr/bin/env bash
# Runs VNprobe (tools/vnprobe, built into $VNLAB/vnprobe by setup.sh) in a lab prefix.
#   vnprobe.sh [run.sh options...] [-- test-id prefixes...]
#   e.g. vnprobe.sh --prefix probe -- ds.play mf.
# Rebuild the probe after changing tools/vnprobe: tools/vnprobe/build.sh /opt/vnlab/vnprobe
# (or build elsewhere and run it with VNPROBE_DIR=<dir> vnprobe.sh ...)
# The probe runs from a private copy in the results dir (its log goes next to the exe);
# the log is results/vnprobe-log.txt, the summary is appended to results/summary.txt.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"
opts=(); filters=()
while [ $# -gt 0 ]; do
    if [ "$1" = -- ]; then shift; filters=("$@"); break; fi
    opts+=("$1"); shift
done
has_opt() { local o; for o in "${opts[@]}"; do [ "$o" = "$1" ] && return 0; done; return 1; }
probe="${VNPROBE_DIR:-$VNLAB/vnprobe}"   # another build: VNPROBE_DIR=/path (needs vnprobe.exe + media/)
[ -n "${VNPROBE_DIR:-}" ] || [ -f "$probe/vnprobe.exe" ] || bash "$VNLAB_REPO/tools/vnprobe/build.sh" "$VNLAB/vnprobe" || exit 1
has_opt --prefix || opts+=(--prefix vnprobe)
has_opt --timeout || opts+=(--timeout 1200)
has_opt --shot-every || opts+=(--shot-every 15)
results="$VNLAB_TMP/results/vnprobe-$(date +%Y%m%d-%H%M%S)"
has_opt --results || opts+=(--results "$results")
for ((i = 0; i < ${#opts[@]}; i++)); do [ "${opts[$i]}" = --results ] && results="${opts[$((i + 1))]}"; done
mkdir -p "$results/probe"
cp "$probe/vnprobe.exe" "$results/probe/"; cp "$probe/vndisc.exe" "$results/probe/" 2>/dev/null
ln -sfn "$(readlink -f "$probe/media")" "$results/probe/media"
"$here/run.sh" "${opts[@]}" "$results/probe/vnprobe.exe" nobox "${filters[@]}"
log="$results/probe/vnprobe-log.txt"
[ -f "$log" ] || { echo "no vnprobe log ($log)"; exit 1; }
cp "$log" "$results/vnprobe-log.txt"
{
    echo "vnprobe log: $results/vnprobe-log.txt"
    sed -n '/=== summary/,/=== end/p' "$log"
} | tee -a "$results/summary.txt"
