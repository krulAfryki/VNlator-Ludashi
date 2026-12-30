#!/usr/bin/env python3
"""tables.py result.txt...: the tables of the fexbox lab (markdown) from the files of fexbox.sh."""
import collections
import os
import re
import statistics
import sys

speed = collections.defaultdict(lambda: collections.defaultdict(list))   # (file, cfg) -> what -> values
tests = collections.defaultdict(lambda: collections.defaultdict(list))   # cfg -> test -> (verdict, detail, file)
machine = {}
for path in sys.argv[1:]:
    name = os.path.basename(path)
    for line in open(path, errors='replace'):
        p = line.split()
        if line.startswith('Model name'):
            machine[name] = line.split(':', 1)[1].strip()
        elif p[:1] == ['speed'] and len(p) > 3:
            cfg, what, rest = p[1], p[3], p[4:]
            d = speed[name, cfg]
            if what in ('vnk', 'bench', 'x87k', 'x87seq'):
                for k, v in zip(rest[::2], rest[1::2]):
                    try:
                        d[what, k].append(float(v))
                    except ValueError:
                        pass
            elif what == 'start-ms':
                d['start', 'ms'] += [float(v) for v in rest]
            elif what == 'cold':
                for k, v in re.findall(r'(first|second)=([0-9.]+)', line):
                    d['cold', k].append(float(v))
            elif what.startswith('memory-'):
                for k, v in re.findall(r'(peak|now)=([0-9]+)', line):
                    d[what, k].append(float(v))
        elif p[:1] == ['test'] and len(p) > 3:
            tests[p[1]][p[2]].append((p[3], ' '.join(p[4:]), name))

files = sorted({f for f, _ in speed})
configs = [c for c in 'fex-stab fex-compat fex-inter fex-perf fex-extreme fex-custom vn-none vn-loads vn-full vn-x87 vn-sf0 stock044'.split()
           if c in {k[1] for k in speed} or c in tests]


def table(title, keys, cell):
    print('\n### %s\n' % title)
    print('| | ' + ' | '.join(c for c in configs) + ' |')
    print('|---' * (len(configs) + 1) + '|')
    for label, key in keys:
        print('| %s | %s |' % (label, ' | '.join(cell(c, key) for c in configs)))


def best(f, cfg, key):
    v = speed.get((f, cfg), {}).get(key)
    return min(v) if v else None


def spread(values, fmt='%.2f'):
    if not values:
        return '-'
    if len(values) == 1:
        return fmt % values[0]
    return (fmt + ' (' + fmt + '-' + fmt + ')') % (statistics.median(values), min(values), max(values))


print('## Speed (%d machines: %s)' % (len(files), ', '.join(sorted({machine.get(f, '?') for f in files}))))
kernels = []
for f in files:
    for what, k in speed[f, 'native'] if (f, 'native') in speed else []:
        if k not in kernels:
            kernels.append(k)
table('vnk.c: time / native time on the same machine (median of the machines, min-max)',
      [(k, ('vnk', k)) for k in kernels],
      lambda c, key: spread([best(f, c, key) / best(f, 'native', key) for f in files
                             if best(f, c, key) and best(f, 'native', key)]))
for f in files:
    table('vnk.c on %s (%s): time / native' % (f, machine.get(f, '?')), [(k, ('vnk', k)) for k in kernels],
          lambda c, key: '%.2f' % (best(f, c, key) / best(f, 'native', key)) if best(f, c, key) and best(f, 'native', key) else '-')

def names(cfg, what):
    out = []
    for f in files:
        for w, k in speed.get((f, cfg), {}):
            if w == what and k not in out:
                out.append(k)
    return out


table('x87k.c (x87 loops of old compilers): time / native time on the same machine',
      [(k, ('x87k', k)) for k in names('native', 'x87k')],
      lambda c, key: spread([best(f, c, key) / best(f, 'native', key) for f in files
                             if best(f, c, key) and best(f, 'native', key)]))
print('\n### x87k.c in ms (median of the machines)\n')
print('| | native | ' + ' | '.join(configs) + ' |')
print('|---' * (len(configs) + 2) + '|')
for k in names('native', 'x87k'):
    cells = [spread([best(f, c, ('x87k', k)) for f in files if best(f, c, ('x87k', k))]) for c in ['native'] + configs]
    print('| %s | %s |' % (k, ' | '.join(cells)))
print('\n### x87seq.c: conversion as Box64 emits it and variants, ms per machine (native code)\n')
print('| machine | ' + ' | '.join(names('native', 'x87seq')) + ' |')
print('|---' * (len(names('native', 'x87seq')) + 1) + '|')
for f in files:
    print('| %s | %s |' % (machine.get(f, f), ' | '.join(
        '%.2f' % best(f, 'native', ('x87seq', k)) if best(f, 'native', ('x87seq', k)) else '-' for k in names('native', 'x87seq'))))

bench = []
for d in speed.values():
    for what, k in d:
        if what == 'bench' and k not in bench:
            bench.append(k)
table('bench.c: time / time of vn-none on the same machine', [(k, ('bench', k)) for k in bench],
      lambda c, key: spread([best(f, c, key) / best(f, 'vn-none', key) for f in files
                             if best(f, c, key) and best(f, 'vn-none', key)]))


def med(cfg, key, pick):
    return [pick(speed[f, cfg][key]) for f in files if speed.get((f, cfg), {}).get(key)]


table('Start-up, translation of cold code, memory (median of the machines, min-max)',
      [('start of hello.exe, ms', ('start', 'ms')), ('4000 functions, first run, ms', ('cold', 'first')),
       ('the same again, ms', ('cold', 'second')), ('peak memory, hello, MB', ('memory-hello', 'peak')),
       ('peak memory, 4000 functions, MB', ('memory-cold', 'peak'))],
      lambda c, key: spread(med(c, key, statistics.median), '%.0f'))

print('\n## Tests that failed (failed runs / runs)\n')
for c in configs:
    bad = []
    for t, runs in tests.get(c, {}).items():
        f = [r for r in runs if r[0] == 'FAIL']
        if f:
            bad.append('- `%s` %d/%d: %s' % (t, len(f), len(runs), f[0][1][:220]))
    total = len(tests.get(c, {}))
    print('### %s: %d of %d tests failed\n' % (c, len(bad), total))
    print('\n'.join(bad) + '\n' if bad else '', end='')
print('\n## Information lines (probe, litmus, warnings)\n')
for c in configs:
    for t, runs in tests.get(c, {}).items():
        info = sorted({r[1] for r in runs if r[0] == 'INFO'})
        if info:
            print('- %s %s: %s' % (c, t, ' / '.join(info)[:400]))
