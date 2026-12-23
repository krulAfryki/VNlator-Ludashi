#!/usr/bin/env python3
"""Frames per window as the HUD reads them (include/frame_meter.h): a picture sent in strips is one frame,
drawing over it starts the next, a copied GPU pixmap is a frame, and Wine's copy of a hidden window onto the
visible one adds none."""
import array, os, socket, struct, subprocess, sys, time
from test_wire import Client, exact

W, H = 64, 64

def run(binary):
    channel, child = socket.socketpair()
    process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()], stdin=subprocess.PIPE,
        stdout=subprocess.PIPE, text=True, env=dict(os.environ, LUDASHI_HOST_INPUT='1'))
    child.close()
    try:
        assert process.stdout.readline().strip() == 'ready'
        c = Client(channel); dri3 = c.extension('DRI3')
        toplevel, dummy, client, gpu, gc, hidden = (c.base | i for i in range(1, 7))

        def frames():
            process.stdin.write('frames 0 0\n'); process.stdin.flush()
            result = {}
            while (line := process.stdout.readline().strip()) != 'input':
                if '|' not in line: continue
                head, engine, ages = line.split('|')
                window, pid, kind, w, h, visible, count = head.split()
                result[int(window), kind] = (int(count), int(pid), engine, int(visible), [int(a) for a in ages.split()])
            return result

        def create(window, parent, x, y):
            c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, W, H, 0, 1, 0, 0))
            c.send(8, payload=struct.pack('<I', window))

        def prop(window, name, kind, fmt, data):
            atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
            c.send(18, 0, struct.pack('<IIIBxxxI', window, atom, kind, fmt, len(data) * 8 // fmt) + data + b'\0' * (-len(data) % 4))

        def put(y, h, x=0, w=W):
            c.send(72, 2, struct.pack('<IIHHhhBBH', toplevel, gc, w, h, x, y, 0, 24, 0) + struct.pack('<I', 0xff223344) * (w * h))

        create(toplevel, c.root, 10, 20); create(dummy, c.root, 0, 0); create(client, dummy, 0, 0)
        prop(dummy, b'_NET_WM_WINDOW_OPACITY', 6, 32, struct.pack('<I', 0))
        prop(toplevel, b'_NET_WM_PID', 6, 32, struct.pack('<I', 4711))
        prop(client, b'_MESA_DRV_ENGINE_NAME', 31, 8, b'mesa zink')
        c.send(55, payload=struct.pack('<III', gc, toplevel, 0)); c.barrier()
        assert not frames()

        # 20 pictures of 16 strips each, the way Wine sends GDI drawing.
        for _ in range(20):
            for strip in range(16): put(strip * 4, 4)
        c.barrier()
        count, pid, engine, visible, ages = frames()[toplevel, 'software']
        assert (count, pid, engine, visible) == (20, 4711, '', 1), (count, pid, engine, visible)
        assert len(ages) == 20 and ages == sorted(ages), ages

        # A slow program: the strips follow each other, 15 ms apart. Then a letter elsewhere, later.
        for strip in range(4): put(strip * 16, 16); c.barrier(); time.sleep(.015)
        assert frames()[toplevel, 'software'][0] == 21, frames()
        time.sleep(.02); put(40, 8, 8, 8); c.barrier()
        assert frames()[toplevel, 'software'][0] == 22

        # A GPU pixmap copied to a hidden window, which Wine copies on to the visible one.
        transfer, producer = socket.socketpair(); producer.settimeout(3)
        c.seq += 1
        c.sock.sendmsg([struct.pack('<BBH', dri3, 2, 6) + struct.pack('<IIIHHHBB', gpu, toplevel, W * H * 4, W, H, W * 4, 24, 32)],
                       [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [transfer.fileno()]))])
        transfer.close(); assert exact(producer, 1) == b'\x01'
        producer.sendall(struct.pack('<IIIIQIIQ', W, H, 1, 1, 0, W, 0, 0)); producer.close(); c.barrier()
        for _ in range(7):
            for source, target in ((gpu, client), (client, toplevel)):
                c.send(62, payload=struct.pack('<IIIhhhhHH', source, target, gc, 0, 0, 0, 0, W, H))
        c.barrier()
        now = frames()
        assert now[client, 'copy'][0] == 7 and now[client, 'copy'][2] == 'mesa zink' and now[client, 'copy'][3] == 0, now
        assert now[toplevel, 'software'][0] == 22 and len(now) == 2, now

        c.send(4, payload=struct.pack('<I', client)); c.barrier()
        assert list(frames()) == [(toplevel, 'software')]
        print('frame meter: strips, slow strips, letters, GPU copies, window copies and destroyed windows counted correctly')
    finally:
        process.kill(); process.wait()

run(sys.argv[1])
