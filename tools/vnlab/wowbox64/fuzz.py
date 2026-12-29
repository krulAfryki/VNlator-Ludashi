#!/usr/bin/env python3
"""Differential test of 32-bit x86 code: fuzz.exe (fuzz.c) on this x86 PC against WoWBox64 under qemu (README.md).

  fuzz.py run     [--presets a,b] [--seeds FIRST:COUNT] [--groups N] [--knobs N] [--shrink N] DLL...
  fuzz.py shrink  --presets a --groups N --knobs N DLL SEED
  fuzz.py expect  [--seeds FIRST:COUNT] > fuzz-expected.txt    reference values of the x86 PC for arm-run.sh

Environment: WINE_A64 (ARM64 Wine build), WINE_X86 (x86 wine binary), QEMU_A64 (qemu-aarch64 10),
FUZZ_WORK (default /dev/shm/x86fuzz).
"""
import argparse, hashlib, os, re, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.environ.get('FUZZ_WORK', '/dev/shm/x86fuzz')

# What the app sends to WoWBox64 (Box64PresetManager + WowBox64Env).
def _preset(safe, nan, rnd, big, strong, fwd, wait, mmap32, order=0):
    d = dict(SAFEFLAGS=safe, FASTNAN=nan, FASTROUND=rnd, X87DOUBLE=1, BIGBLOCK=big, STRONGMEM=strong,
             FORWARD=fwd, CALLRET=0, WAIT=wait, ALIGNMENT=0, ORDER=order)
    env = {'BOX64_DYNAREC_' + k: '%d.' % v for k, v in d.items()}
    env.update(BOX64_AVX='0.', BOX64_MMAP32='%d.' % mmap32)
    return env

PRESETS = {
    'tso':    _preset(1, 1, 1, 3, 1, 512, 1, 1),            # Performance (TSO), full order
    'loads':  _preset(1, 1, 1, 3, 1, 512, 1, 1, 1),         # Performance (TSO), ordered loads only
    'perf':   _preset(1, 1, 1, 3, 0, 512, 1, 1),
    'inter':  _preset(2, 1, 0, 1, 0, 128, 1, 1),
    'compat': _preset(2, 0, 0, 0, 1, 128, 1, 0),
    'stab':   _preset(2, 0, 0, 0, 2, 128, 0, 0),
}
# Knobs that keep what a preset gives up on purpose out of the comparison (fuzz.c).
KNOBS = {'tso': 15, 'loads': 15, 'perf': 15, 'inter': 10, 'compat': 8, 'stab': 8}

# CPU features WoWBox64 reads from the registry (on a device wineboot writes them).
CPUS = {
    'phone': {'4030': 0x0020000000000000, '4031': 0x0000000100210000, '4039': 0x0000100000000000, '403A': 0x0000000100000000},
    'plain': {'4030': 0, '4031': 0, '4039': 0, '403A': 0},
}

def quiet_env(prefix):
    e = {k: v for k, v in os.environ.items() if not k.startswith('BOX64_')}
    e.update(WINEPREFIX=prefix, WINEDEBUG='-all', WINEDLLOVERRIDES='winemenubuilder.exe=d;mscoree=d;mshtml=d',
             XDG_RUNTIME_DIR=WORK, LC_ALL='C.UTF-8')
    return e

def build():
    exe = os.path.join(WORK, 'fuzz.exe')
    src = os.path.join(HERE, 'fuzz.c')
    if not os.path.exists(exe) or os.path.getmtime(exe) < os.path.getmtime(src):
        subprocess.check_call(['i686-w64-mingw32-gcc', '-O2', '-march=i686', '-msse2', '-mfpmath=sse', '-mstackrealign', '-static', src, '-o', exe])
    return exe

class Host:
    def __init__(self):
        self.wine = os.environ.get('WINE_X86', '/opt/vnlab/wine/bin/wine')
        self.env = quiet_env(os.path.join(WORK, 'host'))
        self.exe = build()

    def run(self, args, timeout):
        return _run([self.wine, self.exe] + args, self.env, timeout, WORK)

