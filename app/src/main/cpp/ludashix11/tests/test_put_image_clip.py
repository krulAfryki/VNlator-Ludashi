#!/usr/bin/env python3
"""PutImage and ShmPutImage honour the GC clip rectangles (Wine clips a window surface
flush so it does not paint over GL child windows):
- only the parts inside the rectangles (shifted by the clip origin) are written;
- an empty clip region draws nothing (ShmPutImage still sends its completion event);
- with IncludeInferiors the clip also limits what reaches the children, and a child the
  clip excludes keeps showing its presented frame."""
import array, os, pathlib, socket, struct, subprocess, sys, tempfile, threading
from test_wire import Client, exact

OLD, NEW, FRAME = 0x102030, 0x00ffff, 0x336699

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-put-clip-') as directory:
        channel, child = socket.socketpair(); shm, shm_peer = socket.socketpair()
        fd = os.memfd_create('winlator-shm-clip', os.MFD_CLOEXEC)
        os.write(fd, struct.pack('<I', 0xff000000 | NEW) * 64 * 64)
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
                c = Client(channel); present = c.extension('Present'); mitshm = c.extension('MIT-SHM')
                pix, window, gl, frame, gc, clip_gc, segment = (c.base | i for i in range(1, 8))
                c.send(53, 24, struct.pack('<IIHH', pix, c.root, 64, 64))
                c.send(55, payload=struct.pack('<III', gc, pix, 0))
                # IncludeInferiors, as Wine's surface GC.
                c.send(55, payload=struct.pack('<IIII', clip_gc, pix, 1 << 15, 1))
                c.send(mitshm, 1, struct.pack('<IIB3x', segment, 1, 0))
                for win, parent, x in ((window, c.root, 0), (gl, window, 32)):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', win, parent, x, x, 64 - x, 64 - x, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', win))
                def put(drawable, context, color, x=0, y=0, w=64, h=64):
                    c.send(72, 2, struct.pack('<IIHHhhBBH', drawable, context, w, h, x, y, 0, 24, 0)
                           + struct.pack('<I', 0xff000000 | color) * (w * h))
                def shm_put(drawable, context, event=0):
                    c.send(mitshm, 3, struct.pack('<IIHHHHHHhhBBBBII',
                        drawable, context, 64, 64, 0, 0, 64, 64, 0, 0, 24, 2, event, 0, segment, 0))
                def clip(ox, oy, *rects):
                    c.send(59, 0, struct.pack('<Ihh', clip_gc, ox, oy) +
                           b''.join(struct.pack('<hhHH', *r) for r in rects))
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff
                for draw in (lambda d: put(d, clip_gc, NEW), lambda d: shm_put(d, clip_gc)):
                    put(pix, gc, OLD)
                    clip(4, 4, (0, 0, 4, 4), (20, 20, 8, 8)); draw(pix)
                    assert pixel(pix, 4, 4) == NEW and pixel(pix, 7, 7) == NEW and pixel(pix, 31, 31) == NEW
                    for x, y in ((3, 3), (8, 8), (23, 23), (32, 32), (63, 63)):
                        assert pixel(pix, x, y) == OLD, (x, y)
                    put(pix, gc, OLD)
                    clip(0, 0); draw(pix)
                    assert pixel(pix, 0, 0) == OLD and pixel(pix, 63, 63) == OLD
                    # A clip change / removal applies (clip-mask None = bit 19).
                    c.send(56, payload=struct.pack('<III', clip_gc, 1 << 19, 0)); draw(pix)
                    assert pixel(pix, 0, 0) == NEW and pixel(pix, 63, 63) == NEW
                # Empty clip with a completion event request.
                clip(0, 0); shm_put(pix, clip_gc, event=1)
                while True:
                    p = c.packet()
                    assert p[0] != 0, p.hex()
                    if p[0] != 1: break

                # Parent flush excluding the GL child: the child keeps its frame.
                c.send(53, 24, struct.pack('<IIHH', frame, c.root, 32, 32))
                put(frame, gc, FRAME, w=32, h=32)
                c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', gl, frame, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                c.barrier()
                for draw in (lambda: put(window, clip_gc, NEW), lambda: shm_put(window, clip_gc)):
                    put(window, gc, OLD)
                    clip(0, 0, (0, 0, 64, 32), (0, 32, 32, 32)); draw()
                    assert pixel(window, 0, 0) == NEW and pixel(window, 31, 63) == NEW
                    assert pixel(gl, 0, 0) == FRAME and pixel(gl, 31, 31) == FRAME, hex(pixel(gl, 0, 0))
                # A clip reaching into the child paints only that part over its frame.
                clip(0, 0, (32, 32, 8, 8)); put(window, clip_gc, NEW)
                assert pixel(gl, 7, 7) == NEW and pixel(gl, 8, 8) == FRAME, (hex(pixel(gl, 7, 7)), hex(pixel(gl, 8, 8)))
                c.close()
                print('PASS: PutImage/ShmPutImage honour GC clip rectangles, also through children')
            finally:
                process.terminate(); process.wait(10); channel.close(); shm.close(); os.close(fd)
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
