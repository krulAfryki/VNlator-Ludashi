#!/usr/bin/env bash
# au-sound-run.sh <dir with au-sound.exe> <out dir> <wine dir> <prefix> [tests...]
# Runs each au-sound test on a private Xvfb + PulseAudio null sink and records the sink monitor
# (float32 stereo 48 kHz) to <out>/<test>.f32. Check with au-sound.py <out>.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; . "$here/../lib.sh"
bin="$1"; out="$2"; wine="$3"; pfx="$VNLAB_TMP/prefixes/$4"; shift 4
tests=("$@"); [ $# -gt 0 ] || tests=(static u8m22 s24_48 f32 s11 tiny notify poll short100 short60 pos volpan fade mix freq loop stoprestart replay waveout waveout_small xa27 xa28 xa29 wasapi mciwave mcimp3)
mkdir -p "$out/run"
export LC_ALL=en_US.UTF-8
vnlab_wine_env "$pfx" "$wine"; export WINEDEBUG="${WINEDEBUG:--all}"
trap vnlab_cleanup EXIT
vnlab_start_x "$out/run" 1280x720 || exit 1
vnlab_start_pulse "$out/run" || exit 1
cd "$bin"
timeout 60 wine au-sound.exe none > /dev/null 2>&1   # start wineserver and services before recording
for t in "${tests[@]}"; do
    parec -d vnlab.monitor --format=float32le --rate=48000 --channels=2 --latency-msec=20 --raw > "$out/$t.f32" & rec=$!
    for i in $(seq 100); do [ $(stat -c%s "$out/$t.f32") -gt 100000 ] && break; sleep 0.1; done
    timeout 40 wine au-sound.exe "$t" > "$out/$t.txt" 2>"$out/$t.err"; echo "exit=$?" >> "$out/$t.txt"
    sleep 1; kill $rec; wait $rec 2>/dev/null
    echo "$t: $(grep -E 'RESULT|FAIL|exit=' "$out/$t.txt" | tr '\n' ' ')"
done