class Arm:
    """WoWBox64 DLL under qemu-aarch64 with an ARM64 Wine; needs to run inside 'unshare -U -r -m' (main does that)."""
    def __init__(self, dll, preset, cpu='phone', extra=None):
        w = os.environ['WINE_A64']
        self.w = w
        prefix = os.path.join(WORK, 'pfx-' + cpu)
        c = os.path.join(prefix, 'drive_c')
        if not os.path.exists(c):
            for d in ('windows/system32', 'windows/syswow64', 't'):
                os.makedirs(os.path.join(c, d))
            os.makedirs(prefix + '/dosdevices', exist_ok=True)
            os.symlink('../drive_c', prefix + '/dosdevices/c:')
            os.symlink('/', prefix + '/dosdevices/z:')
            import glob
            for arch, dst in (('aarch64', 'system32'), ('i386', 'syswow64')):
                for f in glob.glob('%s/dlls/*/%s-windows/*.dll' % (w, arch)):
                    shutil.copy(f, os.path.join(c, 'windows', dst))
            text = 'WINE REGISTRY Version 2\n;; All keys relative to REGISTRY\\\\Machine\n\n#arch=win64\n\n' \
                   '[Hardware\\\\Description\\\\System\\\\CentralProcessor\\\\0] 1700000000\n'
            for k, v in CPUS[cpu].items():
                text += '"CP %s"=hex(b):%s\n' % (k, ','.join('%02x' % b for b in v.to_bytes(8, 'little')))
            open(prefix + '/system.reg', 'w').write(text)
        shutil.copy(dll, c + '/windows/system32/xtajit.dll')
        shutil.copy(build(), c + '/t/fuzz.exe')
        self.c = c
        self.env = quiet_env(prefix)
        self.env.update(PRESETS[preset])
        self.env.update(QEMU_CPU=os.environ.get('QEMU_CPU', 'max,sve=off,sme=off'), QEMU_LD_PREFIX='/usr/aarch64-linux-gnu')
        if extra:
            self.env.update(extra)
        subprocess.call([w + '/server/wineserver', '-k'], env=self.env, stderr=subprocess.DEVNULL)
        subprocess.call([w + '/server/wineserver', '-p60'], env=self.env, stderr=subprocess.DEVNULL)

    def run(self, args, timeout):
        return _run([self.w + '/loader/wine', 'C:\\t\\fuzz.exe'] + args, self.env, timeout, WORK)

    def close(self):
        subprocess.call([self.w + '/server/wineserver', '-k'], env=self.env, stderr=subprocess.DEVNULL)

def _run(cmd, env, timeout, cwd):
    """-> (output, finished). A hang or crash keeps what was printed."""
    out = os.path.join(cwd, 'out.%d.txt' % os.getpid())
    with open(out, 'w') as f:
        p = subprocess.Popen(cmd, env=env, stdout=f, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, start_new_session=True)
        try:
            p.wait(timeout)
        except subprocess.TimeoutExpired:
            os.killpg(p.pid, 9)
            p.wait()
    text = open(out, errors='replace').read().replace('\r', '')
    os.unlink(out)
    return text, text.rstrip().endswith('done')

def hashes(text):
    return {int(m.group(1)): m.group(2) for m in re.finditer(r'^(\d+) ([0-9a-f]{16})', text, re.M)}

def jobs(side, name, joblist, timeout=200):
    """joblist: (seed, groups, knobs, mask) -> list of hashes, 'CRASH' for one that ends the process."""
    res = [None] * len(joblist)
    todo = list(range(len(joblist)))
    while todo:
        text = ''.join('%d %d %d %d %x\n' % ((i,) + tuple(joblist[i])) for i in todo)
        path = os.path.join(WORK, name)
        open(path, 'w').write(text)
        if isinstance(side, Arm):
            shutil.copy(path, side.c + '/t/jobs.txt')
            out, ok = side.run(['jobs', 'C:\\t\\jobs.txt'], timeout)
        else:
            out, ok = side.run(['jobs', 'Z:' + path.replace('/', '\\')], timeout)
        got = hashes(out)
        for i, h in got.items():
            res[i] = h
        rest = [i for i in todo if i not in got]
        if ok or not rest:
            break
        res[rest[0]] = 'CRASH'
        todo = rest[1:]
    return res

