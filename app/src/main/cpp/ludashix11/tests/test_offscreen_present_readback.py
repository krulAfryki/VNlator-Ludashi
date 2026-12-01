#!/usr/bin/env python3
"""Wine 11 offscreen rendering: a client window parked under Wine's invisible dummy
parent (_NET_WM_WINDOW_OPACITY=0) receives Present frames, and Wine copies them into
the visible toplevel with CopyArea/GetImage after every frame.

- Reads from the parked window return the presented pixels (real X semantics).
- The parked window itself is not composited.
- A CopyArea of its whole frame becomes a GPU alias: the compositor shows the source's
  current frame on the target (no CPU copy), later Presents update it in place, and a
  read of the target materializes it.
- Copies that do not cover the whole frame use the CPU path."""
import os, pathlib, re, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client

COLOR, COLOR2 = 0xff336699, 0xffaa5511
TX, TY = 10, 20

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-offscreen-readback-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True,
                env=dict(os.environ, LUDASHI_HOST_TRACE_SCENE='1', WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); present = c.extension('Present')
                toplevel, dummy, client, pixmap, pixmap2, gc, other = (c.base | i for i in range(1, 8))
                def create(window, parent, x, y, w, h):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', window))
                create(toplevel, c.root, TX, TY, 64, 64)
                create(dummy, c.root, 0, 0, 1, 1)
                name = b'_NET_WM_WINDOW_OPACITY'
                atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
                c.send(18, 0, struct.pack('<IIIBxxxI', dummy, atom, 6, 32, 1) + struct.pack('<I', 0))
                create(client, dummy, 0, 0, 64, 64)
                create(other, c.root, 200, 0, 64, 64)
                c.send(55, payload=struct.pack('<III', gc, toplevel, 0))
                for pix, color in ((pixmap, COLOR), (pixmap2, COLOR2)):
                    c.send(53, 24, struct.pack('<IIHH', pix, c.root, 64, 64))
                    c.send(72, 2, struct.pack('<IIHHhhBBH', pix, gc, 64, 64, 0, 0, 0, 24, 0) + struct.pack('<I', color) * 4096)
                c.barrier()
                def submit(pix, serial):
                    c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', client, pix, serial, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                    c.barrier()
                def pixel(drawable, x=0, y=0):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                def scene_has(serial, timeout=2.0):
                    pattern = re.compile(rf'HostScene serial={serial} .* x=(-?\d+) y=(-?\d+)')
                    deadline = time.monotonic() + timeout
                    while time.monotonic() < deadline:
                        match = pattern.search(logpath.read_text())
                        if match: return int(match.group(1)), int(match.group(2))
                        time.sleep(.01)
                    return None
                def copy(src, dst, w=64, h=64):
                    c.send(62, payload=struct.pack('<IIIhhhhHH', src, dst, gc, 0, 0, 0, 0, w, h)); c.barrier()

                submit(pixmap, 7)
                assert pixel(client, 5, 9) == COLOR & 0xffffff, hex(pixel(client, 5, 9))
                assert scene_has(7, 0.4) is None, 'parked client window was composited'

                # Whole-frame copy -> alias layer at the target's position, no CPU copy.
                copy(client, toplevel)
                assert scene_has(7) == (TX, TY), (scene_has(7), logpath.read_text()[-2000:])
                # A new Present updates the aliased layer without another CopyArea.
                submit(pixmap2, 8)
                assert scene_has(8) == (TX, TY), logpath.read_text()[-2000:]
                # Reading the target materializes the alias into its pixels.
                assert pixel(toplevel, 63, 63) == COLOR2 & 0xffffff, hex(pixel(toplevel, 63, 63))

                # Partial copy (does not cover the frame) -> CPU path into the target.
                copy(client, other, 32, 32)
                assert pixel(other, 31, 31) == COLOR2 & 0xffffff, hex(pixel(other, 31, 31))
                assert pixel(other, 40, 40) != COLOR2 & 0xffffff

                c.close()
                print('PASS: presented-frame readback, alias layer + in-place updates + materialize, CPU fallback, opacity-0 not composited')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
