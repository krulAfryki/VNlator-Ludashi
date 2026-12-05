#!/usr/bin/env python3
"""Fails if any ELF file under the given directory has a PT_LOAD segment whose file offset and
virtual address are not congruent modulo its alignment (Android's linker refuses such files).
Usage: elf-align-check.py DIR"""
import os
import struct
import sys


def check(path):
    with open(path, 'rb') as f:
        b = f.read(1 << 16)
    if b[:4] != b'\x7fELF' or b[4] != 2:
        return None
    end = '<' if b[5] == 1 else '>'
    phoff, = struct.unpack_from(end + 'Q', b, 0x20)
    phentsize, phnum = struct.unpack_from(end + 'HH', b, 0x36)
    with open(path, 'rb') as f:
        f.seek(phoff)
        ph = f.read(phentsize * phnum)
    for i in range(phnum):
        ptype, _, off, vaddr, _, _, _, align = struct.unpack_from(end + 'IIQQQQQQ', ph, i * phentsize)
        if ptype == 1 and align > 1 and off % align != vaddr % align:
            return 'LOAD %d offset %#x vaddr %#x align %#x' % (i, off, vaddr, align)
    return ''


def main(root):
    bad = n = 0
    for d, _, files in os.walk(root):
        for name in files:
            p = os.path.join(d, name)
            if os.path.islink(p) or not os.path.isfile(p):
                continue
            r = check(p)
            if r is None:
                continue
            n += 1
            if r:
                bad += 1
                print('misaligned', p, r)
    print('checked', n, 'ELF files, misaligned:', bad)
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1]))
