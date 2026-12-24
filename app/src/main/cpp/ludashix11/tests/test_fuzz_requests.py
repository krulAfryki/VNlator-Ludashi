#!/usr/bin/env python3
"""Robustness: clients that send random requests built around valid ids, truncated requests, or die in
the middle of one. The server must stay up and keep serving new clients (errors are fine).
  test_fuzz_requests.py <ludashix11_host> [--seed N] [--clients N]"""
import os, pathlib, random, select, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client

EXTENSIONS = ['BIG-REQUESTS', 'DRI3', 'Present', 'SYNC', 'RANDR', 'MIT-SHM', 'XInputExtension', 'XFIXES',
              'RENDER', 'Composite', 'GLX', 'XTEST', 'SHAPE']

def drain(c):
    while select.select([c.sock], [], [], 0)[0]:
        if not c.sock.recv(65536): return False
    return True

def value(rng, ids):
    pick = rng.random()
    if pick < .45: return rng.choice(ids)
    if pick < .6: return rng.randrange(0, 70)
    if pick < .7: return rng.choice((0, 1, 0xffffffff, 0x7fffffff, 0x80000000, 0x7fff7fff, 0x80008000, 0xffff, 0x10000))
    if pick < .85: return rng.randrange(0, 300) | (rng.randrange(0, 300) << 16)
    return rng.getrandbits(32)

def draw(c, rng, ids):
    """Well-formed drawing requests with extreme values."""
    c.sock.settimeout(60)
    window, child, pixmap, bitmap, gc, mono = ids[:6]
    edge = (-32768, -32767, -1, 0, 1, 31, 32, 63, 64, 32767)
    short = lambda: rng.choice(edge) if rng.random() < .3 else rng.randrange(-40, 100)
    for _ in range(rng.randrange(1, 60)):
        target, context = rng.choice(((pixmap, gc), (window, gc), (child, gc), (bitmap, mono)))
        if rng.random() < .5:
            values = {0: rng.randrange(16), 4: rng.choice((0, 1, 2, 9, 64, 65535)), 5: rng.randrange(3),
                      6: rng.randrange(4), 7: rng.randrange(3), 8: rng.randrange(4), 12: rng.getrandbits(16),
                      13: rng.getrandbits(16), 15: rng.randrange(2)}
            keys = sorted(rng.sample(list(values), rng.randrange(1, len(values))))
            c.send(56, 0, struct.pack('<II', context, sum(1 << k for k in keys)) +
                   b''.join(struct.pack('<I', values[k]) for k in keys))
        if rng.random() < .2:
            n = rng.randrange(1, 9)
            dashes = bytes(rng.choice((1, 2, 255)) for _ in range(n))
            c.send(58, 0, struct.pack('<IHH', context, rng.getrandbits(16), n) + dashes + b'\0' * (-n % 4))
        opcode = rng.choice((62, 64, 65, 66, 67, 68, 69, 70, 71, 72, 73))
        head = struct.pack('<II', target, context)
        shorts = lambda n: b''.join(struct.pack('<h', short()) for _ in range(n))
        if opcode == 62:
            c.send(62, 0, struct.pack('<III', rng.choice((pixmap, window, child)), target, context) + shorts(6))
        elif opcode in (64, 65, 66): c.send(opcode, rng.randrange(2), head + shorts(2 * rng.choice((2, 4, 6, 40))))
        elif opcode == 67 or opcode == 70: c.send(opcode, 0, head + shorts(4 * rng.randrange(1, 4)))
        elif opcode in (68, 71): c.send(opcode, 0, head + shorts(6 * rng.randrange(1, 4)))
        elif opcode == 69: c.send(69, 0, head + struct.pack('<BBH', 0, rng.randrange(2), 0) + shorts(2 * rng.randrange(1, 8)))
        elif opcode == 72:
            w, h = rng.randrange(0, 40), rng.randrange(0, 40)
            depth = 1 if target == bitmap else 24
            fmt = rng.randrange(3) if depth == 1 else 2
            c.send(72, fmt, head + struct.pack('<HHhhBBH', w, h, short(), short(), 0, depth, 0) + bytes(w * h * 4))
        else: c.send(73, 2, struct.pack('<IhhHHI', target, short(), short(), rng.randrange(0, 40), rng.randrange(0, 40), 0xffffffff))
        if not drain(c): return
    # Wait until the server has worked through them (errors on the way are fine).
    sequence = c.send(43) & 0xffff
    while True:
        p = c.packet()
        if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == sequence: return

