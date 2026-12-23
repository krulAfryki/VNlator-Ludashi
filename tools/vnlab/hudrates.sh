#!/usr/bin/env bash
# What the app's HUD counts for programs that draw at a known rate (repro/hud-rates.c), on X++.
#   hudrates.sh PREFIX MODE:FPS...       e.g. hudrates.sh xpp gdi:30 ddraw:30 gl:60 gdismall:20
# Prints per case: the real rate and the counted frames per window.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; . "$here/lib.sh"
prefix="$1"; shift
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
i686-w64-mingw32-gcc -O1 -o "$work/hud-rates.exe" "$here/repro/hud-rates.c" -lgdi32 -lopengl32 -lddraw -ldxguid -ld3d9 -lwinmm || exit 1
for case in "$@"; do
    mode="${case%%:*}"; fps="${case##*:}"; out="$work/$mode$fps"
    flock -w 20 "$VNLAB_TMP/prefixes/$prefix/.vnlab-run.lock" true 2>/dev/null   # the run before has to be gone
    bash "$here/xpp.sh" --prefix "$prefix" --timeout 40 --shot-every 0 --results "$out" "$work/hud-rates.exe" "$mode" "$fps" 9 > "$work/log" 2>&1 &
    for _ in $(seq 300); do ctrl="$(find "$out" -name ctrl 2>/dev/null | head -1)"; [ -n "$ctrl" ] && break; sleep 0.1; done
    [ -n "$ctrl" ] || { echo "$case: X++ did not start"; tail -5 "$work/log"; wait; continue; }
    python3 - "$here/xpp/server.py" "$ctrl" "$work" "$case" <<'PY'
import os, subprocess, sys, time
server, ctrl, work, case = sys.argv[1:]
def frames():
    path = work + '/frames.txt'
    subprocess.run([sys.executable, server, 'send', 'frames', path], env=dict(os.environ, XPP_CTRL=ctrl), check=True)
    lines = open(path).read().splitlines()
    return int(lines[0].split()[1]), [l.split('|') for l in lines[1:]]
end = time.time() + 25
while time.time() < end:     # until the program has been drawing for a moment
    if any(int(s[0].split()[6]) > 3 for s in frames()[1]): break
    time.sleep(.2)
time.sleep(1.5); t0 = time.time(); old, first = frames(); time.sleep(3); t1 = time.time(); new, second = frames()
before = {tuple(s[0].split()[:3]): int(s[0].split()[6]) for s in first}
parts = []
for s in second:
    f = s[0].split(); d = int(f[6]) - before.get(tuple(f[:3]), 0)
    if d > 0: parts.append('%s %sx%s %s %.1f/s' % (f[2], f[3], f[4], 'visible' if f[5] == '1' else 'hidden', d / (t1 - t0)) + (' engine=' + s[1] if s[1] else ''))
print('%-12s %s' % (case, '; '.join(parts) or 'nothing'), flush=True)
PY
    wait; grep -h "drew\|failed" "$out/wine.log" | sed 's/^/             /'
done
