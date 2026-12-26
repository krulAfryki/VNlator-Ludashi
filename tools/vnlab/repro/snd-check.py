#!/usr/bin/env python3
"""Judges recordings of snd-check.sh.  snd-check.py <out dir> [<out dir 2>] [case...]
noise cases: where each recorded sample lies in the source; "0+48000" = all of it in order, further
pieces are jumps (repeats, gaps, restarts). Tone cases: per channel length, frequency, level, holes and
jumps of phase."""
import sys, os, time, subprocess, signal
import numpy as np
R = 48000

def record(base):
    p = subprocess.Popen(['parec', '-d', 'vnlab.monitor', '--format=float32le', '--rate=48000', '--channels=2',
                          '--latency-msec=20', '--raw'], stdout=subprocess.PIPE)
    signal.signal(signal.SIGTERM, lambda *a: p.terminate())
    n, t0 = 0, 1e18
    with open(base + '.f32', 'wb') as f:
        while True:
            b = p.stdout.read1(65536)
            if not b: break
            now = time.time(); f.write(b); f.flush(); n += len(b)
            t0 = min(t0, now - n / (R * 8))      # wall time of the first sample
    open(base + '.t0', 'w').write('%.4f' % t0)

def noise(frames):
    x = 12345; out = np.empty(frames * 2, np.float32)
    for i in range(frames * 2):
        x = (x * 1103515245 + 12345) & 0xffffffff
        out[i] = ((x >> 16) & 0x3fff) - 8192
    return out.reshape(-1, 2) / 32768

SRC = None
def pieces(a):
    """[(recorded frame, source frame, length)] plus number of recorded non silent frames not found."""
    global SRC
    if SRC is None:
        SRC = noise(48000 * 4)
        SRC_IDX = {}
    idx = getattr(pieces, 'idx', None)
    if idx is None:
        key = np.round(SRC[:, 0] * 32768).astype(np.int64) * 100000 + np.round(SRC[:, 1] * 32768).astype(np.int64)
        idx = pieces.idx = {}
        for i, k in enumerate(key): idx.setdefault(int(k), []).append(i)
    res, lost, i, n = [], 0, 0, len(a)
    loud = np.abs(a).max(axis=1) > 1e-4
    while i < n:
        if not loud[i]: i += 1; continue
        found = None
        k = int(round(float(a[i, 0]) * 32768)) * 100000 + int(round(float(a[i, 1]) * 32768))
        best = 0
        for s in idx.get(k, []):
            m = min(n - i, len(SRC) - s)
            bad = np.flatnonzero(np.abs(a[i:i+m] - SRC[s:s+m]).max(axis=1) > 2.5 / 32768)
            l = int(bad[0]) if len(bad) else m
            if l > best: best, found = l, s
        if best >= 8: res.append((i, found, best)); i += best
        else: lost += 1; i += 1
    return res, lost

def regions(m, maxgap):
    idx = np.flatnonzero(m)
    if not len(idx): return []
    cut = np.flatnonzero(np.diff(idx) > maxgap)
    return list(zip(np.r_[idx[0], idx[cut+1]], np.r_[idx[cut], idx[-1]] + 1))

def freq(x):
    if len(x) < 64: return 0
    s = np.abs(np.fft.rfft(x * np.hanning(len(x)), 1 << 18)); k = int(s.argmax())
    if s[k] < 1e-3 or k == 0: return 0
    a, b, c = np.log(s[k-1:k+2] + 1e-20); return (k + 0.5 * (a - c) / (a - 2*b + c)) * R / (1 << 18)

