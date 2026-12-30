#!/usr/bin/env python3
"""Several clients at once: windows, hidden Wine-style client windows, DRI3 and core pixmaps,
Present, CopyArea (aliases, pixmap frames), MIT-SHM, drawing and destroying each other's
resources, disconnecting in the middle. Meant for builds with a sanitizer; the server must stay up.
  test_stress_clients.py <ludashix11_host> [--seconds N] [--clients N] [--seed N]"""
import array, os, pathlib, random, select, socket, struct, subprocess, sys, tempfile, threading, time
from test_wire import Client, exact

W = H = 64

def options(argv):
    result = {'seconds': 6, 'clients': 5, 'seed': 1}
    for i in range(0, len(argv), 2): result[argv[i][2:]] = int(argv[i + 1])
    return result

class Shm:
    """The app's SysV segment service: a request returns a descriptor, or one byte for unknown ids."""
    def __init__(self):
        self.sock, self.peer = socket.socketpair()
        self.fd = os.memfd_create('stress-shm')
        os.ftruncate(self.fd, W * H * 4)
        threading.Thread(target=self.serve, daemon=True).start()
    def serve(self):
        try:
            while True:
                command, shmid = struct.unpack('<BI', exact(self.sock, 5))
                if command != 1: continue
                if shmid < 8: self.sock.sendmsg([b'\0'], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [self.fd]))])
                else: self.sock.sendall(b'\0')
        except (AssertionError, OSError): pass

