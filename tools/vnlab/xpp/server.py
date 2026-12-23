#!/usr/bin/env python3
"""The app's X server (ludashix11_host) as a lab display. Used by tools/vnlab/xpp.sh.

  server.py serve --host BIN --dir RUNDIR     listen on /tmp/.X11-unix/Xn, print n, run until SIGTERM
  server.py send CMD ...                      send one command to the server of $XPP_CTRL
  server.py xdotool ARGS...                   the subset of xdotool that run.sh uses
  server.py import ... FILE.png               screenshot of what the app's renderer would show
  server.py send frames FILE                  what the app's HUD reads: frames of every window
"""
import array, os, shutil, signal, socket, struct, subprocess, sys, threading, time

# X wire keycodes of the server's built-in layout (evdev + 8).
CODES = {'Return': 36, 'Escape': 9, 'space': 65, 'Tab': 23, 'BackSpace': 22, 'Delete': 119,
         'Up': 111, 'Down': 116, 'Left': 113, 'Right': 114, 'Home': 110, 'End': 115,
         'Page_Up': 112, 'Page_Down': 117, 'Insert': 118, 'Shift_L': 50, 'shift': 50,
         'Control_L': 37, 'ctrl': 37, 'Alt_L': 64, 'alt': 64,
         **{'F%d' % i: 66 + i for i in range(1, 11)}, 'F11': 95, 'F12': 96,
         **dict(zip('qwertyuiop', range(24, 34))), **dict(zip('asdfghjkl', range(38, 47))),
         **dict(zip('zxcvbnm', range(52, 59))), **dict(zip('1234567890', range(10, 20)))}


def exact(sock, size):
    data = b''
    while len(data) < size:
        piece = sock.recv(size - len(data))
        if not piece:
            raise EOFError
        data += piece
    return data


def serve(args):
    host = args[args.index('--host') + 1]
    rundir = os.path.abspath(args[args.index('--dir') + 1])
    os.makedirs('/tmp/.X11-unix', exist_ok=True)
    listener = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    for number in range(90, 200):
        path = '/tmp/.X11-unix/X%d' % number
        if os.path.exists(path):
            continue
        try:
            listener.bind(path)
            break
        except OSError:
            continue
    else:
        sys.exit('no free display number')
    listener.listen(64)
    channel, child = socket.socketpair()
    shm_channel, shm_child = socket.socketpair()
    screen = os.path.join(rundir, 'screen.ppm')
    frames = os.path.join(rundir, 'frames.txt')
    env = dict(os.environ, LUDASHI_HOST_INPUT='1', LUDASHI_HOST_SCREEN=screen, LUDASHI_HOST_FRAMES=frames, WINLATOR_X11='1')
    env.pop('LD_PRELOAD', None)
    server = subprocess.Popen([host, str(child.fileno()), str(shm_child.fileno())],
                              pass_fds=[child.fileno(), shm_child.fileno()], env=env,
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                              stderr=open(os.path.join(rundir, 'xpp.log'), 'w'), text=True)
    child.close()
    shm_child.close()
    assert server.stdout.readline().strip() == 'ready'
    lock = threading.Lock()
    segments = {}

    def command(line):
        with lock:
            server.stdin.write(line + '\n')
            server.stdin.flush()
            return server.stdout.readline().strip()

    # SysV segments of the Wine processes (xpp_shm.so hands their memfds over here); the server
    # asks for them by id, as the app's sysvshm service answers it on the phone.
    def answer_shm():
        try:
            while True:
                _, wanted = struct.unpack('<BI', exact(shm_channel, 5))
                fd = segments.get(wanted)
                extra = [] if fd is None else [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [fd]))]
                shm_channel.sendmsg([b'\0'], extra)
        except (EOFError, OSError):
            pass

    def listen(path_, handler):
        sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        sock.bind(path_)
        sock.listen(64)

        def loop():
            while True:
                conn, _ = sock.accept()
                threading.Thread(target=handler, args=(conn,), daemon=True).start()
        threading.Thread(target=loop, daemon=True).start()

    def register(conn):
        with conn:
            fds = array.array('i')
            data, ancillary, _, _ = conn.recvmsg(4, socket.CMSG_SPACE(4))
            for level, kind, payload in ancillary:
                if level == socket.SOL_SOCKET and kind == socket.SCM_RIGHTS:
                    fds.frombytes(payload[:4])
            if len(data) == 4 and fds:
                segments[struct.unpack('<I', data)[0]] = fds[0]
                conn.sendall(b'\1')

    def control(conn):
        with conn:
            line = conn.makefile().readline().strip()
            if line.startswith('screen '):
                command('screen 0 0')
                from PIL import Image
                Image.open(screen).save(line[7:])
            elif line.startswith('frames '):
                command('frames 0 0')
                shutil.copyfile(frames, line[7:])
            elif line:
                command(line)
            conn.sendall(b'ok\n')

    threading.Thread(target=answer_shm, daemon=True).start()
    ctrl, shm = os.path.join(rundir, 'ctrl'), os.path.join(rundir, 'shm')
    listen(ctrl, control)
    listen(shm, register)

    def stop(*_):
        server.terminate()
        try:
            server.wait(5)
        except subprocess.TimeoutExpired:
            server.kill()
        os.unlink(path)
        os._exit(0)
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    with open(os.path.join(rundir, 'display.tmp'), 'w') as f:
        f.write(str(number))
    os.rename(os.path.join(rundir, 'display.tmp'), os.path.join(rundir, 'display'))

    def accept():
        while True:
            conn, _ = listener.accept()
            channel.sendmsg([b'c'], [(socket.SOL_SOCKET, socket.SCM_RIGHTS, array.array('i', [conn.fileno()]))])
            conn.close()
    threading.Thread(target=accept, daemon=True).start()
    server.wait()
    print('server exited', server.returncode, file=sys.stderr)
    stop()


