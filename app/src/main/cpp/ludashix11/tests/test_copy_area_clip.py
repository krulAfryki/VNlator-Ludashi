#!/usr/bin/env python3
"""CopyArea clips the source rectangle like a real server: parts outside the source are
skipped (the destination shifts with them), zero size is a no-op, never BadMatch (Xlib's
default error handler exits the game). A GC with graphics exposures still gets NoExpose."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

A, B = 0x112233, 0x445566

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-copy-clip-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel)
                window, src, dst, gc, gc_events = (c.base | i for i in range(1, 6))
                c.send(1, payload=struct.pack('<IIhhHHHHII', window, c.root, 0, 0, 16, 16, 0, 1, 0, 0))
                c.send(8, payload=struct.pack('<I', window))
                for pix in (src, dst): c.send(53, 24, struct.pack('<IIHH', pix, c.root, 16, 16))
                # graphics-exposures (bit 16) off / on
                c.send(55, payload=struct.pack('<IIII', gc, src, 1 << 16, 0))
                c.send(55, payload=struct.pack('<III', gc_events, src, 0))
                def put(drawable, color):
                    c.send(72, 2, struct.pack('<IIHHhhBBH', drawable, gc, 16, 16, 0, 0, 0, 24, 0)
                           + struct.pack('<I', 0xff000000 | color) * 256)
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                def copy(source, target, sx, sy, dx, dy, w, h, context=gc):
                    seq = c.send(62, payload=struct.pack('<IIIhhhhHH', source, target, context, sx, sy, dx, dy, w, h))
                    end = c.send(43); events = []
                    while True:
                        p = c.packet()
                        assert p[0] != 0, ('X error', p[1], seq)
                        if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == end & 0xffff: return events
                        events.append(p[0] & 0x7f)
                for target in (dst, window):
                    put(src, A); put(target, B)
                    # Source starts 4 pixels left/above: only 12x12 exists, drawn 4 further.
                    copy(src, target, -4, -4, 0, 0, 16, 16)
                    assert pixel(target, 3, 3) == B and pixel(target, 4, 4) == A and pixel(target, 15, 15) == A
                    put(target, B)
                    # Source runs past the right/bottom edge.
                    copy(src, target, 8, 8, 0, 0, 100, 100)
                    assert pixel(target, 7, 7) == A and pixel(target, 8, 8) == B and pixel(target, 8, 0) == B
                    put(target, B)
                    # Entirely outside, zero size and extreme coordinates: nothing happens.
                    for args in ((16, 0, 0, 0, 4, 4), (-40, 0, 0, 0, 16, 16), (0, 0, 0, 0, 0, 0),
                                 (0, 0, 0, 0, 0, 5), (-32768, -32768, 32767, 32767, 65535, 65535),
                                 (32767, 32767, -32768, -32768, 65535, 65535)):
                        copy(src, target, *args)
                    assert all(pixel(target, x, y) == B for x in (0, 8, 15) for y in (0, 8, 15))
                    # Huge request with a small overlap.
                    copy(src, target, -32768, -32768, -32768, -32768, 65535, 65535)
                    assert pixel(target, 15, 15) == A
                    # NoExpose (event 14) only for a GC that asks for exposures.
                    assert copy(src, target, -4, 0, 0, 0, 8, 8, gc_events) == [14]
                    assert copy(src, target, 0, 0, 0, 0, 0, 0, gc_events) == [14]
                    assert copy(src, target, 0, 0, 0, 0, 0, 0) == []
                c.close()
                print('PASS: CopyArea clips the source rectangle, zero size is a no-op, NoExpose unchanged')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
