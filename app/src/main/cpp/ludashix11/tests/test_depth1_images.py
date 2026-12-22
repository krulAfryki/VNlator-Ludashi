#!/usr/bin/env python3
"""Depth-1 images use the bitmap format: GetImage/ShmGetImage answer one bit per pixel
(32-bit scanline pad, LSB first), PutImage honours dstX/dstY, leftPad and the clip, and
an XYBitmap can be drawn on a 24-bit drawable with the GC colours."""
import array, os, pathlib, socket, struct, subprocess, sys, tempfile, threading
from test_wire import Client, exact

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-depth1-') as directory:
        channel, child = socket.socketpair(); shm, shm_peer = socket.socketpair()
        fd = os.memfd_create('winlator-shm-depth1', os.MFD_CLOEXEC)
        os.ftruncate(fd, 4096)
        def service():
            try:
                while True:
                    exact(shm, 5)
                    shm.sendmsg([b'\0'], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [fd]))])
            except (AssertionError, OSError): pass
        threading.Thread(target=service, daemon=True).start()
        logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno()), str(shm_peer.fileno())],
                pass_fds=[child.fileno(), shm_peer.fileno()], stdout=subprocess.PIPE, stderr=log, text=True,
                env=dict(os.environ, WINLATOR_X11='1'))
            child.close(); shm_peer.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); mitshm = c.extension('MIT-SHM')
                mono, color, gc, color_gc, segment = (c.base | i for i in range(1, 6))
                c.send(53, 1, struct.pack('<IIHH', mono, c.root, 40, 4))
                c.send(53, 24, struct.pack('<IIHH', color, c.root, 16, 4))
                c.send(55, payload=struct.pack('<III', gc, mono, 0))
                c.send(55, payload=struct.pack('<IIIII', color_gc, color, 4 | 8, 0x00ff00, 0x0000ff))
                c.send(mitshm, 1, struct.pack('<IIB3x', segment, 1, 0))
                def put(drawable, context, fmt, depth, w, h, x, y, pad, rows):
                    data = b''.join(struct.pack('<%dI' % len(r), *r) for r in rows)
                    c.send(72, fmt, struct.pack('<IIHHhhBBH', drawable, context, w, h, x, y, pad, depth, 0) + data)
                def get(x, y, w, h, fmt=2):
                    return c.reply(c.send(73, fmt, struct.pack('<IhhHHI', mono, x, y, w, h, 0xffffffff)))[32:]
                def clear():
                    put(mono, gc, 2, 1, 40, 4, 0, 0, 0, [[0, 0]] * 4)

                clear()
                put(mono, gc, 2, 1, 8, 2, 33, 1, 0, [[0x7f], [0x41]])
                data = get(0, 0, 40, 4)
                assert len(data) == 32, len(data)  # two 32-bit words per row
                assert struct.unpack("<8I", data) == (0, 0, 0, 0x7f << 1, 0, 0x41 << 1, 0, 0), data.hex()
                # An offset read is re-packed from bit 0; XYPixmap is the same single plane.
                assert struct.unpack('<2I', get(33, 1, 7, 2)) == (0x7f, 0x41)
                assert struct.unpack('<2I', get(33, 1, 7, 2, fmt=1)) == (0x7f, 0x41)
                # leftPad bits are skipped; negative destinations clip.
                clear()
                put(mono, gc, 1, 1, 30, 1, -2, 0, 4, [[0x5f, 1 << 1]])  # pixels 0, 2 and 29
                assert struct.unpack('<2I', get(0, 0, 40, 1)) == (1 << 0 | 1 << 27, 0), get(0, 0, 40, 1).hex()
                # Clip rectangles.
                clear(); c.send(59, 0, struct.pack('<IhhhhHH', gc, 0, 0, 4, 0, 8, 4))
                put(mono, gc, 2, 1, 40, 1, 0, 0, 0, [[0xffffffff, 0xff]])
                assert struct.unpack('<2I', get(0, 0, 40, 1)) == (0xff0, 0)
                c.send(56, payload=struct.pack('<III', gc, 1 << 19, 0))
                # ShmGetImage answers the same packed layout and size.
                reply = c.reply(c.send(mitshm, 4, struct.pack('<IhhHHIB3xII',
                    mono, 0, 0, 40, 1, 0xffffffff, 2, segment, 0)))
                assert struct.unpack_from('<I', reply, 12)[0] == 8, reply.hex()
                assert struct.unpack('<2I', os.pread(fd, 8, 0)) == (0xff0, 0)
                # XYBitmap on a 24-bit drawable draws foreground/background.
                put(color, color_gc, 0, 1, 16, 1, 0, 2, 0, [[0x0003]])
                p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', color, 0, 2, 4, 1, 0xffffffff)))
                assert [v & 0xffffff for v in struct.unpack_from('<4I', p, 32)] == [0x00ff00, 0x00ff00, 0x0000ff, 0x0000ff]
                c.close()
                print('PASS: depth-1 GetImage/ShmGetImage packing, PutImage offsets, leftPad, clip, XYBitmap colours')
            finally:
                process.terminate(); process.wait(10); channel.close(); shm.close(); os.close(fd)
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