def session(path, rng, majors):
    c = Client(path)
    try:
        c.sock.settimeout(2)
        ids = [c.base | i for i in range(1, 9)]
        window, child, pixmap, bitmap, gc, mono = ids[:6]
        c.send(1, 0, struct.pack('<IIhhHHHHII', window, c.root, 0, 0, 64, 64, 0, 1, 0, 0))
        c.send(1, 0, struct.pack('<IIhhHHHHII', child, window, 5, 5, 20, 20, 0, 1, 0, 0))
        c.send(8, 0, struct.pack('<I', window)); c.send(8, 0, struct.pack('<I', child))
        c.send(53, 24, struct.pack('<IIHH', pixmap, c.root, 32, 32))
        c.send(53, 1, struct.pack('<IIHH', bitmap, c.root, 8, 8))
        c.send(55, 0, struct.pack('<III', gc, pixmap, 0))
        c.send(55, 0, struct.pack('<III', mono, bitmap, 0))
        pool = ids + [c.root, c.base | rng.randrange(0, 20)]
        if rng.random() < .4: return draw(c, rng, ids)
        for _ in range(rng.randrange(1, 200)):
            if rng.random() < .3 and majors: opcode, data = rng.choice(majors), rng.randrange(0, 45)
            else: opcode, data = rng.randrange(1, 128), rng.choice((0, 0, 1, 2, rng.randrange(256)))
            if opcode in (36, 37, 113): continue  # Grab/UngrabServer, KillClient: would stop the test itself
            words = rng.choice((0, 1, 2, 3, 3, 4, 4, 5, 6, 7, 8, rng.randrange(0, 40)))
            body = b''.join(struct.pack('<I', value(rng, pool)) for _ in range(words))
            c.send(opcode, data, body)
            if not drain(c): return
        if rng.random() < .3:  # die in the middle of a request
            c.sock.sendall(struct.pack('<BBH', 72, 2, 1000) + b'x' * rng.randrange(0, 100))
        time.sleep(.01)
        drain(c)
    except (BrokenPipeError, ConnectionResetError, socket.timeout):
        pass  # the server may drop a client that breaks the protocol
    finally:
        c.sock.close()

def run(binary, argv=()):
    seed, clients = 1, 150
    argv = list(argv)
    while argv:
        if argv[0] == '--seed': seed = int(argv[1])
        if argv[0] == '--clients': clients = int(argv[1])
        argv = argv[2:]
    with tempfile.TemporaryDirectory(prefix='ludashi-fuzz-') as directory:
        path, channel = socket.socketpair()
        logpath = pathlib.Path(directory) / 'server.log'
        log = logpath.open('w+')
        process = subprocess.Popen([binary, str(channel.fileno())], pass_fds=[channel.fileno()],
                                   stdout=subprocess.PIPE, stderr=log, text=True)
        channel.close()
        serial = -1
        try:
            assert process.stdout.readline().strip() == 'ready'
            probe = Client(path)
            majors = []
            for name in EXTENSIONS:
                raw = name.encode()
                p = probe.reply(probe.send(98, 0, struct.pack('<HH', len(raw), 0) + raw + b'\0' * (-len(raw) % 4)))
                if p[8]: majors.append(p[9])
            for serial in range(clients):
                session(path, random.Random(seed * 100000 + serial), majors)
                assert process.poll() is None, 'server exited with %s' % process.poll()
                if serial % 10 == 9:
                    fresh = Client(path); fresh.barrier(); fresh.close()
            fresh = Client(path); fresh.barrier(); fresh.close()
            probe.close()
        except BaseException:
            log.flush(); log.seek(0)
            text = log.read()
            print('failed at seed %d client %d' % (seed, serial)); print(text[:3000]); print(text[-3000:])
            raise
        finally:
            process.kill(); process.wait(); log.close()
    print('PASS: server survives %d random and dying clients (seed %d)' % (clients, seed))

if __name__ == '__main__':
    run(sys.argv[1], sys.argv[2:])
