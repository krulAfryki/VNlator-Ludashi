#!/usr/bin/env python3
"""Checks recordings of au-sound-run.sh: per 100 ms segment frequency/level per channel, total tone
length, holes inside the tone and clicks (phase/level discontinuities).  au-sound.py <out dir> [-v]"""
import sys, os, numpy as np
R = 48000
def load(p):
    a = np.fromfile(p, dtype='<f4'); return a[:len(a)//2*2].reshape(-1, 2)
def regions(m, maxgap):
    idx = np.flatnonzero(m)
    if not len(idx): return []
    cut = np.flatnonzero(np.diff(idx) > maxgap)
    s = np.r_[idx[0], idx[cut+1]]; e = np.r_[idx[cut], idx[-1]]
    return list(zip(s, e+1))
def peakfreq(x):
    w = np.hanning(len(x)); s = np.abs(np.fft.rfft(x*w, 1<<16)); k = int(s.argmax())
    if s[k] < 1e-3: return 0
    a, b, c = np.log(s[k-1:k+2]+1e-20); return (k + 0.5*(a-c)/(a-2*b+c)) * R / (1<<16)
def analyze(path, verbose):
    a = load(path); mono = np.abs(a).max(axis=1)
    reg = regions(mono > 2e-3, R//2)
    if not reg: return "SILENT (recording %.1f s)" % (len(a)/R)
    s, e = reg[0][0], reg[-1][1]; x = a[s:e]
    out = ["tone %.3f s" % ((e-s)/R), "lead-in %.2f s" % (s/R)]
    holes = [(b0, b1) for b0, b1 in regions(np.abs(x).max(axis=1) < 5e-4, 1) if b1-b0 >= R//1000]   # >= 1 ms
    out.append("holes>=1ms: %d%s" % (len(holes), "".join(" [@%.3f %.1fms]" % (h0/R, (h1-h0)*1000/R) for h0, h1 in holes[:6])))
    ch = int(np.abs(x).sum(axis=0).argmax()); y = x[:, ch]
    f = peakfreq(y[:R//2]); out.append("freq %.1f" % f)
    out.append("peak L %.3f R %.3f" % tuple(np.abs(x).max(axis=0)))
    # clicks: residual of the pure-sine recurrence, frequency estimated per 50 ms block
    clicks = []; n = R//20
    for i in range(0, len(y)-n, n):
        b = y[max(0, i-2):i+n]; amp = np.sqrt(2)*np.sqrt(np.mean(b**2))
        if amp < 0.01: continue
        fb = peakfreq(b); c = 2*np.cos(2*np.pi*fb/R)
        r = b[2:] - c*b[1:-1] + b[:-2]
        for j0, j1 in regions(np.abs(r) > 0.08*amp, R//200): clicks.append((i+j0)/R)
    out.append("clicks: %d%s" % (len(clicks), "".join(" @%.3f" % t for t in clicks[:8])))
    if verbose:
        n = R//10
        for i in range(0, len(x), n):
            seg = x[i:i+n]
            if len(seg) < n//4: break
            out.append("\n   %4.1fs L %7.1fHz %.4f  R %7.1fHz %.4f" % (i/R, peakfreq(seg[:,0]), np.sqrt(np.mean(seg[:,0]**2))*1.4142,
                       peakfreq(seg[:,1]), np.sqrt(np.mean(seg[:,1]**2))*1.4142))
    return ", ".join(out)
if __name__ == "__main__":
    d = sys.argv[1]; v = '-v' in sys.argv
    for n in sorted(os.listdir(d)):
        if n.endswith('.f32'): print("%-14s %s" % (n[:-4], analyze(os.path.join(d, n), v)))
