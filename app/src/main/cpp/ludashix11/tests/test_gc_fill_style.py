#!/usr/bin/env python3
"""GC fill styles: tiled, stippled and opaque stippled rectangles (Windows pattern and
hatch brushes, and the Wine desktop background, are drawn like this)."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

FG, BG, D = 0x102030, 0x256f95, 0x3c3c3c

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-gc-fill-style-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel)
                dst, tile, stipple, gc, tile_gc, mono_gc, copy_gc = (c.base | i for i in range(1, 8))
                c.send(53, 24, struct.pack('<IIHH', dst, c.root, 8, 8))
                c.send(53, 24, struct.pack('<IIHH', tile, c.root, 2, 2))
                c.send(53, 1, struct.pack('<IIHH', stipple, c.root, 2, 2))
                c.send(55, payload=struct.pack('<III', gc, dst, 0))
                c.send(55, payload=struct.pack('<III', tile_gc, tile, 0))
                c.send(55, payload=struct.pack('<III', mono_gc, stipple, 0))
                def set_gc(context, mask, *values):
                    c.send(56, payload=struct.pack('<II%dI' % len(values), context, mask, *values))
                def fill(drawable, context, x=0, y=0, w=8, h=8):
                    c.send(70, 0, struct.pack('<IIhhHH', drawable, context, x, y, w, h))
                def pixel(x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', dst, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                def clear():
                    set_gc(gc, 1 | 4 | 0x100, 3, D, 0)  # GXcopy, foreground, FillSolid
                    fill(dst, gc)
                def square():
                    return [[pixel(x, y) for x in range(4)] for y in range(4)]
                # Tile: 4 different colours. Stipple: a diagonal (bits (0,0) and (1,1) set).
                colors = [[1, 2], [3, 4]]
                for y in range(2):
                    for x in range(2):
                        set_gc(tile_gc, 4, colors[y][x]); fill(tile, tile_gc, x, y, 1, 1)
                        set_gc(mono_gc, 4, int(x == y)); fill(stipple, mono_gc, x, y, 1, 1)
                clear(); set_gc(gc, 4 | 8 | 0x100 | 0x400 | 0x800, FG, BG, 1, tile, stipple)
                fill(dst, gc)
                assert square() == [[colors[y % 2][x % 2] for x in range(4)] for y in range(4)], square()
                # Tile origin moves the pattern, not the rectangle.
                set_gc(gc, 0x1000 | 0x2000, 1, 0); fill(dst, gc, 0, 0)
                assert square() == [[colors[y % 2][(x - 1) % 2] for x in range(4)] for y in range(4)], square()
                clear(); set_gc(gc, 0x100 | 0x1000, 3, 0); set_gc(gc, 4, FG); fill(dst, gc)
                expected = [[FG if x % 2 == y % 2 else BG for x in range(4)] for y in range(4)]
                assert square() == expected, square()
                # Stippled: clear bits are left alone, also with a raster function and a clip.
                clear(); set_gc(gc, 4 | 0x100, FG, 2); fill(dst, gc)
                assert square() == [[FG if x % 2 == y % 2 else D for x in range(4)] for y in range(4)], square()
                clear(); set_gc(gc, 1 | 4 | 0x100, 6, FG, 2)
                c.send(59, 0, struct.pack('<IhhhhHH', gc, 0, 0, 0, 0, 2, 8)); fill(dst, gc)
                assert [pixel(0, 0), pixel(1, 0), pixel(2, 0)] == [D ^ FG, D, D], hex(pixel(0, 0))
                set_gc(gc, 1 | (1 << 19), 3, 0)
                # The GC keeps the pattern after FreePixmap; CopyGC shares it.
                c.send(54, payload=struct.pack('<I', tile)); c.send(54, payload=struct.pack('<I', stipple))
                c.send(55, payload=struct.pack('<III', copy_gc, dst, 0))
                clear(); set_gc(gc, 0x100 | 0x1000, 1, 0)
                c.send(57, payload=struct.pack('<III', gc, copy_gc, (1 << 23) - 1))
                fill(dst, copy_gc)
                assert square() == [[colors[y % 2][x % 2] for x in range(4)] for y in range(4)], square()
                c.close()
                print('PASS: tiled, stippled and opaque stippled fills, tile origin, clip, FreePixmap, CopyGC')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
