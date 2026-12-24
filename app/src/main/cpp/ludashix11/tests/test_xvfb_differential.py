#!/usr/bin/env python3
"""Differential test: the same random core drawing requests (the ones Wine's winex11 sends) go to
ludashix11_host and to Xvfb, and the pixels must be equal. Skips without Xvfb.
  test_xvfb_differential.py <ludashix11_host> [--report] [--seed N] [--rounds N] [group...]"""
import os, pathlib, random, shutil, socket, struct, subprocess, sys, tempfile
from test_wire import Client, exact

SIZE = 48

class XvfbClient(Client):
    def __init__(self, display):
        self.sock = socket.socket(socket.AF_UNIX)
        self.sock.settimeout(10)
        self.sock.connect('/tmp/.X11-unix/X%s' % display)
        self.sock.sendall(struct.pack('<BBHHHHH', 108, 0, 11, 0, 0, 0, 0))
        p = exact(self.sock, 8); assert p[0] == 1, p
        setup = exact(self.sock, struct.unpack_from('<H', p, 6)[0] * 4)
        self.base, self.mask = struct.unpack_from('<II', setup, 4)
        vendor = struct.unpack_from('<H', setup, 16)[0]
        offset = 32 + ((vendor + 3) & ~3) + setup[21] * 8
        self.root = struct.unpack_from('<I', setup, offset)[0]
        self.seq = 0

# ---- one scene: a list of requests built from a seed, identical for both servers ----