def send(line):
    with socket.socket(socket.AF_UNIX) as sock:
        sock.settimeout(30)
        sock.connect(os.environ['XPP_CTRL'])
        sock.sendall((line + '\n').encode())
        sock.recv(16)


def key(name, down):
    """Hardware-style key (nativeInput kind 2); anything else as a keysym (kind 6)."""
    parts = name.split('+') if len(name) > 1 else [name]
    for part in parts if down else reversed(parts):
        code = CODES.get(part)
        if code is None and len(part) == 1:
            code = CODES.get(part.lower())
        if code is not None:
            send('key %d %d' % (code, down))
        else:
            send('keysym %d %d' % (keysym(part), down))


def keysym(char):
    point = ord(char[0])
    if char == '\n':
        return 0xff0d
    return point if 0x20 <= point <= 0xff else 0x01000000 | point


def xdotool(args):
    if args and args[0] == 'search':
        real = next(p for p in ('/usr/bin/xdotool',) if os.path.exists(p))
        os.execv(real, [real] + args)
    i = 0
    while i < len(args):
        op = args[i]
        i += 1
        if op == 'mousemove':
            send('absolute %s %s' % (args[i], args[i + 1]))
            i += 2
        elif op in ('mousedown', 'mouseup', 'click'):
            button = args[i]
            i += 1
            if op != 'mouseup':
                send('button %s 1' % button)
            if op != 'mousedown':
                send('button %s 0' % button)
        elif op in ('keydown', 'keyup'):
            key(args[i], int(op == 'keydown'))
            i += 1
        elif op == 'sleep':
            time.sleep(float(args[i]))
            i += 1
        elif op == 'type':
            rest = args[i:]
            delay = 0.04
            if rest[:1] == ['--delay']:
                delay, rest = int(rest[1]) / 1000, rest[2:]
            if rest[:1] == ['--']:
                rest = rest[1:]
            for char in ' '.join(rest):
                send('keysym %d 1' % keysym(char))
                send('keysym %d 0' % keysym(char))
                time.sleep(delay)
            return
        else:
            sys.exit('xpp xdotool: unknown ' + op)


if __name__ == '__main__':
    mode, rest = sys.argv[1], sys.argv[2:]
    if mode == 'serve':
        serve(rest)
    elif mode == 'send':
        send(' '.join(rest))
    elif mode == 'xdotool':
        xdotool(rest)
    elif mode == 'import':
        send('screen ' + os.path.abspath(rest[-1]))
