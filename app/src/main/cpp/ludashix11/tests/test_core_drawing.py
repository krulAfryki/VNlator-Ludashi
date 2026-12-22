#!/usr/bin/env python3
"""Core drawing requests Wine uses when GDI runs through X11 (PolyPoint, FillPoly,
PolyArc, PolyFillArc, CopyPlane, QueryColors) draw with the GC colours and clip; requests
we do not implement (dashes, core text) are silent no-ops. An X error would make Xlib's
default handler exit the game."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

BG, FG, BK = 0x101010, 0x00ff00, 0x0000ff

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-core-drawing-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel)
                pix, mono, gc, mono_gc = (c.base | i for i in range(1, 5))
                c.send(53, 24, struct.pack('<IIHH', pix, c.root, 64, 64))
                c.send(53, 1, struct.pack('<IIHH', mono, c.root, 8, 8))
                c.send(55, payload=struct.pack('<III', gc, pix, 0))
                c.send(55, payload=struct.pack('<III', mono_gc, mono, 0))
                def foreground(color, context=gc):
                    c.send(56, payload=struct.pack('<III', context, 4, color))
                def clear():
                    foreground(BG); c.send(70, 0, struct.pack('<IIhhHH', pix, gc, 0, 0, 64, 64)); foreground(FG)
                def image():
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', pix, 0, 0, 64, 64, 0xffffffff)))
                    return [v & 0xffffff for v in struct.unpack_from('<4096I', p, 32)]
                def at(pixels, x, y): return pixels[y * 64 + x]
                def points(values): return b''.join(struct.pack('<hh', *v) for v in values)

                # PolyPoint, absolute and relative.
                clear()
                c.send(64, 0, struct.pack('<II', pix, gc) + points([(1, 1), (5, 2), (-1, 0), (64, 64)]))
                c.send(64, 1, struct.pack('<II', pix, gc) + points([(10, 10), (2, 3)]))
                p = image()
                assert [at(p, *v) for v in ((1, 1), (5, 2), (10, 10), (12, 13))] == [FG] * 4
                assert sum(v == FG for v in p) == 4

                # FillPoly: a triangle and a relative-coordinate square.
                clear()
                c.send(69, 0, struct.pack('<IIBBH', pix, gc, 2, 0, 0) + points([(0, 0), (20, 0), (0, 20)]))
                c.send(69, 0, struct.pack('<IIBBH', pix, gc, 2, 1, 0) + points([(30, 30), (10, 0), (0, 10), (-10, 0)]))
                p = image()
                assert at(p, 0, 0) == FG and at(p, 8, 8) == FG and at(p, 15, 15) == BG
                assert at(p, 30, 30) == FG and at(p, 39, 39) == FG and at(p, 40, 39) == BG and at(p, 39, 40) == BG
                assert sum(v == FG for v in p[30 * 64:]) == 100
                # Fill rule: the centre of a pentagram is outside (even-odd) or inside (winding).
                star = [(32, 2), (50, 58), (3, 23), (61, 23), (14, 58)]
                for rule, expected in ((0, BG), (1, FG)):
                    clear(); c.send(56, payload=struct.pack('<III', gc, 1 << 9, rule))
                    c.send(69, 0, struct.pack('<IIBBH', pix, gc, 0, 0, 0) + points(star))
                    p = image()
                    assert at(p, 32, 32) == expected and at(p, 32, 10) == FG, rule

                def arcs(opcode, *values):
                    c.send(opcode, 0, struct.pack('<II', pix, gc) + b''.join(struct.pack('<hhHHhh', *v) for v in values))
                # PolyFillArc: whole ellipse, pie quarter, chord half.
                clear(); arcs(71, (0, 0, 40, 40, 0, 23040)); p = image()
                assert at(p, 20, 20) == FG and at(p, 20, 0) == FG and at(p, 0, 20) == FG
                assert at(p, 1, 1) == BG and at(p, 40, 20) == BG and at(p, 20, 40) == BG
                clear(); arcs(71, (0, 0, 40, 40, 0, 90 * 64)); p = image()   # default pie slice: top right
                assert at(p, 30, 10) == FG and at(p, 10, 10) == BG and at(p, 30, 30) == BG and at(p, 10, 30) == BG
                clear(); arcs(71, (0, 0, 40, 40, 0, -90 * 64)); p = image()
                assert at(p, 30, 30) == FG and at(p, 30, 10) == BG
                clear(); c.send(56, payload=struct.pack('<III', gc, 1 << 22, 0))  # ArcChord
                arcs(71, (0, 0, 40, 40, 0, 180 * 64)); p = image()
                assert at(p, 20, 5) == FG and at(p, 20, 35) == BG
                # PolyArc: outline only.
                clear(); arcs(68, (10, 10, 20, 20, 0, 23040), (50, 50, 0, 0, 0, 23040), (-30000, -30000, 65535, 65535, 0, 23040))
                p = image()
                assert at(p, 30, 20) == FG and at(p, 10, 20) == FG and at(p, 20, 10) == FG and at(p, 20, 30) == FG
                assert at(p, 20, 20) == BG and at(p, 50, 50) == FG and at(p, 10, 10) == BG

                # GC clip applies.
                clear(); c.send(59, 0, struct.pack('<IhhhhHH', gc, 0, 0, 0, 0, 16, 16))
                c.send(69, 0, struct.pack('<IIBBH', pix, gc, 2, 0, 0) + points([(0, 0), (64, 0), (64, 64), (0, 64)]))
                c.send(56, payload=struct.pack('<III', gc, 1 << 19, 0))
                p = image()
                assert at(p, 15, 15) == FG and at(p, 16, 16) == BG and sum(v == FG for v in p) == 256

                # CopyPlane: 8x8 bitmap, left half set, to foreground/background.
                clear(); c.send(56, payload=struct.pack('<III', gc, 8, BK))
                foreground(1, mono_gc); c.send(70, 0, struct.pack('<IIhhHH', mono, mono_gc, 0, 0, 4, 8))
                foreground(0, mono_gc); c.send(70, 0, struct.pack('<IIhhHH', mono, mono_gc, 4, 0, 4, 8))
                events = []
                seq = c.send(63, 0, struct.pack('<IIIhhhhHHI', mono, pix, gc, -2, 0, 8, 8, 12, 12, 1))
                p = c.packet()
                assert p[0] == 14, p.hex()  # NoExpose (graphics exposures default on)
                p = image()
                assert at(p, 9, 8) == BG and at(p, 10, 8) == FG and at(p, 13, 15) == FG
                assert at(p, 14, 8) == BK and at(p, 17, 15) == BK and at(p, 18, 8) == BG and at(p, 10, 16) == BG

                # QueryColors on the TrueColor visual.
                reply = c.reply(c.send(91, 0, struct.pack('<III', 0, 0x123456, 0xffffff)))
                assert struct.unpack_from('<H', reply, 8)[0] == 2
                assert struct.unpack_from('<HHH', reply, 32) == (0x1212, 0x3434, 0x5656)
                assert struct.unpack_from('<HHH', reply, 40) == (0xffff, 0xffff, 0xffff)

                # No-ops: no error, nothing drawn.
                clear()
                c.send(58, 0, struct.pack('<IHHBB2x', gc, 0, 2, 4, 4))  # SetDashes
                c.send(74, 0, struct.pack('<IIhhBb2s', pix, gc, 1, 1, 2, 0, b'ab'))  # PolyText8
                c.send(76, 2, struct.pack('<IIhh2s2x', pix, gc, 1, 9, b'ab'))  # ImageText8
                c.send(89, 0, struct.pack('<I', 0))  # StoreColors
                assert all(v == BG for v in image())
                c.close()
                print('PASS: PolyPoint, FillPoly, PolyArc, PolyFillArc, CopyPlane, QueryColors; silent no-ops')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