class Worker(Client):
    def __init__(self, path, rng, shared, majors):
        super().__init__(path)
        self.sock.settimeout(20)
        self.rng, self.shared, self.majors, self.serial, self.next = rng, shared, majors, 1, 1
        self.own = {'window': [], 'pixmap': [], 'gc': [], 'fence': [], 'segment': []}
    def drain(self):
        while select.select([self.sock], [], [], 0)[0]:
            if not self.sock.recv(65536): raise BrokenPipeError
    def new(self, kind):
        xid = self.base | self.next
        self.next += 1
        self.own[kind].append(xid)
        self.shared[kind].append(xid)
        del self.shared[kind][:-24]
        return xid
    def pick(self, kind):
        pool = self.own[kind] if self.own[kind] and self.rng.random() < .7 else self.shared[kind]
        if not pool: return self.root if kind == 'window' else 0
        return self.rng.choice(pool[-8:])
    def window(self):
        r = self.rng
        xid = self.base | self.next
        parent = self.root if r.random() < .6 else self.pick('window')
        gravity = struct.pack('<II', 1 << 4, r.randrange(11)) if r.random() < .6 else struct.pack('<I', 0)
        self.send(1, 0, struct.pack('<IIhhHHHHI', xid, parent, r.randrange(-20, 200), r.randrange(-20, 100),
                                    r.choice((1, 16, W, 200)), r.choice((1, 16, H, 120)), 0, 1, 0) + gravity)
        self.new('window')
        if r.random() < .15:  # Wine's invisible dummy parent
            self.send(18, 0, struct.pack('<IIIBxxxI', xid, self.shared['opacity'], 6, 32, 1) + struct.pack('<I', 0))
        self.send(8, 0, struct.pack('<I', xid))
        if r.random() < .5:
            self.send(self.majors['Present'], 3, struct.pack('<III', self.base | self.next, xid, 7))
            self.next += 1
    def gc(self):
        drawable = self.pick('window') if self.rng.random() < .5 else self.pick('pixmap')
        xid = self.base | self.next
        self.send(55, 0, struct.pack('<IIII', xid, drawable or self.root, 1 << 15, self.rng.randrange(2)))
        self.new('gc')
    def pixmap(self):
        xid = self.base | self.next
        if self.rng.random() < .5:  # DRI3: the buffer arrives on a passed socket
            transfer, producer = socket.socketpair()
            producer.settimeout(20)
            payload = struct.pack('<IIIHHHBB', xid, self.root, W * H * 4, W, H, W * 4, 24, 32)
            self.seq += 1
            self.sock.sendmsg([struct.pack('<BBH', self.majors['DRI3'], 2, 6) + payload],
                              [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [transfer.fileno()]))])
            transfer.close()
            if self.rng.random() < .1: producer.close()
            else:
                try:
                    exact(producer, 1)
                    producer.sendall(struct.pack('<IIIIQIIQ', W, H, 1, 1, 0, W, 0, 0))
                except (AssertionError, OSError): pass
                producer.close()
        else:
            self.send(53, 24, struct.pack('<IIHH', xid, self.root, W, H))
        self.new('pixmap')
    def step(self):
        r = self.rng
        window, other, pixmap, gc = self.pick('window'), self.pick('window'), self.pick('pixmap'), self.pick('gc')
        size = struct.pack('<HH', r.choice((1, 16, W)), r.choice((1, 16, H)))
        whole = struct.pack('<hhhh', 0, 0, 0, 0) + struct.pack('<HH', W, H)
        action = r.choices(range(17), weights=(5, 4, 3, 12, 12, 8, 6, 3, 4, 4, 2, 2, 2, 6, 2, 3, 2))[0]
        if action == 0: self.window()
        elif action == 1: self.pixmap()
        elif action == 2: self.gc()
        elif action == 3:
            self.serial += 1
            self.send(self.majors['Present'], 1, struct.pack('<IIIIIhhIIIIIQQQ', window, pixmap, self.serial,
                      0, 0, 0, 0, 0, self.pick('fence') if r.random() < .1 else 0, 0, 0, 0, 0, 0, 0))
        elif action == 4:
            source, target = r.choice(((window, other), (pixmap, window), (window, pixmap), (other, window)))
            self.send(62, 0, struct.pack('<III', source, target, gc) + (whole if r.random() < .7 else struct.pack('<hhhh', 1, 1, 2, 2) + size))
        elif action == 5:
            data = bytes(r.getrandbits(8) for _ in range(4)) * 256
            self.send(72, 2, struct.pack('<IIHHhhBBH', window, gc, 16, 16, r.randrange(-8, 60), r.randrange(-8, 60), 0, 24, 0) + data)
        elif action == 6:
            self.send(73, 2, struct.pack('<IhhHHI', window, 0, 0, 1, 1, 0xffffffff))
        elif action == 7: self.send(4, 0, struct.pack('<I', window))  # DestroyWindow
        elif action == 8: self.send(r.choice((8, 10, 9, 11)), 0, struct.pack('<I', window))  # map/unmap (sub)windows
        elif action == 9:
            self.send(12, 0, struct.pack('<IHHiiii', window, 0x0f, 0, r.randrange(-10, 100), r.randrange(-10, 100),
                                        r.choice((1, W, 300)), r.choice((1, H, 200))))
        elif action == 10: self.send(7, 0, struct.pack('<IIhh', window, other, 3, 4))  # Reparent
        elif action == 11: self.send(54, 0, struct.pack('<I', pixmap))  # FreePixmap
        elif action == 12: self.send(60, 0, struct.pack('<I', gc))
        elif action == 13:  # MIT-SHM
            shm = self.majors['MIT-SHM']
            sub = r.randrange(5)
            segment = self.pick('segment')
            if sub == 0:
                self.send(shm, 1, struct.pack('<IIB3x', self.base | self.next, r.randrange(1, 10), r.randrange(2)))
                self.new('segment')
            elif sub == 1: self.send(shm, 2, struct.pack('<I', segment))
            elif sub == 2:
                self.send(shm, 3, struct.pack('<IIHHHHHHhhBBBBII', window, gc, W, H, 0, 0, W, H, 0, 0, 24, 2, r.randrange(2), 0, segment, 0))
            elif sub == 3:
                self.send(shm, 5, struct.pack('<IIHHBBH II', self.base | self.next, window, W, H, 24, 0, 0, segment, 0))
                self.new('pixmap')
            else:
                self.send(shm, 4, struct.pack('<IhhHHIB3xII', window, 0, 0, 16, 16, 0xffffffff, 2, segment, 0))
        elif action == 14:  # fences
            sync = self.majors['SYNC']
            if r.random() < .4:
                self.send(sync, 14, struct.pack('<IIB3x', window, self.base | self.next, 0))
                self.new('fence')
            else: self.send(sync, r.choice((15, 16, 17)), struct.pack('<I', self.pick('fence')))
        elif action == 15:  # fill and lines, IncludeInferiors by the GC
            self.send(r.choice((65, 70)), 0, struct.pack('<IIhhHHhhHH', window, gc, 1, 2, 30, 30, -5, 40, 50, 50))
        else: self.send(r.choice((26, 42)), r.randrange(2), struct.pack('<II', window, 0) if r.random() < .5 else struct.pack('<IHBBII', window, 4, 1, 1, 0, 0)[:20])

