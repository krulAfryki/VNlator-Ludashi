"""dmusic-check.py <record.f32>: where sound starts and stops (float32 stereo 48 kHz), and its peak."""
import sys
import numpy as np
x = np.abs(np.fromfile(sys.argv[1], np.float32).reshape(-1, 2)).max(axis=1)
w = 480
e = np.array([x[i:i + w].max() for i in range(0, len(x) - w, w)])
if e.max() < 1e-4:
    sys.exit('silent')
on = e > 0.02 * e.max()
edges = np.flatnonzero(np.diff(np.concatenate([[0], on.astype(int), [0]])))
s = edges[::2] / 100.0
f = edges[1::2] / 100.0
print('sounds: ' + ', '.join('%.2f-%.2f' % (a - s[0], b - s[0]) for a, b in zip(s, f)) + ' s after the first; peak %.3f' % x.max())
