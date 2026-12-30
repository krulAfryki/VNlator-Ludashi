#!/usr/bin/env python3
"""Run the app's Vulkan renderer on a software driver and compare its pictures with the plain
host composer for the same requests: overlapping windows, partial updates (only the changed
rows are uploaded), shaped windows, the cursor at a screen edge, the fit-window crop, output
scaling and a replaced surface (the app coming back from the background).
  test_vulkan_renderer.py [any]          builds the two servers itself, so give it minutes (no
                                         short timeout) unless LUDASHI_VK_BUILD keeps the build
Skips without glslangValidator or a Vulkan driver with VK_EXT_headless_surface (lavapipe:
mesa-vulkan-drivers, or VK_DRIVER_FILES=<lavapipe json>)."""
import ctypes, os, pathlib, select, shutil, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client
from test_shape import Windows

WIDTH, HEIGHT = 320, 240
RED, GREEN, BLUE, WHITE = 0xc80000, 0x00c800, 0x0000c8, 0xffffff
root = pathlib.Path(__file__).resolve().parents[1]


def headless():
    try:
        vulkan = ctypes.CDLL('libvulkan.so.1')
    except OSError:
        return False

    class Property(ctypes.Structure):
        _fields_ = [('name', ctypes.c_char * 256), ('version', ctypes.c_uint32)]
    count = ctypes.c_uint32()
    vulkan.vkEnumerateInstanceExtensionProperties(None, ctypes.byref(count), None)
    properties = (Property * count.value)()
    vulkan.vkEnumerateInstanceExtensionProperties(None, ctypes.byref(count), properties)
    return any(p.name == b'VK_EXT_headless_surface' for p in properties)


class Server:
    def __init__(self, binary, directory, name, env):
        self.screen = directory / (name + '.ppm')
        self.log = open(directory / (name + '.log'), 'w+')
        channel, child = socket.socketpair()
        env = dict(os.environ, LUDASHI_HOST_INPUT='1', LUDASHI_HOST_SCREEN=str(self.screen),
                   LUDASHI_HOST_SIZE=f'{WIDTH}x{HEIGHT}', **env)
        self.process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=self.log,
                                        text=True, env=env)
        child.close()
        assert self.line() == 'ready'
        self.client = Client(channel)
        self.client.sock.settimeout(60)     # test_wire waits 3 s, too short on a busy machine
        self.windows = Windows(self.client)
        self.channel = channel

    def command(self, text):
        self.process.stdin.write(text + '\n')
        self.process.stdin.flush()
        while True:
            line = self.line()
            assert line, 'server died'
            if line == 'input':
                return

    def line(self):
        ready, _, _ = select.select([self.process.stdout], [], [], 60)
        assert ready, 'no answer from the server for 60 s'
        return self.process.stdout.readline().strip()

    def picture(self):
        self.command('screen 0 0')
        data = self.screen.read_bytes()
        header = data.split(b'\n', 3)
        return tuple(map(int, header[1].split())), header[3]

    def stop(self):
        self.process.kill()
        self.process.wait()
        self.log.close()


def pixel(picture, x, y):
    (width, _), data = picture
    return int.from_bytes(data[(y * width + x) * 3:][:3], 'big')


