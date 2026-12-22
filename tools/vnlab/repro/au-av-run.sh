#!/usr/bin/env bash
# au-av-run.sh <dir with au-avplay.exe + clips> <out dir> <wine dir> <prefix> <clip[:mf]>...
# Clips have a 100 ms white frame and a 1 kHz beep at every whole second. ffmpeg records the screen
# region and the PulseAudio monitor with one wall clock; au-av.py pairs flashes with beeps.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; . "$here/../lib.sh"
bin="$1"; out="$2"; wine="$3"; pfx="$VNLAB_TMP/prefixes/$4"; shift 4
mkdir -p "$out/run"
export LC_ALL=en_US.UTF-8
vnlab_wine_env "$pfx" "$wine"; export WINEDEBUG="${WINEDEBUG:--all}"
trap vnlab_cleanup EXIT
vnlab_start_x "$out/run" 1280x720 || exit 1
vnlab_start_pulse "$out/run" || exit 1
cd "$bin"
timeout 60 wine au-avplay.exe nothing > /dev/null 2>&1
for c in "$@"; do
    clip="${c%:*}"; mode=""; [ "$c" != "$clip" ] && mode="${c##*:}"
    n="$clip${mode:+-$mode}"
    t0=$(date +%s)   # common wall clock, shifted so the printed times keep millisecond precision
    ffmpeg -nostdin -loglevel info -y -thread_queue_size 1024 -f x11grab -framerate 30 -video_size 32x32 -i "$DISPLAY+144,104" \
        -thread_queue_size 1024 -f pulse -i vnlab.monitor -copyts \
        -map 0:v -vf "setpts=PTS-$t0/TB,format=gray,signalstats,metadata=print:key=lavfi.signalstats.YAVG:file=$out/$n.v.txt" -f null - \
        -map 1:a -af "asetpts=PTS-$t0/TB,silencedetect=n=-30dB:d=0.3,ametadata=print:file=$out/$n.a.txt" -f null - 2> "$out/$n.ffmpeg.log" & rec=$!
    sleep 4
    timeout 260 wine au-avplay.exe "$clip" $mode > "$out/$n.txt" 2> "$out/$n.err"; echo "exit=$?" >> "$out/$n.txt"
    sleep 1; kill -INT $rec; wait $rec 2>/dev/null
    echo "$n done: $(tail -3 "$out/$n.txt" | tr '\n' ' ')"
done
