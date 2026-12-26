#!/usr/bin/env bash
# Test files of snd-check.sh: tones are left 1000 Hz, right 1600 Hz, amplitude 0.25.
#   snd-media.sh <dir>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; mkdir -p "$1"; cd "$1"
ff() { ffmpeg -hide_banner -loglevel error -y "$@"; }
tone() { echo "aevalsrc=0.25*sin(2*PI*1000*t)|0.25*sin(2*PI*1600*t):s=$1:d=$2"; }
video="testsrc=s=320x240:r=30:d=3"
ff -f lavfi -i "$(tone 44100 1)" -c:a adpcm_ms adpcm.wav
ff -f lavfi -i "$(tone 44100 2)" -c:a libmp3lame -b:a 128k -id3v2_version 0 -write_xing 0 tone.mp3
ff -f lavfi -i "$video" -f lavfi -i "$(tone 44100 3)" -c:v mpeg1video -c:a mp2 -b:a 192k m.mpg
ff -f lavfi -i "$video" -f lavfi -i "$(tone 44100 3)" -c:v wmv2 -c:a wmav2 -b:a 128k m.wmv
ff -f lavfi -i "$video" -f lavfi -i "$(tone 48000 3)" -c:v libx264 -pix_fmt yuv420p -c:a aac -b:a 192k m.mp4
ff -f lavfi -i "$video" -f lavfi -i "$(tone 44100 3)" -c:v msmpeg4v2 -c:a pcm_s16le m.avi
ff -f lavfi -i "$(tone 44100 3)" -c:a libvorbis m.ogg
ff -f lavfi -i "$(tone 44100 3)" -c:a pcm_s16le m.wav
python3 -I "$here/cdda-disc.py" > /dev/null
