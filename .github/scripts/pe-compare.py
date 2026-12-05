#!/usr/bin/env python3
"""Checks that stripped PE files load exactly like the originals: the headers that matter
(machine, characteristics, DLL characteristics, entry point, image base, data directories,
DOS stub incl. Wine's builtin marker) and byte-identical contents of every non-debug section.
Usage: pe-compare.py original1 stripped1 [original2 stripped2 ...]"""
import struct
import sys


def parse(path):
    b = open(path, 'rb').read()
    pe = struct.unpack_from('<I', b, 0x3c)[0]
    assert b[pe:pe + 4] == b'PE\0\0', path
    nsec = struct.unpack_from('<H', b, pe + 6)[0]
    optsz = struct.unpack_from('<H', b, pe + 20)[0]
    opt = pe + 24
    magic = struct.unpack_from('<H', b, opt)[0]
    ddoff = opt + (96 if magic == 0x10b else 112)
    nd = struct.unpack_from('<I', b, ddoff - 4)[0]
    dd = [struct.unpack_from('<II', b, ddoff + 8 * i) for i in range(nd)]
    secs = {}
    so = opt + optsz
    for i in range(nsec):
        name = b[so + 40 * i:so + 40 * i + 8].rstrip(b'\0')
        vs, va, rs, rp = struct.unpack_from('<IIII', b, so + 40 * i + 8)
        ch = struct.unpack_from('<I', b, so + 40 * i + 36)[0]
        secs[name] = (va, vs, ch, b[rp:rp + min(rs, vs) if vs else rs])
    return dict(
        secs=secs, dd=dd,
        entry=struct.unpack_from('<I', b, opt + 16)[0],
        base=b[opt + 24:opt + 32] if magic == 0x20b else b[opt + 28:opt + 32],
        stub=b[0x40:pe], mach=b[pe + 4:pe + 6], chars=b[pe + 22:pe + 24], dllch=b[opt + 70:opt + 72])


def main(args):
    bad = 0
    for orig, stripped in zip(args[0::2], args[1::2]):
        a, s = parse(orig), parse(stripped)
        ok = all(a[k] == s[k] for k in ('dd', 'entry', 'base', 'stub', 'mach', 'chars', 'dllch'))
        for name, value in a['secs'].items():
            if name.startswith(b'.debug') or name.startswith(b'/'):
                continue
            if s['secs'].get(name) != value:
                ok = False
                print('section differs', orig, name)
        if any(name not in a['secs'] for name in s['secs']):
            ok = False
        if not ok:
            bad += 1
            print('DIFF', orig)
    print('checked', len(args) // 2, 'PE files, mismatches:', bad)
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
