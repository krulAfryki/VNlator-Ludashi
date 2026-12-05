#!/usr/bin/env python3
"""A whole-frame copy from a parked (offscreen) window is shown as an alias layer above the
target's subtree. On X the copied pixels are only the target's content, so:

- a Present on a mapped window inside the target must not stay covered by the alias
  (Majikoi: after the movie the last movie frame stayed above the game window, which went
  back to presenting to its own client window);
- the copied pixels remain the target's content (reading the target returns them where no
  child covers it);
- a Present on the target itself replaces the alias."""
import os, pathlib, re, socket, struct, subprocess, sys, tempfile, time
from test_wire import Client

MOVIE, GAME, GAME2, OWN = 0xff336699, 0xffaa5511, 0xff11ccee, 0xff777777
TX, TY = 10, 20

def run(binary):
    with tempfile.TemporaryDirectory(prefix='ludashi-alias-child-') as directory:
        channel, child = socket.socketpair(); logpath = pathlib.Path(directory) / 'server.log'
        with logpath.open('w+') as log:
            process = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()],
                stdout=subprocess.PIPE, stderr=log, text=True,
                env=dict(os.environ, LUDASHI_HOST_TRACE_SCENE='1', WINLATOR_X11='1'))
            child.close()
            try:
                assert process.stdout.readline().strip() == 'ready'
                c = Client(channel); present = c.extension('Present')
                toplevel, dummy, parked, game, pmovie, pgame, pgame2, gc, pown = (c.base | i for i in range(1, 10))
                def create(window, parent, x, y, w, h, map_=True):
                    c.send(1, payload=struct.pack('<IIhhHHHHII', window, parent, x, y, w, h, 0, 1, 0, 0))
                    if map_: c.send(8, payload=struct.pack('<I', window))
                create(toplevel, c.root, TX, TY, 64, 64)
                create(dummy, c.root, 0, 0, 1, 1)
                name = b'_NET_WM_WINDOW_OPACITY'
                atom = struct.unpack_from('<I', c.reply(c.send(16, 0, struct.pack('<HH', len(name), 0) + name + b'\0' * (-len(name) % 4))), 8)[0]
                c.send(18, 0, struct.pack('<IIIBxxxI', dummy, atom, 6, 32, 1) + struct.pack('<I', 0))
                create(parked, dummy, 0, 0, 64, 64)
                # The game's own client window inside the toplevel (32x32 at 8,8), mapped later.
                create(game, toplevel, 8, 8, 32, 32, map_=False)
                c.send(55, payload=struct.pack('<III', gc, toplevel, 0))
                for pix, color, size in ((pmovie, MOVIE, 64), (pgame, GAME, 32), (pgame2, GAME2, 32), (pown, OWN, 64)):
                    c.send(53, 24, struct.pack('<IIHH', pix, c.root, size, size))
                    c.send(72, 2, struct.pack('<IIHHhhBBH', pix, gc, size, size, 0, 0, 0, 24, 0) + struct.pack('<I', color) * (size * size))
                c.barrier()
                def submit(window, pix, serial):
                    c.send(present, 1, struct.pack('<IIIIIhhIIIIIQQQ', window, pix, serial, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                    c.barrier()
                def last_frame(serial, timeout=2.0):
                    """Serials of the newest composited frame that contains `serial`."""
                    deadline = time.monotonic() + timeout
                    while time.monotonic() < deadline:
                        lines = logpath.read_text().splitlines()
                        idx = [i for i, l in enumerate(lines) if l.startswith(f'HostScene serial={serial} ')]
                        if idx:
                            i = idx[-1]; lo = i; hi = i
                            while lo > 0 and lines[lo - 1].startswith('HostScene'): lo -= 1
                            while hi + 1 < len(lines) and lines[hi + 1].startswith('HostScene'): hi += 1
                            return [int(re.match(r'HostScene serial=(\d+)', l).group(1)) for l in lines[lo:hi + 1]]
                        time.sleep(.01)
                    return None
                def pixel(drawable, x, y):
                    p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', drawable, x, y, 1, 1, 0xffffffff)))
                    return struct.unpack_from('<I', p, 32)[0] & 0xffffff

                # Movie frame in the parked window, copied whole onto the toplevel -> alias layer.
                submit(parked, pmovie, 7)
                c.send(62, payload=struct.pack('<IIIhhhhHH', parked, toplevel, gc, 0, 0, 0, 0, 64, 64)); c.barrier()
                assert 7 in (last_frame(7) or []), logpath.read_text()[-1500:]

                # The game's client window is mapped and presents again: the movie must not cover it.
                c.send(8, payload=struct.pack('<I', game)); c.barrier()
                submit(game, pgame, 9)
                submit(game, pgame2, 10)
                frame = last_frame(10)
                assert frame is not None and 7 not in frame, (frame, logpath.read_text()[-2000:])
                # The copied movie pixels stay the toplevel's own content outside the child.
                assert pixel(toplevel, 60, 60) == MOVIE & 0xffffff, hex(pixel(toplevel, 60, 60))

                # A Present on the target itself replaces an alias.
                submit(parked, pmovie, 11)
                c.send(62, payload=struct.pack('<IIIhhhhHH', parked, toplevel, gc, 0, 0, 0, 0, 64, 64)); c.barrier()
                assert 11 in (last_frame(11) or []), logpath.read_text()[-1500:]
                submit(toplevel, pown, 12)
                frame = last_frame(12)
                assert frame is not None and 11 not in frame, (frame, logpath.read_text()[-2000:])
                c.close()
                print('PASS: alias layers give way to Presents inside / on their target; copied pixels kept as target content')
            finally:
                process.terminate(); process.wait(10); channel.close()
                log.seek(0); output = log.read()
                assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