def differences(a, b):
    assert a[0] == b[0], (a[0], b[0])
    if a[1] == b[1]:      # a loop over every pixel takes seconds on a busy machine
        return []
    width = a[0][0]
    return [(i % width, i // width) for i in range(len(a[1]) // 3) if a[1][i * 3:i * 3 + 3] != b[1][i * 3:i * 3 + 3]]


def settle(servers, what, expect, timeout=20):
    """Both servers show the same picture, and it is the new one: {(x, y): colour}. Drawing is
    asynchronous, so two equal pictures alone can both still be the previous ones."""
    deadline = time.time() + timeout
    while True:
        software, vulkan = (s.picture() for s in servers)
        same = software == vulkan
        wrong = {p: (hex(c), hex(pixel(software, *p)), hex(pixel(vulkan, *p))) for p, c in expect.items()
                 if pixel(software, *p) != c or pixel(vulkan, *p) != c}
        if same and not wrong:
            return
        if time.time() > deadline:
            differ = differences(software, vulkan)
            first = differ[0] if differ else None
            raise AssertionError((what, 'pixels differing', len(differ), 'first', first,
                                  'expected, software, vulkan', wrong))
        time.sleep(.05)


def put(w, wid, x, y, width, height, colour):
    gc = w.id()
    w.c.send(55, payload=struct.pack('<III', gc, wid, 0))
    w.c.send(72, 2, struct.pack('<IIHHhhBBH', wid, gc, width, height, x, y, 0, 24, 0) +
             struct.pack('<I', colour) * (width * height))


def cursor(w, wid, size, hot, colour):
    """A square cursor of the given colour as the cursor of window wid."""
    bits = w.bitmap(size, size, lambda x, y: True)
    cid = w.id()
    channels = [((colour >> shift) & 255) * 257 for shift in (16, 8, 0)]
    w.c.send(93, payload=struct.pack('<IIIHHHHHHHH', cid, bits, bits, *channels, 0, 0, 0, hot, hot))
    w.c.send(2, payload=struct.pack('<III', wid, 1 << 14, cid))


def warp(w, x, y):
    w.c.send(41, payload=struct.pack('<IIhhHHhh', 0, w.c.root, 0, 0, 0, 0, x, y))


def scenes(servers):
    def both(action):
        results = [action(s.windows) for s in servers]
        for s in servers:
            s.client.barrier()
        return results

    both(lambda w: w.window(0, 0, WIDTH, HEIGHT, RED))
    for s in servers:
        s.command('app 4 1')   # nearest filtering
    one = both(lambda w: w.window(30, 20, 160, 120, GREEN))
    two = both(lambda w: w.window(100, 80, 180, 130, BLUE))
    assert one[0] == one[1] and two[0] == two[1]
    one, two = one[0], two[0]
    settle(servers, 'overlapping windows', {(10, 10): RED, (40, 30): GREEN, (150, 100): BLUE})
    print('PASS: overlapping windows')

    for step in range(12):
        colour = (step * 0x15 << 16) | 0x80ff
        both(lambda w: put(w, two, 3 + step * 9, 2 + step * 7, 25, 11 + step % 3, colour))
        if step % 4 == 3:
            settle(servers, ('partial update', step), {(103 + step * 9, 82 + step * 7): colour})
    print('PASS: partial updates upload the changed rows')

    both(lambda w: w.rectangles(two, [(10, 0, 100, 30), (0, 30, 60, 100), (120, 90, 70, 60)]))
    settle(servers, 'shaped window', {(101, 90): GREEN, (250, 200): BLUE})
    both(lambda w: w.mask(two, w.bitmap(180, 130, lambda x, y: (x // 7 + y // 5) % 2 == 0)))
    settle(servers, 'checkerboard shape', {(250, 200): RED, (257, 200): BLUE})
    both(lambda w: w.mask(two, 0))
    settle(servers, 'shape removed', {(101, 90): BLUE, (250, 200): BLUE})
    print('PASS: shaped windows')

    for s in servers:
        s.command('cursor 1 0')
    both(lambda w: cursor(w, w.c.root, 16, 8, WHITE))
    for x, y in ((200, 40), (2, 100), (150, 3), (WIDTH - 1, HEIGHT - 1), (200, 40)):
        both(lambda w: warp(w, x, y))
        settle(servers, ('cursor at', x, y), {(x, y): WHITE})
    for s in servers:
        s.command('cursor 0 0')
    settle(servers, 'cursor hidden', {(200, 40): RED})
    print('PASS: cursor, also partly outside the screen')

    for s in servers:
        s.command('app 0 1')   # the surface is replaced, nothing else changes; the picture is cleared
    settle(servers, 'replaced surface: the scene was not drawn again', {(10, 10): RED, (150, 100): BLUE})
    print('PASS: a new surface shows the scene at once')

    both(lambda w: w.c.send(4, payload=struct.pack('<I', one)))
    both(lambda w: w.c.send(4, payload=struct.pack('<I', two)))
    both(lambda w: w.window(0, 0, 160, 120, GREEN))
    for s in servers:
        s.command('app 1 1')   # fit game window: the 160x120 window fills the output
    settle(servers, 'fit window crop', {(10, 10): GREEN, (319, 239): GREEN})
    print('PASS: fit-window crop, scaled')


def main():
    if not shutil.which('glslangValidator') or not shutil.which('cmake') or not headless():
        print('SKIP: needs cmake, glslangValidator and a Vulkan driver with VK_EXT_headless_surface')
        return
    with tempfile.TemporaryDirectory(prefix='ludashi-vulkan-') as directory:
        directory = pathlib.Path(directory)
        build = pathlib.Path(os.environ.get('LUDASHI_VK_BUILD') or directory / 'build')
        jobs = str(os.cpu_count() or 2)
        print('building both servers (minutes on the first run; LUDASHI_VK_BUILD=<dir> keeps them)', flush=True)
        for arguments in (['cmake', '-S', str(root), '-B', str(build), '-DCMAKE_BUILD_TYPE=Release',
                           '-DLUDASHI_VULKAN_HOST=ON'],
                          ['cmake', '--build', str(build), '-j', jobs, '--target', 'ludashix11_host',
                           'ludashix11_vk_host']):
            result = subprocess.run(arguments, capture_output=True, text=True)
            assert result.returncode == 0, result.stdout[-4000:] + result.stderr[-4000:]
        vulkan = build / 'tests' / 'vulkan_host'
        library = str(vulkan) + (':' + os.environ['LD_LIBRARY_PATH'] if 'LD_LIBRARY_PATH' in os.environ else '')
        servers = []
        try:
            servers.append(Server(str(build / 'ludashix11_host'), directory, 'software', {}))
            servers.append(Server(str(vulkan / 'ludashix11_vk_host'), directory, 'vulkan',
                                  {'LD_LIBRARY_PATH': library}))
            scenes(servers)
        except BaseException:
            for s in servers:
                s.log.flush()
                s.log.seek(0)
                lines = [l for l in s.log.read().splitlines() if 'extension' not in l]
                print('\n'.join(lines[-30:]))
            raise
        finally:
            for s in servers:
                s.stop()


if __name__ == '__main__':
    main()
