#!/usr/bin/env python3
"""GC raster functions and plane mask for CopyArea and fills (Wine builds monochrome
cursors with AndReverse/OrReverse/And/Or and inverts rectangles with them)."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

S, D = 0x0ff0a5, 0x3c3c3c
FUNCTIONS = [lambda s, d: 0, lambda s, d: s & d, lambda s, d: s & ~d, lambda s, d: s,
             lambda s, d: ~s & d, lambda s, d: d, lambda s, d: s ^ d, lambda s, d: s | d,
             lambda s, d: ~(s | d), lambda s, d: ~s ^ d, lambda s, d: ~d, lambda s, d: s | ~d,
             lambda s, d: ~s, lambda s, d: ~s | d, lambda s, d: ~(s & d), lambda s, d: -1]

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-gc-functions-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel)
                src, dst, mono, gc, mono_gc, window = (c.base | i for i in range(1, 7))
                for pix in (src, dst): c.send(53, 24, struct.pack('<IIHH', pix, c.root, 8, 8))
                c.send(53, 1, struct.pack('<IIHH', mono, c.root, 8, 8))
                c.send(55, payload=struct.pack('<III', gc, src, 0))
                c.send(55, payload=struct.pack('<III', mono_gc, mono, 0))
                c.send(1, payload=struct.pack('<IIhhHHHHII', window, c.root, 0, 0, 8, 8, 0, 1, 0, 0))
                c.send(8, payload=struct.pack('<I', window))
                def set_gc(context, mask, *values):
                    c.send(56, payload=struct.pack('<II%dI' % len(values), context, mask, *values))
                def fill(drawable, color, context=gc, function=3, planes=0xffffffff, w=8):
                    set_gc(context, 1 | 2 | 4, function, planes, color)
                    c.send(70, 0, struct.pack('<IIhhHH', drawable, context, 0, 0, w, 8))
                def pixel(drawable, x=0, y=0):  # depth 1 answers one bit per pixel
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                def copy(source, target, function, context=gc, sx=0, dx=0, w=8):
                    set_gc(context, 1, function)
                    c.send(62, payload=struct.pack('<IIIhhhhHH', source, target, context, sx, 0, dx, 0, w, 8))
                    set_gc(context, 1, 3)
                for target in (dst, window):
                    for function, result in enumerate(FUNCTIONS):
                        expected = result(S, D) & 0xffffff
                        fill(src, S); fill(target, D); copy(src, target, function)
                        assert pixel(target) == expected, ('copy', function, hex(pixel(target)), hex(expected))
                        fill(target, D); fill(target, S, function=function)
                        assert pixel(target) == expected, ('fill', function, hex(pixel(target)), hex(expected))
                # Plane mask limits the written bits.
                fill(dst, D); fill(dst, S, planes=0x00ff00)
                assert pixel(dst) == (D & ~0x00ff00 | S & 0x00ff00), hex(pixel(dst))
                # Clip rectangles apply to raster-function copies.
                fill(src, S); fill(dst, D); c.send(59, 0, struct.pack('<IhhhhHH', gc, 0, 0, 0, 0, 4, 8))
                copy(src, dst, 6); set_gc(gc, 1 << 19, 0)
                assert pixel(dst, 3) == S ^ D and pixel(dst, 4) == D
                # Overlapping self-copy reads the old pixels: right half = right ^ left.
                fill(dst, D); fill(dst, S, w=2); copy(dst, dst, 6, dx=2, w=6)
                assert [pixel(dst, x) for x in (0, 2, 4)] == [S, S ^ D, 0], [hex(pixel(dst, x)) for x in (0, 2, 4)]
                # Depth 1 (cursor planes): invert stays one bit wide.
                fill(mono, 1, mono_gc, w=4); fill(mono, 0, mono_gc, function=10)
                assert pixel(mono, 0) & 1 == 0 and pixel(mono, 4) & 1 == 1
                c.close()
                print('PASS: all raster functions for CopyArea and fills, plane mask, clip, self copy, depth 1')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
