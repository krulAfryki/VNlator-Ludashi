#!/usr/bin/env bash
# snd-check.sh <out dir> <dir with snd-check.exe and snd-media.sh files> <wine dir> <prefix> [cases]
# Plays each case of snd-check.cpp on a private Xvfb and a PulseAudio null sink of its own and records
# the sink's monitor (float32 stereo 48 kHz). Judge with snd-check.py. A case may carry arguments
# ("ds_file:m.mpg"). VNLAB/VNLAB_VAR as in lib.sh.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; . "$here/../lib.sh"
out="$(mkdir -p "$1" && cd "$1" && pwd)"; bin="$(cd "$2" && pwd)"; wine="$3"; pfx="$VNLAB_TMP/prefixes/$4"; shift 4
cases=("$@"); if [ $# -eq 0 ]; then
    for r in 22050 44100 48000; do for b in 8 16; do for c in 1 2; do cases+=(fmt_${r}_${b}_$c); done; done; done
    cases+=(noise_static noise_tiny noise_loop noise_loop_short noise_notify noise_poll tone_stream22 tone_loop22 tone_loop44
        notify_times cursor setpos stopplay seek_playing replay_end release_playing dup vol vol_before fade freqchange
        voices:2 voices:8 voices44 focus:0 focus:1 focus:2 api primary22
        xa27_static xa20_static xa24_static xa28_static xa29_static xa27_loop xa29_loop xa27_queue xa29_queue
        xa27_rate xa29_rate xa29_ratio xa27_submix xa29_submix xa29_stopflush xa29_voices
        xa27_adpcm xa29_adpcm xa27_adpcmloop
        wo_noise wo_small wo_pause wo_reset wo_tone22 wo_tone44 wo_loop wo_adpcm playsound
        acm_mp3:4096 acm_mp3:417 acm_adpcm
        mci_wave mci_wave_seek mci_wave_stop mci_wave_pos mci_adpcm mci_mp3 mci_mp3_loop mci_mp3_ops mci_cd
        ds_file:m.mpg ds_file:m.wmv ds_file:m.mp4 ds_file:m.avi ds_file:m.ogg ds_file:m.wav ds_file:tone.mp3)
fi
export LC_ALL=en_US.UTF-8
vnlab_wine_env "$pfx" "$wine"; export WINEDEBUG="${WINEDEBUG:--all}"
mkdir -p "$out/run"
trap 'vnlab_cleanup' EXIT
vnlab_start_x "$out/run" 1280x720 || exit 1
# Wine takes its mix rate from the server's default sample spec (PulseAudio: 44100 unless set), not from
# the sink: 48000 like the phone. SND_RATE=44100 changes it. winepulse asks for a variable rate, so the
# server resamples even at 1:1 (speex, a strong low-pass): 'trivial' keeps 48 kHz signals sample exact.
mkdir -p "$out/run/pulse/.config/pulse"
printf 'default-sample-rate = %s\ndefault-sample-format = float32le\nresample-method = trivial\n' "${SND_RATE:-48000}" > "$out/run/pulse/.config/pulse/daemon.conf"
vnlab_start_pulse "$out/run" || exit 1
# A rewinding sink loses the start of a new stream in its monitor: replace it by one that never rewinds.
pactl unload-module module-null-sink && pactl load-module module-null-sink sink_name=vnlab rate="${SND_RATE:-48000}" norewinds=1 >/dev/null || exit 1
ln -sfn "$bin/disc" "$pfx/dosdevices/e:"
timeout 60 wine reg add 'HKLM\Software\Wine\Drives' /v e: /d cdrom /f > /dev/null 2>&1
wineserver -k 2>/dev/null; wineserver -w
cd "$bin"
timeout 60 wine snd-check.exe none > /dev/null 2>&1   # wineserver and services up before recording
for t in "${cases[@]}"; do
    name="${t/:/-}"; read -r c arg <<< "${t/:/ }"
    python3 -I "$here/snd-check.py" --record "$out/$name" & rec=$!
    for i in $(seq 100); do [ "$(stat -c%s "$out/$name.f32" 2>/dev/null || echo 0)" -gt 100000 ] && break; sleep 0.1; done
    timeout -k 3 30 wine snd-check.exe "$c" $arg > "$out/$name.txt" 2>"$out/$name.err"; echo "exit=$?" >> "$out/$name.txt"
    sleep 0.7; kill $rec; wait $rec 2>/dev/null
    for f in acm_mp3.wav acm_adpcm.wav; do [[ "${c}.wav" != "$f" ]] || mv "$f" "$out/$name.wav" 2>/dev/null; done
    echo "$name: $(grep -E 'FAIL|exit=' "$out/$name.txt" | tr '\n' ' ')"
done
