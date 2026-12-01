#!/usr/bin/env python3
"""CopyArea of a whole DRI3 (GPU) pixmap onto a whole window (Mesa GL front-buffer output,
Wine DirectDraw/wined3d, White Album 2's VMR7 movies) is shown zero-copy. X semantics stay:
- reading the window returns the copied pixels;
- the window can be copied on (Wine's offscreen client window -> toplevel, GPU alias);
- a later partial write lands on top of the copied frame (the frame is materialized first);
- a Present replaces it; partial copies use the CPU path."""
import array, os, pathlib, socket, struct, subprocess, sys, tempfile
from test_wire import Client, exact

W = H = 64
FRAME, FRAME2, GDI, PRESENTED = 0x336699, 0x55aa11, 0xaa5511, 0x11ccee

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-pixmap-frame-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True, env=dict(os.environ, WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); dri3 = c.extension('DRI3'); present = c.extension('Present')
                toplevel, dummy, client, gpu, gc, other, cpu, gc32 = (c.base | i for i in range(1, 9))
                def create(window, parent, x, y, w, h):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    c.send(8, payload=struct.pack('<I', window))
                create(toplevel, c.root, 10, 20, W, H)
                create(dummy, c.root, 0, 0, 1, 1)
                name = b'_NET_WM_WINDOW_OPACITY'
                atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
                c.send(18, 0, struct.pack('<IIIBxxxI', dummy, atom, 6, 32, 1) + struct.pack('<I', 0))
                create(client, dummy, 0, 0, W, H)
                create(other, c.root, 200, 0, W, H)
                c.send(55, payload=struct.pack('<III', gc, toplevel, 0))
                c.barrier()
                # DRI3 PixmapFromBuffer: the AHB arrives on a passed socket.
                transfer, producer = socket.socketpair(); producer.settimeout(3)
                payload = struct.pack('<IIIHHHBB', gpu, toplevel, W * H * 4, W, H, W * 4, 24, 32)
                c.seq += 1
                c.sock.sendmsg([struct.pack('<BBH', dri3, 2, 6) + payload], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [transfer.fileno()]))])
                transfer.close()
                assert exact(producer, 1) == b'\x01'
                producer.sendall(struct.pack('<IIIIQIIQ', W, H, 1, 1, 0, W, 0, 0)); producer.close(); c.barrier()
                c.send(55, payload=struct.pack('<III', gc32, gpu, 0)); c.barrier()
                def put(drawable, x, y, w, h, color):
                    depth, context = (32, gc32) if drawable == gpu else (24, gc)
                    c.send(72, 2, struct.pack('<IIHHhhBBH', drawable, context, w, h, x, y, 0, depth, 0) + struct.pack('<I', 0xff000000 | color) * (w * h))
                def copy(src, dst, w=W, h=H):
                    c.send(62, payload=struct.pack('<IIIhhhhHH', src, dst, gc, 0, 0, 0, 0, w, h)); c.barrier()
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff

                put(gpu, 0, 0, W, H, FRAME); c.barrier()
                copy(gpu, client)
                assert pixel(client, 5, 9) == FRAME, hex(pixel(client, 5, 9))
                # The GPU buffer gets the next frame and is copied again (same pixmap).
                put(gpu, 0, 0, W, H, FRAME2); copy(gpu, client)
                assert pixel(client, 63, 63) == FRAME2, hex(pixel(client, 63, 63))
                # Wine: hidden client window -> visible toplevel (GPU alias), then readback.
                copy(client, toplevel)
                assert pixel(toplevel, 1, 1) == FRAME2, hex(pixel(toplevel, 1, 1))
                # Partial write on the window: drawn part on top, the rest of the frame kept.
                put(client, 0, 0, 8, 8, GDI); c.barrier()
                assert pixel(client, 2, 2) == GDI and pixel(client, 40, 40) == FRAME2, (hex(pixel(client, 2, 2)), hex(pixel(client, 40, 40)))
                # A partial copy from the GPU pixmap takes the CPU path.
                put(gpu, 0, 0, W, H, FRAME); c.barrier()
                copy(gpu, other, 16, 16)
                assert pixel(other, 15, 15) == FRAME and pixel(other, 30, 30) != FRAME
                # Present replaces a pixmap frame.
                copy(gpu, client)
                c.send(53, 24, struct.pack('<IIHH', cpu, c.root, W, H)); put(cpu, 0, 0, W, H, PRESENTED); c.barrier()
                c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', client, cpu, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)); c.barrier()
                assert pixel(client, 9, 9) == PRESENTED, hex(pixel(client, 9, 9))
                # The zero-copy path was taken (X11Metrics is written about once per second).
                import re, time
                deadline = time.monotonic() + 4
                while time.monotonic() < deadline:
                    counts = [int(v) for v in re.findall(r'pixmap_frames_total=(\d+)', logpath.read_text())]
                    if counts and max(counts) >= 3: break
                    put(other, 0, 0, 1, 1, 0); c.barrier(); time.sleep(.2)
                assert counts and max(counts) >= 3, logpath.read_text()[-1500:]
                c.close()
                print('PASS: whole GPU pixmap copies shown zero-copy (readback, alias chain, partial overdraw, CPU fallback, Present replaces)')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
