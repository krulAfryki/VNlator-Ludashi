#!/usr/bin/env python3
"""Turns pesample output into CPU time per module and per PE function.

  pesym.py SAMPLES [--comm RE] [--top N] [--stacks FUNC]
  PE modules (.dll/.exe/.drv/...) run emulated on the phone, ELF modules (.so) natively.
  Symbols come from the unstripped DLLs of the lab build tree when present, else from the file itself."""
import argparse, bisect, collections, os, re, struct, subprocess

BUILD = '/opt/vnlab/build/i386/dlls'
PE_EXT = ('.dll', '.exe', '.drv', '.ocx', '.ax', '.acm', '.ds', '.cpl', '.sys')

def pe_info(path):
    with open(path, 'rb') as f:
        d = f.read(4096)
    e = struct.unpack_from('<I', d, 0x3c)[0]
    opt = e + 24
    magic = struct.unpack_from('<H', d, opt)[0]
    base = struct.unpack_from('<I', d, opt + 28)[0] if magic == 0x10b else struct.unpack_from('<Q', d, opt + 24)[0]
    return base, struct.unpack_from('<I', d, opt + 56)[0]

def exports(path):
    d = open(path, 'rb').read()
    e = struct.unpack_from('<I', d, 0x3c)[0]
    nsec, optsize = struct.unpack_from('<H', d, e + 6)[0], struct.unpack_from('<H', d, e + 20)[0]
    opt = e + 24
    rva = struct.unpack_from('<I', d, opt + (96 if struct.unpack_from('<H', d, opt)[0] == 0x10b else 112))[0]
    secs = [struct.unpack_from('<IIII', d, opt + optsize + 40 * i + 8) for i in range(nsec)]
    def off(r):
        for vsize, va, rsize, raw in secs:
            if va <= r < va + max(vsize, rsize):
                return r - va + raw
    if not rva:
        return []
    n, funcs, names, ords = struct.unpack_from('<IIII', d, off(rva) + 24)
    res = []
    for i in range(n):
        o = off(struct.unpack_from('<I', d, off(names) + 4 * i)[0])
        ordinal = struct.unpack_from('<H', d, off(ords) + 2 * i)[0]
        res.append((struct.unpack_from('<I', d, off(funcs) + 4 * ordinal)[0], d[o:d.index(b'\0', o)].decode()))
    return res

symcache = {}
def symbols(path):
    if path in symcache:
        return symcache[path]
    name = os.path.basename(path)
    src = os.path.join(BUILD, name.rsplit('.', 1)[0], 'i386-windows', name)
    if not (os.path.exists(src) and '/i386-windows/' in path):
        src = path
    syms = []
    try:
        base, _ = pe_info(src)
        nm = 'x86_64-w64-mingw32-nm' if '/x86_64-windows/' in path else 'i686-w64-mingw32-nm'
        out = subprocess.run([nm, '-n', '--defined-only', src], capture_output=True, text=True).stdout
        for line in out.splitlines():
            p = line.split()
            if len(p) == 3 and p[1] in 'tT' and not p[2].startswith(('.', '__dwarf')):
                syms.append((int(p[0], 16) - base, p[2].lstrip('_').split('@')[0]))
        if not syms:                      # stripped: the export table
            syms = exports(src)
    except Exception:
        pass
    symcache[path] = (sorted(syms), [s[0] for s in sorted(syms)])
    return symcache[path]

ap = argparse.ArgumentParser()
ap.add_argument('file')
ap.add_argument('--comm', default='')
ap.add_argument('--top', type=int, default=25)
ap.add_argument('--stacks', help='print the call chains that contain this function')
ap.add_argument('--under', help='print the call chains of kernel (\'kernel\') or one module\'s samples')
args = ap.parse_args()

maps = collections.defaultdict(dict)     # pid -> start -> (end, offset, path)
samples = []
hz = 2000
for line in open(args.file, errors='replace'):
    p = line.split()
    if not p:
        continue
    if p[0] == 'H':
        hz = int(p[1])
    elif p[0] == 'M':
        f = line.rstrip('\n').split(None, 7)
        if len(f) < 8:
            continue
        a, b = (int(x, 16) for x in f[2].split('-'))
        maps[int(f[1])][a] = (b, int(f[4], 16), f[7])
    elif p[0] == 'S':
        samples.append((int(p[1]), p[2], p[3:]))

index = {}
def resolve(pid, ip):
    if pid not in index:
        starts = sorted(maps[pid])
        pes = []
        for s in starts:
            end, off, path = maps[pid][s]
            if off == 0 and path.lower().endswith(PE_EXT) and os.path.exists(path):
                try:
                    pes.append((s, s + pe_info(path)[1], path))
                except Exception:
                    pass
        index[pid] = (starts, pes)
    starts, pes = index[pid]
    for s, e, path in pes:
        if s <= ip < e:
            syms, addrs = symbols(path)
            i = bisect.bisect_right(addrs, ip - s) - 1
            return os.path.basename(path), syms[i][1] if i >= 0 else '?', True
    i = bisect.bisect_right(starts, ip) - 1
    if i >= 0 and ip < maps[pid][starts[i]][0]:
        return os.path.basename(maps[pid][starts[i]][2]), '', False
    return '[anon]', '', False

mods = collections.Counter()
funcs = collections.Counter()
incl = collections.Counter()
stacks = collections.Counter()
under = collections.Counter()
total = pe = 0
for pid, comm, ips in samples:
    if args.comm and not re.search(args.comm, comm):
        continue
    total += 1
    if not ips or ips[0] == 'K' or ips[-1] == 'K':
        mods['[kernel]'] += 1
        if args.under == 'kernel':
            under[' < '.join(m + '!' + f if f else m for m, f, p in (resolve(pid, int(x, 16)) for x in ips if x != 'K'))[:600]] += 1
        continue
    chain = [resolve(pid, int(x, 16)) for x in ips]
    mod, fn, is_pe = chain[0]
    mods[mod] += 1
    if args.under and mod.startswith(args.under):
        under[' < '.join(m + '!' + f if f else m for m, f, p in chain)[:600]] += 1
    if is_pe:
        pe += 1
        funcs[mod + '!' + fn] += 1
    for k in {m + '!' + f for m, f, p in chain if p}:
        incl[k] += 1
    if args.stacks and any(f == args.stacks for _, f, _ in chain):
        stacks[' < '.join(m + '!' + f if p else m for m, f, p in chain[:12])] += 1

ms = 1000.0 / hz
print('total %.0f ms CPU, in PE code (emulated on the phone) %.0f ms (%.1f%%)' % (total * ms, pe * ms, 100.0 * pe / max(total, 1)))
print('\n-- modules (self) --')
for m, n in mods.most_common(14):
    print('%8.0f ms  %s' % (n * ms, m))
print('\n-- PE functions (self) --')
for m, n in funcs.most_common(args.top):
    print('%8.0f ms  %s' % (n * ms, m))
print('\n-- PE functions (in the stack) --')
for m, n in incl.most_common(args.top):
    print('%8.0f ms  %s' % (n * ms, m))
if args.stacks:
    print('\n-- stacks with %s --' % args.stacks)
    for s, n in stacks.most_common(8):
        print('%8.0f ms  %s' % (n * ms, s))
if args.under:
    print('\n-- stacks under %s --' % args.under)
    for s, n in under.most_common(12):
        print('%8.0f ms  %s' % (n * ms, s))
