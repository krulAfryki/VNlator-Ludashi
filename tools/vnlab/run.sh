#!/usr/bin/env bash
# Runs a Windows program in a lab prefix on a private Xvfb + PulseAudio, with screenshots, scripted
# input, a hard timeout and a summary. Several runs can go in parallel (each gets its own display),
# but only one run per prefix at a time.
#
#   run.sh [options] <program.exe|file.msi|wine command> [args...]
#
#   --prefix NAME       lab prefix (default "default"; created with prefix.sh if missing)
#   --wine NAME|DIR     Wine install (default /opt/vnlab/wine; NAME = /opt/vnlab/wine-NAME from
#                       apply-patches.sh --clone NAME)
#   --locale ja|en|LOC  ja → LC_ALL=ja_JP.UTF-8 (code page 932, as the app does for Japanese games),
#                       en → en_US.UTF-8 (default), anything else is used as is
#   --winedebug STR     WINEDEBUG (default: Wine's default, err+fixme). E.g. +quartz,+strmbase
#   --timeout SEC       kill everything after SEC (default 300). A run ends earlier when every
#                       process in the prefix has exited (launcher stubs that spawn the game are
#                       followed until the game exits).
#   --shot-every SEC    periodic screenshot interval (default 5; 0 = only scripted + final)
#   --keys SCRIPT       input script, commands separated by ';' or newlines:
#                         sleep S | key KEY... | keydown KEY | keyup KEY | type TEXT | click X Y [BUTTON] (slow, human-like) | press X Y (= click) | clickfast X Y | dblclick X Y |
#                         hold X Y (2 s press) | move X Y | down [BUTTON] | up [BUTTON] | exec SHELL-COMMAND | shot NAME | wait-window REGEX [SEC] | kill
#                       X/Y are desktop pixels. Keys are xdotool names (Return, Escape, space,
#                       ctrl+s, Down...). Example: --keys "sleep 8; click 640 400; sleep 2; key Return"
#   --keys-file FILE    same, read from a file (# comments allowed)
#   --desktop WxH       virtual desktop + Xvfb size (default 1280x720, the app's default)
#   --host-fonts        let Wine see the host's fonts (default: only Wine's + the prefix's, like the phone)
#   --cwd DIR           working directory (default: the program's directory)
#   --results DIR       output dir (default /opt/vnlab/var/results/<prefix>-<time>)
#   --env VAR=VALUE     extra environment (repeatable), e.g. --env WINEDLLOVERRIDES=quartz=n,b
#
# Results: wine.log (all Wine/program output), shots/t<sec>[-name].png, input.log, summary.txt
# (printed at the end): exit status, crash markers, err: lines, last screenshot, screencheck verdict.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"

prefix=default; winearg=""; locale=en; winedebug="${WINEDEBUG-}"; timeout=300; every=5
keys=""; desktop=1280x720; hostfonts=0; cwd=""; results=""; extra_env=()
while [ $# -gt 0 ]; do
    case "$1" in
        --prefix) prefix="$2"; shift ;;
        --wine) winearg="$2"; shift ;;
        --locale) locale="$2"; shift ;;
        --winedebug) winedebug="$2"; shift ;;
        --timeout) timeout="$2"; shift ;;
        --shot-every) every="$2"; shift ;;
        --keys) keys="$keys;$2"; shift ;;
        --keys-file) keys="$keys;$(grep -v '^\s*#' "$2")"; shift ;;
        --desktop) desktop="$2"; shift ;;
        --host-fonts) hostfonts=1 ;;
        --cwd) cwd="$2"; shift ;;
        --results) results="$2"; shift ;;
        --env) extra_env+=("$2"); shift ;;
        -h|--help) sed -n '2,36p' "$0"; exit 0 ;;
        --) shift; break ;;
        -*) echo "unknown option $1" >&2; exit 2 ;;
        *) break ;;
    esac
    shift
