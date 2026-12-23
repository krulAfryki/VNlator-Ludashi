#!/usr/bin/env python3
"""check-binary-patches.py PATCHES.json RUNTIME_DIR

Applies the byte patches of assets/wine_binary_patches to the runtime that goes into the APK (in
memory) and fails when a file is not one of the builds they were made for or the result differs.
"""
import hashlib
import json
import os
import sys

patches = json.load(open(sys.argv[1]))['patches']
failed = False
for name in sorted({p['file'] for p in patches}):
    with open(os.path.join(sys.argv[2], name), 'rb') as f:
        data = bytearray(f.read())
    start = digest = hashlib.sha256(data).hexdigest()
    last = [p for p in patches if p['file'] == name]
    known = {p[k] for p in last for k in ('sha256', 'sha256_patched')}
    problem = None if digest in known else 'unknown build'
    count = 0
    for patch in last:
        if digest != patch['sha256']:
            continue
        for edit in patch['edits']:
            old, new = bytes.fromhex(edit['from']), bytes.fromhex(edit['to'])
            if len(old) != len(new) or data[edit['offset']:edit['offset'] + len(old)] != old:
                problem = 'unexpected bytes at %d' % edit['offset']
            data[edit['offset']:edit['offset'] + len(new)] = new
        digest = hashlib.sha256(data).hexdigest()
        if digest != patch['sha256_patched']:
            problem = 'patched file has hash ' + digest
        count += 1
    print('%s %s: %s' % (name, start[:12], problem or '%d patch(es) apply' % count))
    if problem:
        print('::error::byte patches of %s: %s (%s)' % (name, problem, start))
        failed = True
sys.exit(1 if failed else 0)
