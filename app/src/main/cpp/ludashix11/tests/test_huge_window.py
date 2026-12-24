#!/usr/bin/env python3
"""A window may be far larger than any screen: a real X server has no backing store and accepts
it. BadAlloc there ends the Wine program (Xlib's default error handler)."""
import os, socket, struct, subprocess, sys
from test_wire import Client

def run(binary):
    path, channel = socket.socketpair()
    process = subprocess.Popen([binary, str(channel.fileno())], pass_fds=[channel.fileno()],
                               stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
    channel.close()
    try:
        assert process.stdout.readline().strip() == 'ready'
        c = Client(path)
        window, other, gc = c.base | 1, c.base | 2, c.base | 3
        c.send(1, 0, struct.pack('<IIhhHHHHII', window, c.root, 0, 0, 30000, 20000, 0, 1, 0, 0))
        c.send(1, 0, struct.pack('<IIhhHHHHII', other, c.root, 0, 0, 64, 64, 0, 1, 0, 0))
        c.send(12, 0, struct.pack('<IHHII', other, 4 | 8, 0, 65535, 65535))
        c.send(8, 0, struct.pack('<I', other))
        c.send(55, 0, struct.pack('<III', gc, other, 0))
        c.send(72, 2, struct.pack('<IIHHhhBBH', other, gc, 1, 1, 5, 5, 0, 24, 0) + struct.pack('<I', 0xff0000))
        for drawable, size in ((window, (30000, 20000)), (other, (65535, 65535))):
            p = c.reply(c.send(14, 0, struct.pack('<I', drawable)))   # GetGeometry; errors fail here
            assert struct.unpack_from('<HH', p, 16) == size, p.hex()
        p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', other, 5, 5, 1, 1, 0xffffffff)))
        assert struct.unpack_from('<I', p, 32)[0] & 0xffffff == 0xff0000, p.hex()
        c.close()
    finally:
        process.kill(); process.wait()
    print('PASS: windows larger than any screen are accepted')

if __name__ == '__main__':
    run(sys.argv[1])
