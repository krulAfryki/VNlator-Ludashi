#!/usr/bin/env python3
"""rzip.py <outdir> <url> [referer] [--list] : pull only PE-ish members out of a remote zip with HTTP Range reads."""
import io, os, sys, zipfile, urllib.request, re, json
EXT = ('.exe','.dll','.tpm','.ax','.flt','.asi','.acm','.ocx','.cpl','.drv','.dpl','.bpl','.sys','.spm','.plg','.pak_','.x32','.x86','.mix','.scr','.xpi')
UA = {'User-Agent': 'Mozilla/5.0 (lab-client)'}
class R(io.RawIOBase):
    B = 1 << 18
    def __init__(s, url, ref):
        s.h = dict(UA)
        if ref: s.h['Referer'] = ref
        s.url = url; s.pos = 0; s.cache = {}; s.fetched = 0
        r = urllib.request.urlopen(urllib.request.Request(url, headers={**s.h, 'Range': 'bytes=0-0'}), timeout=60)
        cr = r.headers.get('Content-Range')
        if r.status != 206 or not cr: raise RuntimeError('no range support %s %s' % (r.status, cr))
        s.size = int(cr.rsplit('/', 1)[1])
    def seekable(s): return True
    def readable(s): return True
    def seek(s, o, w=0):
        s.pos = o if w == 0 else s.pos + o if w == 1 else s.size + o
        return s.pos
    def tell(s): return s.pos
    def get(s, a, b):
        for t in range(4):
            try:
                d = urllib.request.urlopen(urllib.request.Request(s.url, headers={**s.h, 'Range': 'bytes=%d-%d' % (a, b - 1)}), timeout=90).read()
                if len(d) == b - a: s.fetched += len(d); return d
            except Exception as e:
                err = e
        raise RuntimeError('range failed %r' % (locals().get('err'),))
    def read(s, n=-1):
        if n < 0: n = s.size - s.pos
        n = min(n, s.size - s.pos)
        if n <= 0: return b''
        if n > s.B * 2:
            d = s.get(s.pos, s.pos + n); s.pos += n; return d
        out = b''
        while n:
            i = s.pos // s.B
            if i not in s.cache:
                if len(s.cache) > 40: s.cache.clear()
                s.cache[i] = s.get(i * s.B, min((i + 1) * s.B, s.size))
            o = s.pos - i * s.B
            c = s.cache[i][o:o + n]
            out += c; s.pos += len(c); n -= len(c)
        return out
def fix(n, info):
    if not info.flag_bits & 0x800:
        for enc in ('cp932',):
            try: return info.orig_filename.encode('cp437').decode(enc)
            except Exception: pass
    return n
def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    out, url = args[0], args[1]
    ref = args[2] if len(args) > 2 else ''
    f = R(url, ref)
    z = zipfile.ZipFile(f)
    infos = z.infolist()
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, 'listing.txt'), 'w') as L:
        for i in infos: L.write('%d\t%s\n' % (i.file_size, fix(i.filename, i)))
    if '--list' in sys.argv: print(len(infos), 'entries', f.size); return
    total = 0; got = 0
    for i in infos:
        n = fix(i.filename, i).replace('\\', '/')
        if i.is_dir() or not n.lower().endswith(EXT): continue
        if i.file_size > 90e6 or total + i.file_size > 400e6: print('skip big', n, i.file_size); continue
        parts = [p for p in n.split('/') if p not in ('', '.', '..')]
        dst = os.path.join(out, *[p[:80] for p in parts])
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        try:
            data = z.read(i)
        except Exception as e:
            print('fail', n, e); continue
        open(dst, 'wb').write(data); total += len(data); got += 1
    print(url, 'got', got, 'files', total >> 20, 'MiB; fetched', f.fetched >> 20, 'of', f.size >> 20)
main()