done
[ $# -gt 0 ] || { sed -n '2,8p' "$0"; exit 2; }

wine="$(vnlab_wine_dir "$winearg")"
pfx="$VNLAB_TMP/prefixes/$prefix"
[ -f "$pfx/.vnlab-prefix" ] || "$here/prefix.sh" "$prefix" --wine "$wine" --desktop "$desktop" || exit 1
results="${results:-$VNLAB_TMP/results/$prefix-$(date +%Y%m%d-%H%M%S)}"
mkdir -p "$results/shots" "$results/run"
results="$(cd "$results" && pwd)"

exec 8>"$pfx/.vnlab-run.lock"
flock -n 8 || { echo "prefix $prefix is in use by another run" >&2; exit 1; }

case "$locale" in
    ja) LOC=ja_JP.UTF-8 ;; en) LOC=en_US.UTF-8 ;; *) LOC="$locale" ;;
esac
export LC_ALL="$LOC" LANG="$LOC"
vnlab_wine_env "$pfx" "$wine"
if [ -n "$winedebug" ]; then export WINEDEBUG="$winedebug"; else unset WINEDEBUG; fi
[ "$hostfonts" = 1 ] || vnlab_isolate_fonts
for e in "${extra_env[@]}"; do export "$e"; done

stop_bg() { for p in ${SHOT_PID:-} ${KEYS_PID:-}; do kill "$p" 2>/dev/null; done; }
trap 'stop_bg; vnlab_cleanup' EXIT
trap 'exit 130' INT TERM
vnlab_start_x "$results/run" "$desktop" || exit 1
vnlab_start_pulse "$results/run" || exit 1

# Desktop size of this run (the prefix stores one; set it if it differs).
if ! grep -q "\"shell\"=\"$desktop\"" "$pfx/user.reg" 2>/dev/null; then
    WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\Explorer\Desktops' /v shell /d "$desktop" /f > /dev/null 2>&1
    WINEDEBUG=-all wine reg add 'HKCU\Software\Wine\Explorer' /v Desktop /d shell /f > /dev/null 2>&1
fi

t0=$(date +%s.%N)
elapsed() { awk -v a="$t0" -v b="$(date +%s.%N)" 'BEGIN{printf "%d", b-a}'; }
shot() { # [name]
    local f; f="$results/shots/t$(printf %04d "$(elapsed)")${1:+-$1}.png"
    import -display "$DISPLAY" -window root "$f" 2>/dev/null && echo "$f"
}

cmd=("$@")
if [ -f "$1" ]; then
    prog="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
    cwd="${cwd:-$(dirname "$prog")}"
    case "${prog,,}" in
        *.exe|*.com) cmd=("$prog" "${@:2}") ;;
        *.msi) cmd=(msiexec /i "$prog" "${@:2}") ;;
        *) cmd=(start /wait /unix "$prog" "${@:2}") ;;
    esac
fi
[ -n "$cwd" ] && cd "$cwd"

{
    echo "cmd: wine ${cmd[*]}"
    echo "cwd: $(pwd)"
    echo "prefix: $pfx"
    echo "wine: $wine ($("$wine/bin/wine" --version))"
    echo "locale: $LOC  WINEDEBUG: ${WINEDEBUG-<default>}  desktop: $desktop  display: $DISPLAY  host fonts: $hostfonts"
    patched=""
    for f in "$VNLAB/wine-orig/i386-windows/"*.dll; do
        [ -e "$f" ] || continue
        cmp -s "$f" "$wine/lib/wine/i386-windows/$(basename "$f")" || patched="$patched $(basename "$f" .dll)"
    done
    echo "patched i386 DLLs:${patched:- none}"
    for e in "${extra_env[@]}"; do echo "env: $e"; done
} > "$results/summary.txt"

wine "${cmd[@]}" > "$results/wine.log" 2>&1 &
WINE_PID=$!

if [ "$every" != 0 ]; then
    ( while sleep "$every"; do shot > /dev/null; done ) &
    SHOT_PID=$!
fi

