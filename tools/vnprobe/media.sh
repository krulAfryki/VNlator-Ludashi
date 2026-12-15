#!/usr/bin/env bash
# Generates VNprobe's test clips with ffmpeg (libx264, libmp3lame, libtheora, libvorbis).
# Usage: media.sh <output dir>. Writes <dir>/.complete when every clip exists.
set -euo pipefail
mkdir -p "${1:?media output dir}"
# Test clips: moving test pattern (realistic decode load) with a solid box of the probe
# colour (#C83C28) in the centre, 3 s at 30 fps, 440 Hz tone.
m="${1}"
ff() { ffmpeg -nostdin -hide_banner -loglevel error -y "$@"; }
video() { # size
  echo "testsrc2=s=$1:r=30:d=3,drawbox=x=iw*3/8:y=ih*3/8:w=iw/4:h=ih/4:color=0xC83C28@1:t=fill"
}
tone="sine=f=440:d=3:sample_rate=44100"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v wmv2 -b:v 1500k -c:a wmav2 -b:a 128k "$m/wmv2_wma.wmv"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v mpeg1video -b:v 2500k -c:a mp2 -b:a 192k -f mpeg "$m/mpeg1_mp2.mpg"
# KiriKiri .mpv/.m1v movies: the same video as an MPEG-1 elementary stream (engine.krkr.layer.mpeg1_es.m1v).
ff -i "$m/mpeg1_mp2.mpg" -map 0:v -c copy -f mpeg1video "$m/mpeg1_es.m1v"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v mpeg2video -b:v 3000k -c:a mp2 -b:a 192k -f vob "$m/mpeg2_mp2.mpg"
ff -f lavfi -i "$(video 1280x720)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v libx264 -profile:v high -preset fast -crf 23 -c:a aac -b:a 128k -movflags +faststart "$m/h264_aac.mp4"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v mpeg4 -vtag XVID -q:v 4 -c:a libmp3lame -b:a 128k "$m/xvid_mp3.avi"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuvj420p -c:v mjpeg -q:v 5 -c:a pcm_s16le "$m/mjpeg_pcm.avi"
ff -f lavfi -i "$(video 320x240)" -f lavfi -i "$tone" -ac 2 -c:v cinepak -c:a pcm_s16le "$m/cinepak_pcm.avi"
ff -f lavfi -i "$(video 320x240)" -f lavfi -i "$tone" -ac 2 -pix_fmt rgb555le -c:v msvideo1 -c:a adpcm_ima_wav "$m/msvideo1_adpcm.avi"
ff -f lavfi -i "$(video 640x360)" -f lavfi -i "$tone" -ac 2 -pix_fmt yuv420p -c:v libtheora -q:v 6 -c:a libvorbis -q:a 4 "$m/theora_vorbis.ogv"
ff -f lavfi -i "$(video 1920x1080)" -pix_fmt yuv420p -c:v libx264 -profile:v high -preset fast -crf 23 -movflags +faststart "$m/h264_1080p.mp4"
ff -f lavfi -i "$(video 1920x1080)" -pix_fmt yuv420p -c:v wmv2 -b:v 6000k "$m/wmv2_1080p.wmv"
ff -f lavfi -i "$tone" -ac 2 -c:a libmp3lame -b:a 128k -write_xing 0 -id3v2_version 0 "$m/tone.mp3"
ff -f lavfi -i "$tone" -ac 2 -c:a wmav2 -b:a 128k -f asf "$m/tone.wma"
ff -f lavfi -i "$tone" -ac 2 -c:a libvorbis -q:a 4 "$m/tone.ogg"
ff -f lavfi -i "$tone" -ac 2 -c:a pcm_s16le "$m/tone_pcm.wav"
ff -f lavfi -i "$tone" -ac 2 -c:a adpcm_ms "$m/tone_msadpcm.wav"
ff -f lavfi -i "$tone" -ac 2 -c:a adpcm_ima_wav "$m/tone_imaadpcm.wav"
touch "$m/.complete"