def sweep(side, first, count, groups, knobs, timeout, threads=0):
    got, start, end, t0 = {}, first, first + count, time.time()
    if threads:                             # several seeds at once; after a crash the rest is not run
        out, ok = side.run(['threads', str(threads), str(first), str(count), str(groups), str(knobs)], timeout)
        got = hashes(out)
        if not ok and len(got) < count:
            got[min(set(range(first, end)) - set(got))] = 'CRASH'
        return got
    while start < end and time.time() - t0 < timeout:
        out, ok = side.run(['run', str(start), str(end - start), str(groups), str(knobs)], timeout - (time.time() - t0))
        h = hashes(out)
        got.update(h)
        if ok:
            break
        nxt = max(h, default=start - 1) + 1
        if time.time() - t0 >= timeout - 1:
            break
        got[nxt] = 'CRASH'
        start = nxt + 1
    return got

def shrink(host, arm, seed, groups, knobs):
    """Drops items while the two sides still differ. -> drop mask or None when the difference does not show in a job run."""
    def differ(masks):
        jl = [(seed, groups, knobs, m) for m in masks]
        a = jobs(host, 'jobs-host.txt', jl, 60)
        b = jobs(arm, 'jobs-arm.txt', jl, 100)
        return [x != y and x is not None and y is not None for x, y in zip(a, b)]
    if not differ([0])[0]:
        return None
    drop = 0
    while True:
        out, _ = host.run(['dump', str(seed), str(groups), str(knobs), '%x' % drop], 60)
        m = re.search(r'nitems (\d+) groups \d+ dropped (\w+)', out)
        n, eff = int(m.group(1)), int(m.group(2), 16)
        kept = [i for i in range(n) if not eff >> i & 1]
        progress = False
        # halves first, then single items
        for size in (len(kept) // 2, len(kept) // 4, 1):
            if size < 1:
                continue
            cands = []
            for k in range(0, len(kept), size):
                mask = eff
                for i in kept[k:k + size]:
                    mask |= 1 << i
                cands.append(mask)
            for mask, d in zip(cands, differ(cands)):
                if d:
                    drop, progress = mask, True
                    break
            if progress:
                break
        if not progress:
            return eff

def kept_code(host, seed, groups, knobs, mask):
    out, _ = host.run(['dump', str(seed), str(groups), str(knobs), '%x' % mask], 60)
    return [l for l in out.split('\n') if l.startswith('+')], out

def disasm(hexbytes):
    p = os.path.join(WORK, 'code.bin')
    open(p, 'wb').write(bytes.fromhex(hexbytes))
    o = subprocess.run(['i686-w64-mingw32-objdump', '-D', '-b', 'binary', '-mi386', '-Mintel', p], capture_output=True, text=True).stdout
    return [l.split('\t', 2)[2] for l in o.split('\n') if l.count('\t') >= 2]

def report(host, arm, seed, groups, knobs, mask):
    lines, out = kept_code(host, seed, groups, knobs, mask)
    a_out, _ = arm.run(['dump', str(seed), str(groups), str(knobs), '%x' % mask], 100)
    for l in lines:
        f = l.split()
        code = f[-1] if re.fullmatch(r'[0-9a-f]+', f[-1]) and len(f[-1]) % 2 == 0 else ''
        print('   ', ' '.join(f[1:]), ' | ' + '; '.join(re.sub(r'\s+', ' ', x) for x in disasm(code)) if code else '')
    a = [l for l in out.split('\n') if not l.startswith(('+', '-  ', 'CODE', 'nitems', 'items'))]
    b = [l for l in a_out.split('\n') if not l.startswith(('+', '-  ', 'CODE', 'nitems', 'items'))]
    rnd, shown = '', 0
    for x, y in zip(a, b):
        if x.startswith('-- round'):
            rnd = x
        if x != y and shown < 5 and not x.startswith('round hash'):
            xs, ys = x.split(), y.split()
            diff = ['%s / %s' % (p, q) for p, q in zip(xs, ys) if p != q]
            if not shown:
                print('   ', rnd)
            print('    x86 / box64:', ', '.join(diff[:8]) if len(xs) == len(ys) else x + ' / ' + y)
            shown += 1

def enter_qemu():
    """Runs the script again in its own namespace, where ARM64 programs start in $QEMU_A64."""
    if not os.environ.get('FUZZ_NS'):
        os.environ['FUZZ_NS'] = '1'
        os.execvp('unshare', ['unshare', '-U', '-r', '-m', sys.executable, '-I', os.path.abspath(sys.argv[0])] + sys.argv[1:])
    subprocess.check_call(['mount', '-t', 'binfmt_misc', 'none', '/proc/sys/fs/binfmt_misc'])
    qemu = os.environ['QEMU_A64']
    for l in open('/usr/lib/binfmt.d/qemu-aarch64.conf'):
        if l.startswith(':'):
            reg = re.sub(r':/usr/[^:]*:', ':%s:' % qemu, l.strip(), count=1)
            open('/proc/sys/fs/binfmt_misc/register', 'w').write(reg)
            break

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('mode', choices=['run', 'shrink', 'expect'])
    ap.add_argument('args', nargs='*')
    ap.add_argument('--presets', default='tso')
    ap.add_argument('--seeds', default='1:2000')
    ap.add_argument('--groups', type=int, default=63)
    ap.add_argument('--knobs', type=int)
    ap.add_argument('--cpu', default='phone')
    ap.add_argument('--threads', type=int, default=0, help='run the seeds on so many threads at once (1-4)')
    ap.add_argument('--shrink', type=int, default=3, help='how many differing seeds to shrink per preset')
    ap.add_argument('--time', type=int, default=300, help='limit of one sweep, seconds')
    ap.add_argument('--env', default='', help='extra VAR=x,VAR=y')
    a = ap.parse_args()
    os.makedirs(WORK, exist_ok=True)
    first, count = (int(x) for x in a.seeds.split(':'))
    host = Host()
    if a.mode == 'expect':                  # fuzz-expected.txt for arm-run.sh: md5 per 1000 seeds
        for knobs in (15, 10, 8):
            for groups in (1, 27):
                for start in range(first, first + count, 1000):
                    out, ok = host.run(['run', str(start), '1000', str(groups), str(knobs)], 100)
                    assert ok
                    text = ''.join(l + '\n' for l in out.split('\n') if l and l != 'done')
                    print(knobs, groups, start, hashlib.md5(text.encode()).hexdigest())
        return
    enter_qemu()
    extra = dict(x.split('=', 1) for x in a.env.split(',') if x)
    dlls = a.args if a.mode == 'run' else a.args[:1]
    hostcache = {}
    for dll in dlls:
        for preset in a.presets.split(','):
            knobs = KNOBS[preset] if a.knobs is None else a.knobs
            arm = Arm(os.path.abspath(dll), preset, a.cpu, extra)
            try:
                if a.mode == 'shrink':
                    seed = int(a.args[1])
                    mask = shrink(host, arm, seed, a.groups, knobs)
                    if mask is None:
                        print('no difference in seed', seed)
                        continue
                    print('seed %d groups %d knobs %d mask %x' % (seed, a.groups, knobs, mask))
                    report(host, arm, seed, a.groups, knobs, mask)
                    continue
                key = (knobs,)
                if key not in hostcache:
                    hostcache[key] = sweep(host, first, count, a.groups, knobs, a.time, a.threads)
                x = hostcache[key]
                t = time.time()
                y = sweep(arm, first, count, a.groups, knobs, a.time, a.threads)
                bad = [i for i in sorted(y) if y[i] != x.get(i)]
                print('== %s %s cpu=%s groups=%d knobs=%d seeds %d..%d: %d run in %.0f s, %d differ %s' %
                      (os.path.basename(dll), preset, a.cpu, a.groups, knobs, first, first + count - 1, len(y), time.time() - t,
                       len(bad), ' '.join('%d%s' % (i, '(crash)' if y[i] == 'CRASH' else '') for i in bad[:30])), flush=True)
                for seed in bad[:a.shrink]:
                    mask = shrink(host, arm, seed, a.groups, knobs)
                    if mask is None:
                        print('  seed %d: no difference when run alone' % seed)
                        continue
                    print('  seed %d groups %d knobs %d mask %x' % (seed, a.groups, knobs, mask))
                    report(host, arm, seed, a.groups, knobs, mask)
                    sys.stdout.flush()
            finally:
                arm.close()

if __name__ == '__main__':
    main()