if [ -n "${keys//[; ]/}" ]; then
    (
        IFS=$'\n'
        for line in $(printf '%s' "$keys" | tr ';' '\n'); do
            line="$(echo "$line" | sed 's/^\s*//;s/\s*$//')"
            [ -z "$line" ] && continue
            echo "[$(elapsed)s] $line"
            IFS=" " read -r c a1 a2 a3 <<< "$line"
            case "$c" in
                sleep) sleep "$a1" ;;
                key) IFS=" " read -r -a ks <<< "${line#key}"
                     # hold each key ~120 ms (xdotool key is down+up in <1 ms: polling engines never see it)
                     for k in "${ks[@]}"; do xdotool keydown "$k"; sleep 0.12; xdotool keyup "$k"; sleep 0.08; done ;;
                keydown) xdotool keydown "$a1" ;;
                keyup) xdotool keyup "$a1" ;;
                type) xdotool type --delay 40 -- "${line#type }" ;;
                # like a hand: move, let the program see the hover (0.3 s), button held 150 ms. A bare
                # xdotool click (down+up in <1 ms) is lost by engines that poll button state per frame
                # (Softpal, probably Siglus/BGI/Artemis too). clickfast = the old instantaneous click.
                click|press) xdotool mousemove "$a1" "$a2" sleep 0.3 mousedown "${a3:-1}" sleep 0.15 mouseup "${a3:-1}" ;;
                clickfast) xdotool mousemove "$a1" "$a2" sleep 0.1 click "${a3:-1}" ;;
                dblclick) xdotool mousemove "$a1" "$a2" sleep 0.3 mousedown 1 sleep 0.1 mouseup 1 sleep 0.1 mousedown 1 sleep 0.1 mouseup 1 ;;
                hold) xdotool mousemove "$a1" "$a2" sleep 1 mousedown 1 sleep 2 mouseup 1 ;;  # for games running very slowly
                move) xdotool mousemove "$a1" "$a2" ;;
                exec) eval "${line#exec }" ;;
                down) xdotool mousedown "${a1:-1}" ;;
                up) xdotool mouseup "${a1:-1}" ;;
                shot) shot "$a1" ;;
                wait-window)
                    for _ in $(seq $(( ${a2:-30} * 5 ))); do
                        xdotool search --name "$a1" > /dev/null 2>&1 && break; sleep 0.2
                    done
                    xdotool search --name "$a1" > /dev/null 2>&1 && echo "  found" || echo "  not found" ;;
                kill) wineserver -k ;;
                *) echo "  unknown command" ;;
            esac
        done
    ) > "$results/input.log" 2>&1 &
    KEYS_PID=$!
fi

# Wait for the program, then for everything else in the prefix (games started by launchers).
status=""; code=""; done=0
deadline=$(( $(date +%s) + timeout ))
while [ "$(date +%s)" -lt "$deadline" ]; do
    if [ -z "$code" ]; then
        if kill -0 "$WINE_PID" 2>/dev/null; then sleep 1; continue; fi
        wait "$WINE_PID"; code=$?
    fi
    if timeout 2 wineserver -w 2>/dev/null; then done=1; break; fi
done
dur=$(elapsed)
if [ "$done" = 1 ]; then
    status="exited, code $code, after ${dur} s"
else
    last="$(shot final)"
    status="still running at timeout (${timeout} s): killed"
    [ -n "$code" ] && status="$status (main process had exited with code $code; other processes kept running)"
fi
stop_bg
# (after a normal exit the desktop is gone: the last periodic/scripted shot is the last picture)
[ -z "${last:-}" ] && last="$(ls "$results/shots/"*.png 2>/dev/null | tail -1)"
wineserver -k 2>/dev/null; sleep 1

log="$results/wine.log"
{
    echo "status: $status"
    crash=$(grep -cE 'Unhandled exception|Unhandled page fault|page fault on|Backtrace:|wine: Call from|Assertion .* failed|stack overflow' "$log")
    echo "crash markers: $crash"
    grep -m5 -E 'Unhandled exception|Unhandled page fault|page fault on|wine: Call from|Assertion .* failed|stack overflow' "$log" | sed 's/^/  /'
    echo "err: lines: $(grep -c 'err:' "$log")  (top 15, thread ids stripped)"
    grep -o 'err:.*' "$log" | sed 's/0x[0-9a-f]\{6,\}/0x…/g' | sort | uniq -c | sort -rn | head -15 | sed 's/^/  /'
    grep -m5 -E 'import_dll|Library .* not found' "$log" | sed 's/^/  /'
    echo "screenshots: $(ls "$results/shots" | wc -l) in $results/shots, last: ${last:-none}"
    echo "screencheck (last 6 frames):"
    ls "$results/shots/"*.png 2>/dev/null | tail -6 | xargs -r python3 "$here/screencheck.py" | sed 's/^/  /'
    [ -s "$results/input.log" ] && { echo "input:"; sed 's/^/  /' "$results/input.log"; }
    echo "log: $log"
} >> "$results/summary.txt"
cat "$results/summary.txt"
