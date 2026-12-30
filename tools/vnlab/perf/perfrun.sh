#!/usr/bin/env bash
# CPU time of one VNprobe movie test with larger clips, split into PE (emulated on the phone) and native code.
#   perfrun.sh WIDTHxHEIGHT test-id [run.sh options...]
# e.g. perfrun.sh 1280x720 ds.play.default.mpeg1_mp2.mpg ; then pesym.py <results>/perf.txt --comm vnprobe
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/../lib.sh"
size="$1"; id="$2"; shift 2
work="$VNLAB_TMP/perf"; probe="$work/probe-$size"; res="$work/$size-$id"
mkdir -p "$work" "$probe/media"
[ -x "$work/pesample" ] && [ "$work/pesample" -nt "$here/pesample.c" ] || gcc -O2 -o "$work/pesample" "$here/pesample.c"
cp "$VNLAB/vnprobe/vnprobe.exe" "$probe/"
# 8 s clips of a moving test pattern under the names VNprobe expects.
src="testsrc2=s=$size:r=30:d=8,drawbox=x=iw*3/8:y=ih*3/8:w=iw/4:h=ih/4:color=0xC83C28@1:t=fill"
ff() { local out="$probe/media/$1"; shift; [ -s "$out" ] || nice ffmpeg -nostdin -hide_banner -loglevel error -y -f lavfi -i "$src" \
    -f lavfi -i "sine=f=440:d=8:sample_rate=44100" -ac 2 -pix_fmt yuv420p "$@" "$out"; }
case "$id" in
    *mpeg1_mp2*) ff mpeg1_mp2.mpg -c:v mpeg1video -b:v 6000k -c:a mp2 -f mpeg ;;
    *wmv2_wma*) ff wmv2_wma.wmv -c:v wmv2 -b:v 4000k -c:a wmav2 ;;
    *xvid_mp3*) ff xvid_mp3.avi -c:v mpeg4 -vtag XVID -q:v 4 -c:a libmp3lame ;;
    *h264_aac*) ff h264_aac.mp4 -c:v libx264 -preset veryfast -crf 23 -c:a aac ;;
    *) echo "no clip for $id" >&2; exit 1 ;;
esac
rm -rf "$res"; mkdir -p "$res"
VNPROBE_DIR="$probe" "$work/pesample" "$res/perf.txt" 2000 -- "$here/../vnprobe.sh" --env VNPERF=1 --shot-every 0 --results "$res" "$@" -- "$id" >"$res/run.log" 2>&1 || true
grep -E "^(PASS|WARN|FAIL|INFO)|$id" "$res/vnprobe-log.txt" | grep -vE '^===' | head -4 | cut -c1-600
echo "samples: $res/perf.txt"
