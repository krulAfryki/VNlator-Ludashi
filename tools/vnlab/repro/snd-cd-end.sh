#!/usr/bin/env bash
# Is the whole CD track heard (wine-patches/mcicda/0003)? Tracks of 225 (3 s), 230, 233 and 234 (whole
# fragments) sectors of noise are played with "play cd from 2 to 3 wait"; recorded and expected length
# in 48 kHz frames must agree.
#   snd-cd-end.sh <dir with snd-check.exe and snd-media.sh files> <wine dir> <prefix>
# Rewrites <dir>/disc. VNLAB/VNLAB_VAR as in lib.sh.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; bin="$(cd "$1" && pwd)"
for n in 225 230 233 234; do
    python3 -I - "$here/snd-check.py" "$bin/disc/.vncdda" "$n" <<'PY'
import importlib.util, sys, numpy as np
spec = importlib.util.spec_from_file_location('s', sys.argv[1]); s = importlib.util.module_from_spec(spec); spec.loader.exec_module(s)
d, n = sys.argv[2], int(sys.argv[3])
np.round(s.noise(n * 588) * 32768).astype('<i2').tofile(d + '/track02.bin'); np.zeros(150 * 1176, '<i2').tofile(d + '/track03.bin')
open(d + '/toc.txt', 'w').write('1 data 0 -\n2 audio 100 track02.bin\n3 audio %d track03.bin\nleadout %d\n' % (100 + n, 250 + n))
PY
    "$here/snd-check.sh" "$bin/cd$n" "$bin" "$2" "$3" mci_cd_one > /dev/null
    python3 -I - "$bin/cd$n/mci_cd_one.f32" "$n" <<'PY'
import sys, numpy as np
a = np.fromfile(sys.argv[1], '<f4').reshape(-1, 2); nz = np.flatnonzero(np.abs(a).max(1) > 1e-4); n = int(sys.argv[2])
print(n, 'sectors: recorded', nz[-1] - nz[0] + 1 if len(nz) else 0, 'expected', n * 640)
PY
done
