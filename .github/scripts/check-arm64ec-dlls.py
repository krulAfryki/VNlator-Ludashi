#!/usr/bin/env python3
"""Guards the 64-bit Wine DLLs (ARM64X) and programs (ARM64X or ARM64) built by build-wine-patches-arm64ec.sh.

A wrong DLL in lib/wine/aarch64-windows breaks every 64-bit program and the container's own
explorer/services, so each one is compared with a committed description of the DLL the bundled
runtime ships (wine-arm64ec-reference.json).

  reference DIR       write the reference from the shipped DLLs in DIR
  check-vanilla DIR   unpatched build: same machine/hybrid layout, exports, imports, section sizes
  check-patched DIR   patched build: same machine/hybrid layout and exports, no new dependency (but NEW_*)

llvm-readobj is taken from $READOBJ.
"""
import hashlib
import json
import os
import subprocess
import sys

REFERENCE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'wine-arm64ec-reference.json')

# DLL dependencies a patch adds on purpose (all are part of the runtime).
NEW_DEPENDENCIES = {
    'dmime.dll': {'msacm32.dll'},   # DirectMusic backport: compressed waves through ACM
    'dmusic.dll': {'msacm32.dll'},
    'dswave.dll': {'msacm32.dll'},
    'wmadmod.dll': {'winegstreamer.dll'},   # WMA decoder without COM (FAudio)
}

# Functions a patch exports on purpose. All others must stay as they are.
NEW_EXPORTS = {'winegstreamer.dll': {'winegstreamer_create_wma_decoder'}}


def without(exports, names):
    """The exports ("view ordinal name") without [names], numbered as if these had never been there."""
    rows = [e.split(' ', 2) for e in exports]
    gone = [(view, int(ordinal)) for view, ordinal, name in rows if name in names]
    return ['%s %d %s' % (view, int(ordinal) - sum(v == view and o < int(ordinal) for v, o in gone), name)
            for view, ordinal, name in rows if name not in names]


def describe(path, ignore_exports=()):
    out = subprocess.check_output([os.environ.get('READOBJ', 'llvm-readobj'), '--file-headers',
                                   '--coff-load-config', '--coff-imports', '--coff-exports',
                                   '--sections', path], text=True)
    view, kind, ordinal, section = 'arm64', None, None, None
    formats, exports, imports, sections = [], [], {}, {}
    codemap = False
    for line in out.splitlines():
        s = line.strip()
        if s.startswith('Format:'):
            formats.append(s.split()[1])
        elif s.startswith('HybridObject'):
            view = 'ec'
        elif s in ('Import {', 'DelayImport {', 'Export {', 'Section {'):
            kind = s.split()[0]
        elif s.startswith('CodeMap'):
            codemap = True
        elif kind == 'Export' and s.startswith('Ordinal:'):
            ordinal = int(s.split()[1])
        elif s.startswith('Name:'):
            value = s[5:].strip()
            if kind == 'Export':
                exports.append('%s %d %s' % (view, ordinal, value))
            elif kind in ('Import', 'DelayImport'):
                imports.setdefault(view, set()).add(value.lower())
            elif kind == 'Section':
                section = value.split()[0]
        elif kind == 'Section' and s.startswith('VirtualSize:'):
            if not section.startswith(('.debug', '/', '.reloc')):
                sections[section] = int(s.split()[1], 16)
        elif kind in ('Import', 'DelayImport') and s.startswith('Symbol:'):
            imports.setdefault(view + ':symbols', set()).add(s[8:].rsplit(' (', 1)[0])
    exports = without(exports, ignore_exports)
    with open(path, 'rb') as f:
        builtin = b'Wine builtin DLL' in f.read(0x200)
    symbols = sorted('%s %s' % (k, name) for k, v in imports.items() if k.endswith(':symbols') for name in v)
    return {
        'formats': formats,
        'codemap': codemap,
        'builtin': builtin,
        'exports': len(exports),
        'exports_sha256': hashlib.sha256('\n'.join(sorted(exports)).encode()).hexdigest(),
        'imports': {k: sorted(v) for k, v in sorted(imports.items()) if not k.endswith(':symbols')},
        'imports_sha256': hashlib.sha256('\n'.join(symbols).encode()).hexdigest(),
        'sections': sections,
    }


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in ('reference', 'check-vanilla', 'check-patched'):
        sys.exit(__doc__)
    mode, directory = sys.argv[1], sys.argv[2]
    names = sorted(n for n in os.listdir(directory) if n.endswith(('.dll', '.exe', '.ocx', '.acm')))
    if not names:
        sys.exit('no DLLs in ' + directory)

    if mode == 'reference':
        with open(REFERENCE, 'w') as f:
            json.dump({n: describe(os.path.join(directory, n)) for n in names}, f, indent=1, sort_keys=True)
            f.write('\n')
        print('wrote %s (%d DLLs)' % (REFERENCE, len(names)))
        return

    with open(REFERENCE) as f:
        reference = json.load(f)
    failures = []
    for name in names:
        want = reference.get(name)
        if want is None:
            failures.append('%s: not in the reference (run build-wine-patches-arm64ec.sh --update-reference)' % name)
            continue
        got = describe(os.path.join(directory, name), NEW_EXPORTS.get(name, ()) if mode == 'check-patched' else ())
        # DLLs serve ARM64 and x86-64 programs at once; of the programs only some do (cmd.exe), the others are
        # plain ARM64. Either way the file has to be what the runtime ships.
        if got['formats'] != want['formats'] or got['codemap'] != want['codemap'] or not got['builtin']:
            failures.append('%s: not a Wine builtin %s file (%s, codemap %s, builtin %s)'
                            % (name, want['formats'][0], got['formats'], got['codemap'], got['builtin']))
        keys = ['formats', 'exports', 'exports_sha256']
        if mode == 'check-vanilla':
            keys += ['imports', 'imports_sha256', 'sections']
        for key in keys:
            if got[key] != want[key]:
                failures.append('%s: %s differs from the shipped DLL: %s, shipped %s' % (name, key, got[key], want[key]))
        if mode == 'check-patched':
            for view, dlls in got['imports'].items():
                new = set(dlls) - set(want['imports'].get(view, [])) - NEW_DEPENDENCIES.get(name, set())
                if new:
                    failures.append('%s: new %s dependency %s' % (name, view, sorted(new)))
    for failure in failures:
        print('::error::' + failure)
    if failures:
        sys.exit(1)
    print('%s: %d DLLs ok' % (mode, len(names)))


if __name__ == '__main__':
    main()