def channel(y):
    reg = regions(np.abs(y) > 2e-3, R // 4)
    if not reg: return 'silent'
    s, e = reg[0][0], reg[-1][1]; y = y[s:e]
    f = freq(y[:R // 4])
    out = ['%.4fs' % ((e - s) / R), '%.1fHz' % f, 'peak %.3f' % np.abs(y).max()]
    holes = [(a, b) for a, b in regions(np.abs(y) < 5e-4, 1) if b - a >= R // 1000]
    if holes: out.append('holes %d (%s)' % (len(holes), ' '.join('%.3f:%.1fms' % (a / R, (b - a) * 1000 / R) for a, b in holes[:4])))
    # jumps: a sine obeys y[n+1] = 2cos(w) y[n] - y[n-1]
    jumps = []
    for i in range(0, len(y) - 2, R // 50):
        b = y[i:i + R // 50 + 2]
        amp = np.abs(b).max()
        if len(b) < 200 or amp < 0.02: continue
        d = b[2:] + b[:-2]; c = np.dot(d, b[1:-1]) / np.dot(b[1:-1], b[1:-1])
        r = np.abs(d - c * b[1:-1])
        jumps += [(i + j) / R for j, _ in regions(r > max(0.03 * amp, 3e-3 + 0.01 * amp), R // 200)]
    if jumps: out.append('jumps %d (%s)' % (len(jumps), ' '.join('%.3f' % t for t in jumps[:5])))
    return ' '.join(out)

def segments(a, step):
    """Level/frequency of each channel over time, merged while constant."""
    out = []; n = int(R * step)
    for i in range(0, len(a) - n + 1, n):
        v = []
        for c in (0, 1):
            y = a[i:i+n, c]; amp = np.abs(y).max()
            v += [round(float(amp), 3), int(round(freq(y) / 10) * 10) if amp > 2e-3 else 0]
        if not out or v != out[-1][1]: out.append((i / R, v))
    return out

def judge(d, name, verbose=False):
    txt = open(os.path.join(d, name + '.txt'), errors='replace').read()
    info = [l[5:] for l in txt.splitlines() if l.startswith(('INFO ', 'FAIL'))] + [l for l in txt.splitlines() if l.startswith('exit=') and l != 'exit=0']
    a = np.fromfile(os.path.join(d, name + '.f32'), '<f4'); a = a[:len(a) // 2 * 2].reshape(-1, 2)
    loud = np.flatnonzero(np.abs(a).max(axis=1) > 1e-4)
    out = []
    if not len(loud): out.append('silent')
    else:
        marks = [float(l.split()[2]) for l in txt.splitlines() if l.startswith('MARK')]
        try: t0 = float(open(os.path.join(d, name + '.t0')).read())
        except OSError: t0 = 0
        if marks and t0: out.append('onset %+.0fms' % ((t0 + loud[0] / R - marks[0]) * 1000))
        if name.startswith('tail_'):   # per voice: whole length and how much of the 3000 Hz end arrived, ms
            res = []
            for s0, e0 in regions(np.abs(a[:, 0]) > 2e-3, R // 20):
                y = a[s0:e0, 0]; res.append('%.1f/%.1f' % ((e0 - s0) / R * 1000, (np.abs(y) > 0.3).sum() and (np.flatnonzero(np.abs(y) > 0.3)[-1] - np.flatnonzero(np.abs(y) > 0.3)[0]) / R * 1000))
            out.append('voices ' + ' '.join(res))
        elif any(k in name for k in ('noise', 'static', 'loop', 'queue', 'setpos', 'stopplay', 'seek', 'replay_end', 'stopflush',
                                   'wo_small', 'wo_pause', 'wo_reset', 'playsound', 'mci_wave', 'mci_cd_one', 'notify_times', 'cursor', 'focus', 'xa29_voices_')) \
           and not name.startswith('tone_'):
            p, lost = pieces(a)
            out.append('pieces ' + (' '.join('%d+%d' % (s, l) for _, s, l in p[:12]) + (' ...%d' % len(p) if len(p) > 12 else '')))
            gaps = [(p[i+1][0] - p[i][0] - p[i][2]) for i in range(len(p) - 1)]
            if any(g > 0 for g in gaps): out.append('silence between %s' % ' '.join(str(g) for g in gaps[:12]))
            if lost: out.append('unmatched %d' % lost)
        else:
            x = a[loud[0]:loud[-1] + 1]
            if name in ('vol', 'freqchange', 'xa29_ratio'):
                out.append(' | '.join('%.2f:%s/%s %s/%s' % (t, v[0], v[1], v[2], v[3]) for t, v in segments(x, 0.05)))
            elif name == 'fade':
                lv = [float(np.abs(x[i:i+480]).max()) for i in range(0, len(x) - 479, 480)]
                out.append('%.3fs level %.3f..%.4f rises %d' % (len(x) / R, max(lv), min(lv), sum(1 for i in range(1, len(lv)) if lv[i] > lv[i-1] * 1.05)))
                out.append('L ' + channel(a[:, 0]))
            else:
                out.append('L ' + channel(a[:, 0])); out.append('R ' + channel(a[:, 1]))
    w = os.path.join(d, name + '.wav')
    if os.path.exists(w):
        s = np.frombuffer(open(w, 'rb').read()[44:], '<i2').astype(np.float32).reshape(-1, 2) / 32768
        nz = np.flatnonzero(np.abs(s).max(axis=1) > 0.02)
        out = ['file %d frames' % len(s)] + (['first sound %d last %d' % (nz[0], nz[-1]), 'L %.1fHz rms %.4f R %.1fHz rms %.4f' % (
            freq(s[nz[0]+2000:nz[0]+14000, 0]) * 44100 / R, np.sqrt(np.mean(s[nz[0]:nz[-1], 0] ** 2)),
            freq(s[nz[0]+2000:nz[0]+14000, 1]) * 44100 / R, np.sqrt(np.mean(s[nz[0]:nz[-1], 1] ** 2)))] if len(nz) else ['silent'])
    return '; '.join(out + info)

if __name__ == '__main__':
    if sys.argv[1] == '--record': record(sys.argv[2]); sys.exit()
    dirs = [a for a in sys.argv[1:] if os.path.isdir(a)]
    names = [a for a in sys.argv[1:] if not os.path.isdir(a)] or sorted(n[:-4] for n in os.listdir(dirs[0]) if n.endswith('.f32'))
    for n in names:
        print('== ' + n)
        for d in dirs:
            if os.path.exists(os.path.join(d, n + '.f32')):
                print('  %-8s %s' % (os.path.basename(d.rstrip('/'))[:8], judge(d, n)))
