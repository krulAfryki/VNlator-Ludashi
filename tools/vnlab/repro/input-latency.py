#!/usr/bin/env python3
"""Injects moves and taps with xdotool and reports how late input-latency.exe got them.
Run from a run.sh input script (needs DISPLAY): input-latency.py LOG [rounds]"""
import os, random, subprocess, sys, time

log, rounds = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 100


def xdo(*args):
    subprocess.run(["xdotool", *args], check=True)
    return time.time()


for _ in range(300):
    if os.path.exists(log) and "origin" in open(log).read():
        break
    time.sleep(0.1)
ox, oy = map(int, open(log).readline().split()[1:3])
time.sleep(2)
random.seed(1)
sent = []
for i in range(rounds):
    x, y = 50 + (i * 37) % 700, 50 + (i * 53) % 500
    sent.append((xdo("mousemove", str(ox + x), str(oy + y)), "move", x, y))
    time.sleep(random.random() * 0.3)
    sent.append((xdo("mousedown", "1"), "down", x, y))
    time.sleep(0.09)
    sent.append((xdo("mouseup", "1"), "up", x, y))
    time.sleep(random.random() * 0.3)
time.sleep(2)

got = [line.split() for line in open(log) if not line.startswith("origin")]
late, lost = {}, {}
used = 0
for t, kind, x, y in sent:
    # The first matching message at or after the injection (20 ms slack: the stamp is taken after xdotool returns).
    for j in range(used, len(got)):
        g = got[j]
        if g[1] == kind and int(g[2]) == x and int(g[3]) == y and float(g[0]) > t - 0.1:
            late.setdefault(kind, []).append(float(g[0]) - t)
            used = j + 1
            break
    else:
        lost[kind] = lost.get(kind, 0) + 1
for kind, v in late.items():
    v.sort()
    print(f"{kind}: n={len(v)} median={v[len(v) // 2] * 1000:.1f} p99={v[int(len(v) * .99)] * 1000:.1f} "
          f"max={v[-1] * 1000:.1f} ms, over 100 ms: {sum(d > .1 for d in v)}, not received: {lost.get(kind, 0)}")