def run(binary, argv=()):
    o = options(list(argv))
    with tempfile.TemporaryDirectory(prefix='ludashi-stress-') as directory:
        path, channel = socket.socketpair()
        shm = Shm()
        logpath = pathlib.Path(directory) / 'server.log'
        log = logpath.open('w+')
        process = subprocess.Popen([binary, str(channel.fileno()), str(shm.peer.fileno())],
                                   pass_fds=[channel.fileno(), shm.peer.fileno()], stdin=subprocess.PIPE,
                                   stdout=subprocess.PIPE, stderr=log, text=True,
                                   env=dict(os.environ, LUDASHI_HOST_INPUT='1', WINLATOR_X11='1', LUDASHI_HOST_FENCE_DELAY_MS='3'))
        channel.close()
        shm.peer.close()
        stop = time.monotonic() + o['seconds']
        failures, sent, connections = [], [0], [0]
        lock = threading.Lock()
        try:
            assert process.stdout.readline().strip() == 'ready'
            probe = Client(path)
            majors = {name: probe.extension(name) for name in ('Present', 'DRI3', 'SYNC', 'MIT-SHM')}
            name = b'_NET_WM_WINDOW_OPACITY'
            opacity = struct.unpack_from('<I', probe.reply(probe.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
            shared = {'window': [], 'pixmap': [], 'gc': [], 'fence': [], 'segment': [], 'opacity': opacity}

            def clients(index):
                rng = random.Random(o['seed'] * 1000 + index)
                while time.monotonic() < stop and process.poll() is None:
                    c = None
                    try:
                        with lock:  # descriptors are passed over one channel
                            c = Worker(path, random.Random(rng.random()), shared, majors)
                            connections[0] += 1
                        c.window(); c.pixmap(); c.gc()
                        for _ in range(rng.randrange(20, 400)):
                            c.step(); c.drain(); sent[0] += 1
                            if time.monotonic() > stop: break
                        if rng.random() < .3: c.sock.sendall(struct.pack('<BBH', 72, 2, 1000) + b'x' * 40)
                    except (BrokenPipeError, ConnectionResetError): pass
                    except (socket.timeout, AssertionError) as error:
                        failures.append(repr(error)); return
                    finally:
                        if c: c.close()

            def inputs():  # the app's input thread
                rng = random.Random(o['seed'])
                try:
                    while time.monotonic() < stop:
                        command = rng.choice(('absolute %d %d' % (rng.randrange(300), rng.randrange(200)),
                                              'button 1 %d' % rng.randrange(2), 'key 38 %d' % rng.randrange(2),
                                              'keysym %d %d' % (rng.randrange(0x61, 0x3100), rng.randrange(2)),
                                              'relative 3 -2',
                                              *['app %d %d' % (rng.randrange(8), rng.randrange(8))] * 3))
                        process.stdin.write(command + '\n'); process.stdin.flush()
                        assert process.stdout.readline().strip() == 'input'
                        time.sleep(.001)
                except (AssertionError, OSError, ValueError) as error:
                    failures.append('input ' + repr(error))

            threads = [threading.Thread(target=clients, args=(i,)) for i in range(o['clients'])]
            threads.append(threading.Thread(target=inputs))
            for t in threads: t.start()
            for t in threads: t.join()
            assert process.poll() is None, 'server exited with %s' % process.poll()
            fresh = Client(path); fresh.sock.settimeout(20); fresh.barrier(); fresh.close()
            probe.close()
            assert not failures, failures[:5]
        finally:
            process.terminate()
            try: process.wait(30)
            except subprocess.TimeoutExpired:
                process.kill(); process.wait(); failures.append('server did not stop')
            log.flush(); log.seek(0)
            text = log.read()
            bad = [l for l in text.splitlines() if 'Sanitizer' in l or 'runtime error:' in l]
            if process.returncode != 0 or bad:
                print(text[-20000:])
            assert process.returncode == 0 and not bad and 'server did not stop' not in failures, (process.returncode, bad[:3], failures[:3])
    print('PASS: %d requests steps from %d connections of %d parallel clients (seed %d)' % (sent[0], connections[0], o['clients'], o['seed']))

if __name__ == '__main__':
    run(sys.argv[1], sys.argv[2:])
