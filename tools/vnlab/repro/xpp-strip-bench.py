# Server CPU for Grisaia-like GDI frames: 1920x1080 toplevel + child, strips of 30 rows with IncludeInferiors.
# usage: xpp-strip-bench.py <ludashix11_host> <ludashix11/tests> [child]   (FRAMES=60; PREFIX="valgrind --tool=callgrind")
import os, socket, struct, subprocess, sys, resource, tempfile, time
sys.path.insert(0, sys.argv[2])
from test_wire import Client
child_mode = len(sys.argv) > 3
a, b = socket.socketpair()
prefix = os.environ.get('PREFIX', '').split()
log = tempfile.TemporaryFile(mode='w+')
p = subprocess.Popen(prefix + [sys.argv[1], str(b.fileno())], pass_fds=[b.fileno()], stdout=subprocess.PIPE, stderr=log, text=True)
b.close(); assert p.stdout.readline().strip() == 'ready'
c = Client(a)
top, kid, gc = c.base | 1, c.base | 2, c.base | 3
def create(w, parent, x, y, W, H):
    c.send(1, payload=struct.pack('<IIhhHHHHII', w, parent, x, y, W, H, 0, 1, 0, 0)); c.send(8, payload=struct.pack('<I', w))
create(top, c.root, 0, 0, 1920, 1080)
if child_mode: create(kid, top, 0, 0, 1920, 1080)
c.send(55, payload=struct.pack('<IIII', gc, top, 1 << 15, 1)); c.barrier()
strip = os.urandom(1920 * 4) * 30
frames = int(os.environ.get("FRAMES","60"))
u = resource.getrusage(resource.RUSAGE_CHILDREN); t = time.monotonic()
for f in range(frames):
    for y in range(0, 1080, 30):
        c.send(72, 2, struct.pack('<IIHHhhBBH', top, gc, 1920, 30, 0, y, 0, 24, 0) + strip)
    c.barrier()
el = time.monotonic() - t
c.close(); p.terminate(); p.wait(30)
v = resource.getrusage(resource.RUSAGE_CHILDREN)
cpu = v.ru_utime + v.ru_stime - u.ru_utime - u.ru_stime
print(f'child={child_mode}: {el/frames*1000:.2f} ms wall/frame, server cpu {cpu/frames*1000:.2f} ms/frame')