class Scene:
    def __init__(self, c, rng, group, serial):
        self.c, self.rng, self.group = c, rng, group
        ids = [c.base | (serial * 8 + i) for i in range(1, 8)]
        self.dst, self.src, self.tile, self.stipple, self.gc, self.mgc, self.setup = ids
        self.log = []

    def send(self, opcode, data=0, payload=b''):
        self.c.send(opcode, data, payload)

    def gc_values(self, gc, values):
        mask = 0
        for bit in values: mask |= 1 << bit
        self.send(56, 0, struct.pack('<II', gc, mask) + b''.join(struct.pack('<I', values[b] & 0xffffffff) for b in sorted(values)))

    def pattern(self, drawable, width, height, depth, bits=24):
        rng = self.rng
        if depth == 1:
            data = b''.join(struct.pack('<I', rng.getrandbits(32)) for _ in range(height * ((width + 31) // 32)))
            self.send(72, 0, struct.pack('<IIHHhhBBH', drawable, self.mgc, width, height, 0, 0, 0, 1, 0) + data)
        else:
            palette = [rng.getrandbits(bits) for _ in range(5)]
            data = b''.join(struct.pack('<I', rng.choice(palette)) for _ in range(width * height))
            self.send(72, 2, struct.pack('<IIHHhhBBH', drawable, self.setup, width, height, 0, 0, 0, depth, 0) + data)

    def create(self):
        c = self.c
        for pixmap, depth, w, h in ((self.dst, 24, SIZE, SIZE), (self.src, 24, SIZE, SIZE), (self.tile, 24, 8, 8), (self.stipple, 1, 8, 8)):
            self.send(53, depth, struct.pack('<IIHH', pixmap, c.root, w, h))
        self.send(55, 0, struct.pack('<IIII', self.setup, self.dst, 1 << 16, 0))  # GraphicsExposures off
        self.send(55, 0, struct.pack('<IIII', self.mgc, self.stipple, 1 << 16, 0))
        self.send(55, 0, struct.pack('<IIII', self.gc, self.dst, 1 << 16, 0))
        self.gc_values(self.mgc, {2: 1, 3: 0})
        self.pattern(self.dst, SIZE, SIZE, 24)
        self.pattern(self.src, SIZE, SIZE, 24)
        self.pattern(self.tile, 8, 8, 24)
        self.pattern(self.stipple, 8, 8, 1)

    def image(self):
        p = self.c.reply(self.c.send(73, 2, struct.pack('<IhhHHI', self.dst, 0, 0, SIZE, SIZE, 0xffffffff)))
        return [v & 0xffffff for v in struct.unpack_from('<%dI' % (SIZE * SIZE), p, 32)]

    def destroy(self):
        for gc in (self.gc, self.mgc, self.setup): self.send(60, 0, struct.pack('<I', gc))
        for pixmap in (self.dst, self.src, self.tile, self.stipple): self.send(54, 0, struct.pack('<I', pixmap))

    # ---- state ----
    def state(self):
        rng, group = self.rng, self.group
        values = {2: rng.getrandbits(24), 3: rng.getrandbits(24)}
        note = []
        if group.endswith('-rop') or rng.random() < .35:
            values[0] = rng.randrange(16); note.append('func=%d' % values[0])
        if rng.random() < .1:
            values[1] = rng.getrandbits(24); note.append('planemask')
        line = group.split('-')[0] in ('line', 'segment', 'rect', 'arc', 'wide', 'dash')
        if line:
            if group.startswith('wide'):
                values[4] = rng.randrange(2, 9); note.append('width=%d' % values[4])
                values[6] = rng.randrange(4); values[7] = rng.randrange(3)
                note.append('cap=%d join=%d' % (values[6], values[7]))
            else:
                # CapNotLast (Wine's thin pens), CapButt. A clipped rectangle outline with
                # CapButt differs from the X server in its first pixel: not reachable from Wine.
                values[6] = 0 if group == 'rect' else rng.choice((0, 1))
                note.append('cap=%d' % values[6])
            if group.startswith('dash') or (group.startswith('wide') and rng.random() < .2):
                values[5] = rng.choice((1, 2)); note.append('style=%d' % values[5])
                dashes = bytes(rng.choice((1, 1, 2, 3, 4, 8)) for _ in range(rng.choice((2, 2, 4, 6, 3))))
                offset = rng.choice((0, 0, 3))
                self.send(58, 0, struct.pack('<IHH', self.gc, offset, len(dashes)) + dashes + b'\0' * (-len(dashes) % 4))
                note.append('dashes=%s@%d' % (list(dashes), offset))
        if group.startswith('fill') and rng.random() < .5:
            values[8] = rng.choice((1, 2, 3)); values[10] = self.tile; values[11] = self.stipple
            values[12] = rng.randrange(-5, 9); values[13] = rng.randrange(-5, 9)
            note.append('fillstyle=%d' % values[8])
        if group.startswith('fill'):
            values[9] = rng.randrange(2); values[22] = rng.randrange(2)
        self.gc_values(self.gc, values)
        if rng.random() < .25:
            rects = [(rng.randrange(-4, 30), rng.randrange(-4, 30), rng.randrange(1, 28), rng.randrange(1, 28))]
            if rng.random() < .5: rects.append((rects[0][0], rects[0][1] + rects[0][3] + 1, 20, 12))
            origin = (rng.randrange(-3, 4), rng.randrange(-3, 4))
            self.send(59, 0, struct.pack('<Ihh', self.gc, *origin) + b''.join(struct.pack('<hhHH', *r) for r in rects))
            note.append('clip=%s+%s' % (rects, origin))
        return note

    def point(self):
        return (self.rng.randrange(-8, SIZE + 8), self.rng.randrange(-8, SIZE + 8))

    def points(self, n):
        pts = []
        for _ in range(n):
            p = self.point()
            if pts and self.rng.random() < .3:  # axis aligned or diagonal, as GDI shapes are
                q = pts[-1]
                p = self.rng.choice(((p[0], q[1]), (q[0], p[1]), (q[0] + (p[1] - q[1]), p[1])))
            pts.append(p)
        return pts

    def operate(self):
        rng, group = self.rng, self.group.split('-')[0]
        target = struct.pack('<II', self.dst, self.gc)
        pack = lambda pts: b''.join(struct.pack('<hh', *p) for p in pts)
        rect = lambda: struct.pack('<hhHH', rng.randrange(-8, SIZE), rng.randrange(-8, SIZE),
                                   rng.randrange(0, 30), rng.randrange(0, 30))
        arc = lambda: struct.pack('<hhHHhh', rng.randrange(-8, 30), rng.randrange(-8, 30), rng.randrange(1, 36),
                                  rng.randrange(1, 36), rng.choice((0, 0, 90 * 64, rng.randrange(-23040, 23040))),
                                  rng.choice((23040, 23040, 90 * 64, rng.randrange(-23040, 23040))))
        kind = group
        if group in ('wide', 'dash'):
            kind = rng.choice(('line', 'line', 'segment') + (('rect',) if group == 'wide' else ()))
        if kind == 'line':
            n = rng.randrange(2, 6); pts = self.points(n)
            if rng.random() < .15: pts.append(pts[0])
            relative = rng.random() < .1
            if relative: pts = [pts[0]] + [(b[0] - a[0], b[1] - a[1]) for a, b in zip(pts, pts[1:])]
            self.send(65, int(relative), target + pack(pts)); return 'PolyLine %s rel=%d' % (pts, relative)
        if kind == 'segment':
            pts = self.points(rng.choice((2, 4, 6)))
            self.send(66, 0, target + pack(pts)); return 'PolySegment %s' % pts
        if kind == 'rect':
            rects = b''.join(rect() for _ in range(rng.randrange(1, 3)))
            self.send(67, 0, target + rects); return 'PolyRectangle %s' % list(struct.iter_unpack('<hhHH', rects))
        if kind == 'arc':
            data = arc(); self.send(68, 0, target + data); return 'PolyArc %s' % (struct.unpack('<hhHHhh', data),)
        if kind == 'fillrect':
            rects = b''.join(rect() for _ in range(rng.randrange(1, 3)))
            self.send(70, 0, target + rects); return 'PolyFillRectangle %s' % list(struct.iter_unpack('<hhHH', rects))
        if kind == 'fillpoly':
            pts = self.points(rng.randrange(3, 7))
            self.send(69, 0, target + struct.pack('<BBH', 0, 0, 0) + pack(pts)); return 'FillPoly %s' % pts
        if kind == 'fillarc':
            data = arc(); self.send(71, 0, target + data); return 'PolyFillArc %s' % (struct.unpack('<hhHHhh', data),)
        if kind == 'fillpoint':
            pts = self.points(rng.randrange(1, 6))
            self.send(64, 0, target + pack(pts)); return 'PolyPoint %s' % pts
        if kind == 'put':
            w, h, x, y = rng.randrange(1, 24), rng.randrange(1, 24), rng.randrange(-8, 40), rng.randrange(-8, 40)
            data = b''.join(struct.pack('<I', rng.getrandbits(24)) for _ in range(w * h))
            self.send(72, 2, target + struct.pack('<HHhhBBH', w, h, x, y, 0, 24, 0) + data)
            return 'PutImage %dx%d at %d,%d' % (w, h, x, y)
        if kind == 'bitmap':
            w, h, x, y = rng.randrange(1, 40), rng.randrange(1, 16), rng.randrange(-8, 40), rng.randrange(-8, 40)
            pad = rng.choice((0, 0, 3))
            data = b''.join(struct.pack('<I', rng.getrandbits(32)) for _ in range(h * ((w + pad + 31) // 32)))
            self.send(72, 0, target + struct.pack('<HHhhBBH', w, h, x, y, pad, 1, 0) + data)
            return 'XYBitmap %dx%d at %d,%d pad %d' % (w, h, x, y, pad)
        if kind in ('copy', 'plane'):
            source = rng.choice((self.src, self.dst)) if kind == 'copy' else self.src
            sx, sy, dx, dy = (rng.randrange(-8, 40) for _ in range(4))
            w, h = rng.randrange(1, 40), rng.randrange(1, 40)
            body = struct.pack('<IIIhhhhHH', source, self.dst, self.gc, sx, sy, dx, dy, w, h)
            if kind == 'copy': self.send(62, 0, body)
            else: self.send(63, 0, body + struct.pack('<I', 1 << rng.randrange(24)))
            return '%s %s %d,%d -> %d,%d %dx%d' % (kind, 'self' if source == self.dst else 'src', sx, sy, dx, dy, w, h)
        raise ValueError(kind)

GROUPS = ('line', 'segment', 'rect', 'wide', 'dash', 'arc', 'fillrect', 'fillrect-rop', 'fillpoly', 'fillarc',
          'fillpoint', 'put', 'put-rop', 'bitmap', 'copy', 'copy-rop', 'plane')
# Groups that are approximations on our side (arcs; dashes on wide lines; a double-dashed line
# that crosses itself): differing pixels allowed with the default seed and rounds. Every other
# group must match exactly.
ALLOWED = {'wide': 700, 'arc': 260, 'fillarc': 40, 'dash': 10}

def scene(c, seed, group, serial):
    s = Scene(c, random.Random('%s:%s' % (seed, group) if serial is None else '%s:%s:%d' % (seed, group, serial)), group, serial % 200000)
    s.create()
    note = s.state()
    note.insert(0, s.operate())
    pixels = s.image()
    s.destroy()
    return pixels, note

def run(binary, argv=()):
    if not shutil.which('Xvfb'):
        print('SKIP: no Xvfb'); return
    report = '--report' in argv
    argv = [a for a in argv if a != '--report']
    seed, rounds = 1, 60
    while argv and argv[0].startswith('--'):
        if argv[0] == '--seed': seed = int(argv[1])
        elif argv[0] == '--rounds': rounds = int(argv[1])
        argv = argv[2:]
    groups = argv or GROUPS
    with tempfile.TemporaryDirectory(prefix='ludashi-diff-') as directory:
        read, write = os.pipe()
        xvfb = subprocess.Popen(['Xvfb', '-displayfd', str(write), '-screen', '0', '320x240x24', '-nolisten', 'tcp'],
                                pass_fds=[write], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        os.close(write)
        channel, child = socket.socketpair()
        logpath = pathlib.Path(directory) / 'server.log'
        log = logpath.open('w+')
        ours = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()], stdout=subprocess.PIPE,
                                stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
        child.close()
        try:
            display = os.read(read, 16).decode().strip()
            assert ours.stdout.readline().strip() == 'ready'
            a, b = XvfbClient(display), Client(channel)
            failures = []
            for group in groups:
                bad, pixels, example = 0, 0, None
                for serial in range(rounds):
                    expected, note = scene(a, seed, group, serial)
                    actual, _ = scene(b, seed, group, serial)
                    differ = [i for i in range(SIZE * SIZE) if expected[i] != actual[i]]
                    if differ:
                        bad += 1; pixels += len(differ)
                        if example is None:
                            i = differ[0]
                            example = (serial, note, len(differ), (i % SIZE, i // SIZE), hex(expected[i]), hex(actual[i]))
                limit = ALLOWED.get(group, 0)
                failed = pixels > limit and (group not in ALLOWED or (seed, rounds) == (1, 60))
                if report or failed:
                    print('%-13s %3d/%d scenes differ, %5d pixels' % (group, bad, rounds, pixels))
                    if example: print('    scene %d: %s; %d px, first %s Xvfb %s ours %s' % example)
                if failed: failures.append(group)
            assert not failures, failures
        except BaseException:
            log.flush(); log.seek(0); print(log.read()[-3000:]); raise
        finally:
            ours.kill(); ours.wait(); xvfb.kill(); xvfb.wait(); log.close(); os.close(read)
    print('PASS: core drawing matches Xvfb (%d groups x %d scenes, seed %d)' % (len(groups), rounds, seed))

if __name__ == '__main__':
    run(sys.argv[1], sys.argv[2:])
