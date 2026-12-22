#!/usr/bin/env python3
"""A real X server has no per-window storage:
- fills and CopyArea with an IncludeInferiors GC reach the mapped children (also over a
  child's presented frame, and with raster functions); ClipByChildren leaves them alone,
  GC clip rectangles still apply and fully transparent (parked) windows are skipped;
- GetImage/ShmGetImage of a window or the root return what the children show on top, and
  aliased offscreen frames stay above them."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

BG, FILL, SRC, FRAME = 0x111111, 0x00ff00, 0xaa5511, 0x336699

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-inferiors-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); present = c.extension('Present')
                top, kid, dummy, parked, frame, pix, gc, inferiors, plain = (c.base | i for i in range(1, 10))
                def create(window, parent, x, y, w, h):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', window))
                create(top, c.root, 10, 20, 64, 64)
                create(kid, top, 8, 8, 32, 32)
                create(dummy, top, 40, 40, 16, 16)
                name = b'_NET_WM_WINDOW_OPACITY'
                atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
                c.send(18, 0, struct.pack('<IIIBxxxI', dummy, atom, 6, 32, 1) + struct.pack('<I', 0))
                create(parked, dummy, 0, 0, 16, 16)
                c.send(53, 24, struct.pack('<IIHH', pix, c.root, 64, 64))
                c.send(53, 24, struct.pack('<IIHH', frame, c.root, 32, 32))
                c.send(55, payload=struct.pack('<III', gc, top, 0))
                c.send(55, payload=struct.pack('<IIII', inferiors, top, 1 << 15, 1))
                c.send(55, payload=struct.pack('<III', plain, top, 0))
                def fill(drawable, context, color, x=0, y=0, w=64, h=64):
                    c.send(56, payload=struct.pack('<III', context, 4, color))
                    c.send(70, 0, struct.pack('<IIhhHH', drawable, context, x, y, w, h))
                def copy(src, dst, context, w=64, h=64, dx=0, dy=0):
                    c.send(62, payload=struct.pack('<IIIhhhhHH', src, dst, context, 0, 0, dx, dy, w, h)); c.barrier()
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                def check(drawable, x, y, expected):
                    value = pixel(drawable, x, y)
                    assert value == expected, (hex(drawable - c.base), x, y, hex(value), hex(expected))
                fill(pix, gc, SRC); fill(frame, gc, FRAME, w=32, h=32)
                def present_frame(serial):
                    c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', kid, frame, serial, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                    c.barrier()
                for window in (top, kid, parked): fill(window, gc, BG)

                # ClipByChildren: the child keeps its pixels; GetImage of the parent shows them.
                fill(top, plain, FILL)
                check(kid, 0, 0, BG); check(top, 0, 0, FILL); check(top, 8, 8, BG); check(top, 39, 39, BG)
                check(top, 40, 40, FILL); check(c.root, 18, 28, BG); check(c.root, 10, 20, FILL)

                # IncludeInferiors fill over a presented child, part of it only.
                present_frame(1)
                check(top, 20, 20, FRAME); check(c.root, 30, 40, FRAME)
                fill(top, inferiors, FILL, 0, 0, 16, 16)
                check(kid, 7, 7, FILL); check(kid, 8, 8, FRAME); check(top, 15, 15, FILL); check(top, 16, 16, FRAME)

                # ... through raster functions, and not into the parked window.
                c.send(56, payload=struct.pack('<III', inferiors, 1, 6))
                fill(top, inferiors, 0xffffff)
                c.send(56, payload=struct.pack('<III', inferiors, 1, 3))
                check(kid, 8, 8, FRAME ^ 0xffffff); check(parked, 0, 0, BG)

                # CopyArea: ClipByChildren leaves the child, IncludeInferiors paints it.
                present_frame(2)
                copy(pix, top, plain)
                check(kid, 0, 0, FRAME); check(top, 0, 0, SRC); check(top, 9, 9, FRAME)
                copy(pix, top, inferiors, 24, 24)
                check(kid, 0, 0, SRC); check(kid, 15, 15, SRC); check(kid, 16, 16, FRAME); check(parked, 0, 0, BG)
                # The clip keeps an excluded child's frame.
                present_frame(3)
                c.send(59, 0, struct.pack('<IhhhhHH', inferiors, 0, 0, 0, 0, 64, 8))
                copy(pix, top, inferiors)
                c.send(56, payload=struct.pack('<III', inferiors, 1 << 19, 0))
                check(top, 0, 0, SRC); check(kid, 0, 0, FRAME)

                # An aliased frame of a parked window stays above the target's children.
                c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', parked, frame, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                present_frame(5); fill(pix, gc, SRC)
                c.send(53, 24, struct.pack('<IIHH', pix + 100, c.root, 32, 32))
                fill(pix + 100, gc, 0x998877, w=32, h=32)
                c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', parked, pix + 100, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                copy(parked, top, inferiors, 16, 16)
                check(top, 10, 10, 0x998877); check(top, 20, 20, FRAME); check(c.root, 20, 30, 0x998877)

                # A child outside the parent's bounds is clipped in GetImage; unmapped ones vanish.
                c.send(12, payload=struct.pack('<IH2xi', kid, 1, 48)); # its presented frame is what shows
                check(top, 63, 8, FRAME); check(c.root, 74, 28, 0)
                c.send(10, payload=struct.pack('<I', kid))
                assert pixel(top, 63, 8) != FRAME
                c.close()
                print('PASS: IncludeInferiors fills/CopyArea reach children; GetImage composes them')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
