#!/usr/bin/env python3
"""A test exe on this x86 PC and on WoWBox64 under qemu (environment as fuzz.py): prints the lines that differ.
  fixed.py [--presets a,b] [--show N] EXE DLL...        (exe and dll paths; EXE ARGS in $ARGS)
--expect FILE writes the x86 lines that every preset given reproduces: fixed-expected/<name>.txt for arm-run.sh, written
with all six presets and a build with every patch, so that what is left wrong on purpose (README.md) is not in them."""
import argparse, collections, os, re, shutil, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fuzz

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('exe'); ap.add_argument('dlls', nargs='+')
    ap.add_argument('--presets', default='tso,compat'); ap.add_argument('--show', type=int, default=20)
    ap.add_argument('--time', type=int, default=120); ap.add_argument('--expect')
    a = ap.parse_args()
    fuzz.enter_qemu()
    args = os.environ.get('ARGS', '').split()
    shutil.copy(a.exe, fuzz.WORK + '/fixed.exe')
    host = fuzz.Host()
    want = fuzz._run([host.wine, fuzz.WORK + '/fixed.exe'] + args, host.env, a.time, fuzz.WORK)[0].strip().split('\n')
    keep = want
    for dll in a.dlls:
        for preset in a.presets.split(','):
            arm = fuzz.Arm(os.path.abspath(dll), preset)
            shutil.copy(a.exe, arm.c + '/t/fixed.exe')
            got = fuzz._run([arm.w + '/loader/wine', 'C:\\t\\fixed.exe'] + args, arm.env, a.time, fuzz.WORK)[0].strip().split('\n')
            arm.close()
            seen = set(got)
            keep = [x for x in keep if x in seen]
            bad = [(x, y) for x, y in zip(want, got + ['(no more output)'] * (len(want) - len(got))) if x != y]
            kinds = collections.Counter(x.split('/')[0].split()[0] for x, y in bad)
            print('== %s %s: %d of %d lines differ (%d printed) %s' %
                  (os.path.basename(dll), preset, len(bad), len(want), len(got), dict(kinds)), flush=True)
            shown = collections.Counter()
            for x, y in bad:
                k = x.split('/')[0].split()[0]
                if shown[k] < a.show:
                    shown[k] += 1
                    print('  x86  ', x, '\n  box  ', y)
    if a.expect:
        open(a.expect, 'w').write(''.join(x + '\n' for x in keep))
        print('%s: %d of %d lines' % (a.expect, len(keep), len(want)))

if __name__ == '__main__':
    main()
