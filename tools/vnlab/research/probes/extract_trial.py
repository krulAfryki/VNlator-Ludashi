import zipfile, sys, os
# usage: extract_trial.py ARCHIVE DEST [cp932]  (names without UTF-8 flag are cp437-decoded mojibake)
arc, dest = sys.argv[1], sys.argv[2]
fix = len(sys.argv) > 3
z = zipfile.ZipFile(arc)
for info in z.infolist():
    name = info.filename
    if fix and not (info.flag_bits & 0x800):
        name = name.encode('cp437').decode('cp932')
    target = os.path.join(dest, name)
    if name.endswith('/'):
        os.makedirs(target, exist_ok=True); continue
    os.makedirs(os.path.dirname(target), exist_ok=True)
    with z.open(info) as src, open(target, 'wb') as dst:
        while True:
            b = src.read(1 << 20)
            if not b: break
            dst.write(b)
print('extracted', len(z.infolist()), 'entries to', dest)
