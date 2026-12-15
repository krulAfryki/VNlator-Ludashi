#!/usr/bin/env python3
"""Judges lab screenshots automatically.

  screencheck.py <png|dir> [...] [--color RRGGBB] [--tolerance N] [--region x,y,w,h]

For every image (a directory means all its *.png, sorted): mean colour, the share of the most common
colour, a verdict (black / white / uniform <colour> / content) and the share of pixels that changed
since the previous image (> 24 in any channel). --color reports the share of pixels within
--tolerance (default 40) of that colour (e.g. C83C28, VNprobe's test-clip box) and where they are.
The last line is a summary: frames, how many were black/white/uniform, how many changed, and
"STATIC" when no frame differs from the previous one by more than 0.5 %.
Exit code 0, or 3 when every frame is black/white/uniform (nothing drawn).
"""
import sys, os, glob
import numpy as np
from PIL import Image

def load(path, region):
    a = np.asarray(Image.open(path).convert("RGB"), dtype=np.int16)
    if region:
        x, y, w, h = region
        a = a[y:y + h, x:x + w]
    return a

def verdict(a):
    flat = a.reshape(-1, 3)
    mean = flat.mean(0)
    # most common colour (quantised to 8 levels per channel so noise/dither does not split it)
    q = (flat >> 3).astype(np.int32)
    keys = (q[:, 0] << 10) | (q[:, 1] << 5) | q[:, 2]
    vals, counts = np.unique(keys, return_counts=True)
    i = counts.argmax()
    share = counts[i] / len(keys)
    dom = tuple(int(((vals[i] >> s) & 31) * 8 + 4) for s in (10, 5, 0))
    if share > 0.98:
        if max(dom) < 24: v = "black"
        elif min(dom) > 232: v = "white"
        else: v = "uniform #%02x%02x%02x" % dom
    else:
        v = "content"
    return mean, share, dom, v

def main(argv):
    files, color, tol, region = [], None, 40, None
    it = iter(argv)
    for a in it:
        if a == "--color": color = np.array([int(next(it).lstrip("#")[k:k + 2], 16) for k in (0, 2, 4)])
        elif a == "--tolerance": tol = int(next(it))
        elif a == "--region": region = tuple(int(v) for v in next(it).split(","))
        elif a in ("-h", "--help"): print(__doc__); return 0
        elif os.path.isdir(a): files += sorted(glob.glob(os.path.join(a, "*.png")))
        else: files.append(a)
    if not files:
        print(__doc__); return 2
    prev, blank, changed, maxchange = None, 0, 0, 0.0
    for f in files:
        try:
            a = load(f, region)
        except Exception as e:
            print(f"{os.path.basename(f)}: unreadable ({e})"); continue
        mean, share, dom, v = verdict(a)
        line = f"{os.path.basename(f)}: {v:<16} mean=#{int(mean[0]):02x}{int(mean[1]):02x}{int(mean[2]):02x} top-colour={share*100:5.1f}%"
        if v != "content": blank += 1
        if prev is not None and prev.shape == a.shape:
            ch = (np.abs(a - prev).max(2) > 24).mean() * 100
            maxchange = max(maxchange, ch)
            if ch > 0.5: changed += 1
            line += f" changed={ch:5.1f}%"
        if color is not None:
            m = (np.abs(a - color).max(2) <= tol)
            line += f" color={m.mean()*100:5.2f}%"
            if m.any():
                ys, xs = np.nonzero(m)
                line += f" at {xs.min()},{ys.min()}-{xs.max()},{ys.max()}"
        print(line)
        prev = a
    n = len(files)
    print(f"SUMMARY frames={n} blank={blank} changed={changed} max_change={maxchange:.1f}%"
          + (" STATIC" if n > 1 and changed == 0 else "") + (" ALL-BLANK" if blank == n else ""))
    return 3 if blank == n else 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
