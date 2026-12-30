#!/bin/bash
# The app pauses a session with SIGSTOP and ends it with SIGTERM, then SIGKILL after 1.5 s. A stopped wineserver never
# handles the SIGTERM, so the registry written since its last periodic save (30 s) is lost. SIGCONT after SIGTERM keeps it.
# usage: wineserver-stop.sh PREFIX     (prefix made by prefix.sh; run through /opt/labns/run)
set -u
export WINEPREFIX=$1 WINEDEBUG=-all WINEARCH=wow64 PATH=/opt/vnlab/wine/bin:$PATH
for mode in term term+cont; do
    wineserver -k 2>/dev/null; wineserver -w
    wineserver -p30 || exit 1
    name=stop_$$_${mode/+/_}
    timeout 120 wine reg add 'HKCU\Software\VnStopTest' /v "$name" /d 1 /f >/dev/null 2>&1 || { echo "reg add failed"; exit 1; }
    pid=
    for p in $(pgrep -x wineserver); do
        tr '\0' '\n' < /proc/$p/environ 2>/dev/null | grep -qxF "WINEPREFIX=$WINEPREFIX" && pid=$p
    done
    [ -n "$pid" ] || { echo "no wineserver"; exit 1; }
    kill -STOP "$pid"
    kill -TERM "$pid"
    [ $mode = term+cont ] && kill -CONT "$pid"
    for i in $(seq 15); do kill -0 "$pid" 2>/dev/null || break; sleep 0.1; done
    kill -KILL "$pid" 2>/dev/null && echo "$mode: had to SIGKILL"
    sleep 0.5
    grep -q "\"$name\"" "$WINEPREFIX/user.reg" && echo "$mode: value saved" || echo "$mode: VALUE LOST"
done
wineserver -k 2>/dev/null
exit 0
