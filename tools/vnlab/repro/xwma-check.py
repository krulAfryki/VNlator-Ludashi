"""xwma-check.py <record.f32> <file.xwma> <mode>: the recording (float32 stereo 48 kHz) against ffmpeg's
decode of the same file, cut as the mode plays it."""
import subprocess, sys
import numpy as np

rec = np.fromfile(sys.argv[1], np.float32).reshape(-1, 2)[:, 0].astype(np.float64)
ref = np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', sys.argv[2], '-f', 'f32le', '-'],
                                   capture_output=True, check=True).stdout, np.float32).reshape(-1, 2)[:, 0]
r, mode = 48000, sys.argv[3]
if mode == 'loop':
    ref = np.concatenate([ref[:r * 3 // 2]] + [ref[r:r * 3 // 2]] * 3 + [ref[r * 3 // 2:3 * r]])
elif mode == 'seek':
    ref = ref[7 * r + 123:9 * r + 123]
elif mode == 'twice':
    ref = np.concatenate([ref, ref])
elif mode == 'short':
    ref = ref[:r // 10]
nz = np.nonzero(np.abs(rec) > 1e-4)[0]
if not len(nz):
    sys.exit('silent')
n = 1 << int(np.ceil(np.log2(len(rec) + len(ref))))
c = np.fft.irfft(np.fft.rfft(rec, n) * np.conj(np.fft.rfft(ref.astype(np.float64), n)), n)
off = int(np.argmax(c[:len(rec)]))
# compare in 100 ms pieces at the found offset
bad = []
step = r // 10
for i in range(0, len(ref) - step + 1, step):
    a, b = ref[i:i + step], rec[off + i:off + i + step]
    if len(b) < step:
        bad.append((i / r, 'missing'))
        break
    err = np.sqrt(np.mean((a - b) ** 2))
    lvl = np.sqrt(np.mean(a ** 2))
    if err > max(0.05 * lvl, 2e-3):
        bad.append((round(i / r, 1), round(float(err / (lvl + 1e-9)), 2)))
end = off + len(ref)
tail = float(np.abs(rec[end + 480:]).max()) if end + 480 < len(rec) else 0.0
print('offset %d, %d ref frames, sound %.3f s, pieces differing: %d %s, level after the end %.3f'
      % (off, len(ref), (nz[-1] - nz[0]) / r, len(bad), bad[:6], tail))
