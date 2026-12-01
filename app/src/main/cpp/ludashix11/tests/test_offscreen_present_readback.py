#!/usr/bin/env python3
"""Wine 11 offscreen rendering: a client window parked under Wine's invisible dummy
parent (_NET_WM_WINDOW_OPACITY=0) receives Present frames, and Wine copies them into
the visible toplevel with CopyArea/GetImage. Reads from that window must return the
presented pixels (as on a real X server), and the parked window must not be composited."""
import os, pathlib, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client

COLOR = 0xff336699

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
                toplevel, dummy, client, pixmap, gc = (c.base | i for i in (1, 2, 3, 4, 5))
                def create(window, parent, x, y, w, h):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', window))
                create(toplevel, c.root, 0, 0, 64, 64)
                create(dummy, c.root, 0, 0, 1, 1)
                name = b'_NET_WM_WINDOW_OPACITY'
                atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
                c.send(18, 0, struct.pack('<IIIBxxxI', dummy, atom, 6, 32, 1) + struct.pack('<I', 0))
                create(client, dummy, 0, 0, 64, 64)
                c.send(53, 24, struct.pack('<IIHH', pixmap, c.root, 64, 64))
                c.send(55, payload=struct.pack('<III', gc, pixmap, 0))
                c.send(72, 2, struct.pack('<IIHHhhBBH', pixmap, gc, 64, 64, 0, 0, 0, 24, 0) + struct.pack('<I', COLOR) * 4096)
                c.barrier()
                c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', client, pixmap, 7, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                c.barrier()

                def pixel(drawable, x=0, y=0):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                assert pixel(client, 5, 9) == COLOR & 0xffffff, hex(pixel(client, 5, 9))

                c.send(62, payload=struct.pack('<IIIhhhhHH', client, toplevel, gc, 0, 0, 0, 0, 64, 64))
                c.barrier()
                assert pixel(toplevel, 63, 63) == COLOR & 0xffffff, hex(pixel(toplevel, 63, 63))

                time.sleep(0.5)
                text = logpath.read_text()
                assert 'HostScene serial=7 ' not in text, 'parked client window was composited:\n' + text
                c.close()
                print('PASS: presented frame read back through GetImage/CopyArea; opacity-0 subtree not composited')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
