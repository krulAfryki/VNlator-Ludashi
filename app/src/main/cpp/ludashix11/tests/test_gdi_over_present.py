#!/usr/bin/env python3
"""GDI drawing over a presented child window (Wine: GDI on the toplevel X window with an
IncludeInferiors GC, Vulkan/GL frames presented to its client window child).

On a real X server the drawing lands on top of the child's current frame until the next
Present. Our compositor keeps pixels per window, so:
- an IncludeInferiors PutImage on the parent also writes the overlapped part of the child;
- a child showing a presented frame first gets that frame written into its own pixels
  (partial overdraw keeps the rest of the frame);
- the next Present shows the new frame again;
- a ClipByChildren GC (the default) leaves the child alone."""
import os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client

FRAME, FRAME2, GDI, GDI2, CLIPPED = 0x336699, 0x55aa11, 0xaa5511, 0x11ccee, 0x777777
CX, CY, CW = 8, 8, 32  # child position/size inside the 64x64 toplevel

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-gdi-over-present-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True,
                env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); present = c.extension('Present')
                toplevel, client, pix1, pix2, gc, gc_inferiors = (c.base | i for i in range(1, 7))
                def create(window, parent, x, y, w, h):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', window))
                create(toplevel, c.root, 10, 20, 64, 64)
                create(client, toplevel, CX, CY, CW, CW)
                c.send(55, payload=struct.pack('<III', gc, toplevel, 0))
                # GCSubwindowMode (bit 15) = IncludeInferiors (1), as Wine's GDI device contexts.
                c.send(55, payload=struct.pack('<IIII', gc_inferiors, toplevel, 1 << 15, 1))
                def put(drawable, context, x, y, w, h, color):
                    c.send(72, 2, struct.pack('<IIHHhhBBH', drawable, context, w, h, x, y, 0, 24, 0)
                           + struct.pack('<I', 0xff000000 | color) * (w * h))
                for pix, color in ((pix1, FRAME), (pix2, FRAME2)):
                    c.send(53, 24, struct.pack('<IIHH', pix, c.root, CW, CW))
                    put(pix, gc, 0, 0, CW, CW, color)
                c.barrier()
                def submit(pix, serial):
                    c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', client, pix, serial, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                    c.barrier()
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff

                submit(pix1, 1)
                assert pixel(client, 5, 5) == FRAME, hex(pixel(client, 5, 5))

                # Default GC (ClipByChildren): the child keeps showing its frame.
                put(toplevel, gc, 0, 0, 64, 64, CLIPPED); c.barrier()
                assert pixel(client, 5, 5) == FRAME, hex(pixel(client, 5, 5))
                assert pixel(toplevel, 2, 2) == CLIPPED

                # IncludeInferiors over part of the child: drawn part on top, rest of the frame kept.
                put(toplevel, gc_inferiors, 0, 0, CX + 10, CY + 10, GDI); c.barrier()
                assert pixel(client, 2, 2) == GDI, hex(pixel(client, 2, 2))
                assert pixel(client, 20, 20) == FRAME, hex(pixel(client, 20, 20))

                # The next Present shows the new frame again.
                submit(pix2, 2)
                assert pixel(client, 2, 2) == FRAME2, hex(pixel(client, 2, 2))

                # Whole-window GDI frame covers the child completely.
                put(toplevel, gc_inferiors, 0, 0, 64, 64, GDI2); c.barrier()
                assert pixel(client, 31, 31) == GDI2, hex(pixel(client, 31, 31))
                assert pixel(toplevel, 63, 63) == GDI2

                c.close()
                print('PASS: IncludeInferiors GDI drawing lands over a presented child (partial keeps the frame), next Present wins, ClipByChildren untouched')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
