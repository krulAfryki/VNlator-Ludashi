#!/usr/bin/env python3
"""au-av.py <out dir>: A/V offset (beep onset minus flash onset) over time for au-av-run.sh captures."""
import sys, os, re, numpy as np
d = sys.argv[1]
for f in sorted(os.listdir(d)):
    if not f.endswith('.v.txt'): continue
    n = f[:-6]; t = None; prev = 0; flashes = []
    for line in open(os.path.join(d, f)):
        m = re.search(r'pts_time:([\d.]+)', line)
        if m: t = float(m.group(1)); continue
        m = re.search(r'YAVG=([\d.]+)', line)
        if m:
            y = float(m.group(1))
            if y > 128 and prev <= 128: flashes.append(t)
            prev = y
    beeps = [float(x) for x in re.findall(r'silence_end=([\d.]+)', open(os.path.join(d, n + '.a.txt')).read())]
    offs = []
    for b in beeps:
        if flashes:
            fl = min(flashes, key=lambda x: abs(x - b))
            if abs(fl - b) < 0.45: offs.append((b - flashes[0], (b - fl) * 1000))
    if not offs: print(n, "no pairs: flashes=%d beeps=%d" % (len(flashes), len(beeps))); continue
    t_, o = np.array(offs).T
    slope = np.polyfit(t_, o, 1)[0] * 180 if len(o) > 5 else 0
    q = [np.median(o[(t_ >= a) & (t_ < a + 30)]) for a in range(0, 180, 30) if ((t_ >= a) & (t_ < a + 30)).any()]
    print("%-14s flashes=%d beeps=%d pairs=%d offset ms (audio-video): median %.0f min %.0f max %.0f; drift over 180 s: %.0f ms; per 30 s: %s; flash span %.1f s"
          % (n, len(flashes), len(beeps), len(o), np.median(o), o.min(), o.max(), slope, [int(x) for x in q], flashes[-1] - flashes[0]))
