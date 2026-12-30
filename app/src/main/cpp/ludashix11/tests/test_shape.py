#!/usr/bin/env python3
"""SHAPE: shaped windows are drawn and hit only inside their shape, and the region requests give
the same results as on Xvfb (random operations; skipped without Xvfb).
  test_shape.py <ludashix11_host> [--rounds N] [--seed N]"""
import os, pathlib, random, shutil, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client
from test_xvfb_differential import XvfbClient

WIDTH, HEIGHT = 320, 240
RED, GREEN, BLUE = 0xc80000, 0x00c800, 0x0000c8
BOUNDING, CLIP, INPUT = 0, 1, 2
SET, UNION, INTERSECT, SUBTRACT, INVERT = range(5)


class Windows:
    def __init__(self, client):
        self.c = client
        self.next = 1
        self.shape = client.extension('SHAPE')

    def id(self):
        self.next += 1
        return self.c.base | self.next

    def window(self, x, y, w, h, colour, parent=None):
        wid = self.id()
        self.c.send(1, 24, struct.pack('<IIhhHHHHIIII', wid, parent or self.c.root, x, y, w, h, 0, 1, 0,
                                       0x202, colour, 1))  # background pixel, override redirect
        self.c.send(8, payload=struct.pack('<I', wid))
        self.paint(wid, w, h, colour)
        return wid

    def paint(self, wid, w, h, colour):
        gc = self.id()
        self.c.send(55, payload=struct.pack('<IIII', gc, wid, 4, colour))
        self.c.send(70, payload=struct.pack('<IIhhHH', wid, gc, 0, 0, w, h))

    def bitmap(self, w, h, inside):
        """A depth-1 pixmap whose set bits are where inside(x, y) is true."""
        pid, gc = self.id(), self.id()
        self.c.send(53, 1, struct.pack('<IIHH', pid, self.c.root, w, h))
        self.c.send(55, payload=struct.pack('<III', gc, pid, 0))
        stride = (w + 31) // 32 * 4
        data = bytearray(stride * h)
        for y in range(h):
            for x in range(w):
                if inside(x, y):
                    data[y * stride + x // 8] |= 1 << (x % 8)
        # XYBitmap needs foreground 1, background 0
        self.c.send(56, payload=struct.pack('<IIII', gc, 4 | 8, 1, 0))
        self.c.send(72, 0, struct.pack('<IIHHhhBBH', pid, gc, w, h, 0, 0, 0, 1, 0) + bytes(data))
        return pid

    def rectangles(self, wid, rects, kind=BOUNDING, op=SET, x=0, y=0):
        payload = struct.pack('<BBBBIhh', op, kind, 0, 0, wid, x, y)
        payload += b''.join(struct.pack('<hhHH', *r) for r in rects)
        self.c.send(self.shape, 1, payload)

    def mask(self, wid, bitmap, kind=BOUNDING, op=SET, x=0, y=0):
        self.c.send(self.shape, 2, struct.pack('<BBHIhhI', op, kind, 0, wid, x, y, bitmap))

    def combine(self, wid, source, kind, source_kind, op, x=0, y=0):
        self.c.send(self.shape, 3, struct.pack('<BBBBIhhI', op, kind, source_kind, 0, wid, x, y, source))

    def offset(self, wid, kind, x, y):
        self.c.send(self.shape, 4, struct.pack('<BBHIhh', kind, 0, 0, wid, x, y))

    def extents(self, wid):
        p = self.c.reply(self.c.send(self.shape, 5, struct.pack('<I', wid)))
        return (p[8], p[9]) + struct.unpack_from('<hhHHhhHH', p, 12)

    def region(self, wid, kind):
        """The set of pixels of a shape (servers may cut the same region into other boxes)."""
        p = self.c.reply(self.c.send(self.shape, 8, struct.pack('<IBBH', wid, kind, 0, 0)))
        pixels = set()
        for i in range(struct.unpack_from('<I', p, 8)[0]):
            x, y, w, h = struct.unpack_from('<hhHH', p, 32 + i * 8)
            box = {(px, py) for px in range(x, x + w) for py in range(y, y + h)}
            assert not pixels & box, 'boxes overlap'
            pixels |= box
        return pixels

    def child_at(self, x, y):
        self.c.send(41, payload=struct.pack('<IIhhHHhh', 0, self.c.root, 0, 0, 0, 0, x, y))  # WarpPointer
        p = self.c.reply(self.c.send(38, payload=struct.pack('<I', self.c.root)))
        return struct.unpack_from('<I', p, 12)[0]


def differential(a, b, seed, rounds):
    """The same random shape requests on both; a is the reference."""
    for serial in range(rounds):
        results = []
        for windows in (a, b):
            rng = random.Random(seed * 1000 + serial)
            one = windows.window(10, 10, 40, 30, GREEN)
            two = windows.window(30, 20, 35, 45, BLUE)
            out = []
            for step in range(rng.randint(1, 6)):
                target, other = rng.sample([one, two], 2)
                kind, op = rng.choice([BOUNDING, INPUT]), rng.choice([SET, UNION, INTERSECT, SUBTRACT, INVERT])
                what = rng.choice(['rectangles', 'mask', 'nomask', 'combine', 'offset'])
                x, y = rng.randint(-8, 8), rng.randint(-8, 8)
                if what == 'rectangles':
                    rects = [(rng.randint(-5, 35), rng.randint(-5, 35), rng.randint(0, 30), rng.randint(0, 30))
                             for _ in range(rng.randint(0, 5))]
                    windows.rectangles(target, rects, kind, op, x, y)
                elif what == 'mask':
                    w, h = rng.randint(1, 45), rng.randint(1, 35)
                    bits = random.Random(rng.random())
                    cells = {(cx, cy) for cx in range(w // 4 + 1) for cy in range(h // 3 + 1) if bits.random() < .5}
                    windows.mask(target, windows.bitmap(w, h, lambda px, py: (px // 4, py // 3) in cells),
                                 kind, op, x, y)
                elif what == 'nomask':
                    windows.mask(target, 0, kind, SET)
                elif what == 'combine':
                    windows.combine(target, other, kind, rng.choice([BOUNDING, INPUT]), op, x, y)
                else:
                    windows.offset(target, kind, x, y)
                pointer = []
                for _ in range(6):
                    hit = windows.child_at(rng.randint(5, 70), rng.randint(5, 70))
                    pointer.append(1 if hit == one else 2 if hit == two else 0)
                # An X server keeps no shape for an empty request on an unshaped window in the
                # same way in every case, so compare pixel sets and pointer hits, not flags.
                out.append((what, kind, op, [windows.region(w, k) for w in (one, two) for k in (BOUNDING, INPUT)],
                            pointer))
            results.append(out)
            for wid in (one, two):
                windows.c.send(4, payload=struct.pack('<I', wid))
        for step, (expected, actual) in enumerate(zip(*results)):
            assert expected[3] == actual[3], ('regions differ', serial, step, expected[:3])
            assert expected[4] == actual[4], ('pointer hits differ', serial, step, expected[:3], expected[4], actual[4])


def run(binary, rounds, seed):
    with tempfile.TemporaryDirectory(prefix='ludashi-shape-') as directory:
        screen = pathlib.Path(directory) / 'screen.ppm'
        channel, child = socket.socketpair()
        log = open(pathlib.Path(directory) / 'server.log', 'w+')
        env = dict(os.environ, LUDASHI_HOST_INPUT='1', LUDASHI_HOST_SCREEN=str(screen),
                   LUDASHI_HOST_SIZE=f'{WIDTH}x{HEIGHT}')
        server = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()], stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=log, text=True, env=env)
        child.close()

        def command(text):
            server.stdin.write(text + '\n')
            server.stdin.flush()
            while server.stdout.readline().strip() != 'input':
                pass

        def shows(points, what):
            deadline = time.time() + 10
            while True:
                command('screen 0 0')
                if screen.exists():
                    data = screen.read_bytes()
                    start = len(data) - WIDTH * HEIGHT * 3
                    got = {p: int.from_bytes(data[start + (p[1] * WIDTH + p[0]) * 3:][:3], 'big') for p in points}
                    if got == points:
                        return
                assert time.time() < deadline, (what, {p: (hex(points[p]), hex(got[p])) for p in points
                                                       if got[p] != points[p]})
                time.sleep(.02)
        try:
            assert server.stdout.readline().strip() == 'ready'
            command('cursor 0 0')
            c = Client(channel)
            w = Windows(c)
            query = c.reply(c.send(w.shape, 0))
            assert struct.unpack_from('<HH', query, 8) == (1, 1)
            w.window(0, 0, WIDTH, HEIGHT, RED)
            # A shaped window over the whole screen must not hide what is below it.
            top = w.window(0, 0, WIDTH, HEIGHT, GREEN)
            w.rectangles(top, [(100, 50, 60, 40), (100, 90, 20, 20)])
            c.barrier()
            shows({(10, 10): RED, (100, 50): GREEN, (159, 89): GREEN, (160, 89): RED, (99, 50): RED,
                   (119, 109): GREEN, (120, 109): RED, (300, 200): RED}, 'rectangles')
            assert w.child_at(110, 60) == top and w.child_at(10, 10) != top
            assert w.extents(top)[:6] == (1, 0, 100, 50, 60, 60), w.extents(top)
            # Wine's surface shape: a 1-bit mask pixmap.
            ring = w.bitmap(WIDTH, HEIGHT, lambda x, y: 20 <= x < 60 and 20 <= y < 60 and not (30 <= x < 50 and 30 <= y < 50))
            w.mask(top, ring)
            c.barrier()
            shows({(25, 25): GREEN, (40, 40): RED, (59, 59): GREEN, (60, 60): RED, (100, 50): RED}, 'mask')
            assert w.child_at(25, 25) == top and w.child_at(40, 40) != top
            w.offset(top, BOUNDING, 100, 10)
            c.barrier()
            shows({(25, 25): RED, (125, 35): GREEN, (140, 50): RED}, 'offset')
            # The input shape alone: drawn everywhere, clicks pass through (WS_EX_TRANSPARENT).
            w.mask(top, 0)
            w.rectangles(top, [], INPUT)
            c.barrier()
            shows({(10, 10): GREEN, (200, 200): GREEN}, 'shape removed')
            assert w.child_at(10, 10) != top and w.child_at(10, 10)
            w.mask(top, 0, INPUT)
            assert w.child_at(10, 10) == top
            # A shaped parent cuts its child windows too.
            child_window = w.window(0, 0, 100, 100, BLUE, parent=top)
            w.rectangles(top, [(50, 50, 100, 100)])
            c.barrier()
            shows({(25, 25): RED, (75, 75): BLUE, (125, 125): GREEN, (175, 175): RED}, 'child of shaped')
            assert child_window
            # A shape that leaves all of a window visible makes it no special window: the fit
            # game window option still picks it.
            game = w.window(20, 10, WIDTH // 2, HEIGHT // 2, BLUE)
            w.rectangles(game, [(-5, -5, WIDTH, HEIGHT)])
            c.barrier()
            command('app 1 1')
            shows({(1, 1): BLUE, (WIDTH - 2, HEIGHT - 2): BLUE}, 'fit a window with a shape that cuts nothing')
            command('app 1 0')
            c.send(4, payload=struct.pack('<I', game))
            # A shape of very many boxes is drawn a few pixels wider, and hit exactly.
            dense = w.window(0, 0, WIDTH, HEIGHT, BLUE)
            w.mask(dense, w.bitmap(WIDTH, HEIGHT, lambda x, y: x < 200 and (x + y) % 2 == 0))
            c.barrier()
            shows({(10, 10): BLUE, (11, 10): BLUE, (199, 99): BLUE, (210, 200): RED}, 'shape of 24000 boxes')
            assert w.child_at(10, 10) == dense and w.child_at(11, 10) != dense
            c.send(4, payload=struct.pack('<I', dense))
            # Bad requests are errors, not crashes.
            for payload, minor in ((struct.pack('<BBHIhhI', SET, 3, 0, top, 0, 0, 0), 2),
                                   (struct.pack('<BBHIhhI', 5, 0, 0, top, 0, 0, 0), 2),
                                   (struct.pack('<BBHIhhI', SET, 0, 0, top, 0, 0, top), 2),
                                   (struct.pack('<I', 0x1234), 5)):
                c.send(w.shape, minor, payload)
                assert c.packet()[0] == 0, ('no error', minor, payload.hex())
            c.barrier()
            print('PASS: shaped windows are drawn and hit inside their shape only')

            if not shutil.which('Xvfb'):
                print('SKIP: no Xvfb')
                return
            read, write = os.pipe()
            xvfb = subprocess.Popen(['Xvfb', '-displayfd', str(write), '-screen', '0', f'{WIDTH}x{HEIGHT}x24',
                                     '-nolisten', 'tcp'], pass_fds=[write], stdout=subprocess.DEVNULL,
                                    stderr=subprocess.DEVNULL)
            os.close(write)
            try:
                reference = XvfbClient(os.read(read, 16).decode().strip())
                c2 = Client(channel)
                c.sock.close()
                differential(Windows(reference), Windows(c2), seed, rounds)
                print(f'PASS: {rounds} random scenes of shape requests give the regions and pointer hits of Xvfb')
            finally:
                xvfb.kill()
                xvfb.wait()
                os.close(read)
        except BaseException:
            log.flush()
            log.seek(0)
            print(log.read()[-3000:])
            raise
        finally:
            server.kill()
            server.wait()
            log.close()


if __name__ == '__main__':
    args = sys.argv[1:]
    options = {'--rounds': 40, '--seed': 1}
    for name in options:
        if name in args:
            i = args.index(name)
            options[name] = int(args[i + 1])
            del args[i:i + 2]
    run(os.path.abspath(args[0]), options['--rounds'], options['--seed'])
