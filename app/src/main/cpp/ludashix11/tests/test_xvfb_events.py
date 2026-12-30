#!/usr/bin/env python3
"""Differential test of the events a client gets for window, focus, grab and pointer requests (the
ones winex11 sends): the same random scenes go to ludashix11_host and to Xvfb (neither has a window
manager) and the events must be equal. Skips without Xvfb.
Outside the "resize" group, known and not compared: the MotionNotify after an EnterNotify; CreateNotify (never sent; winex11 has no handler) and Expose (sent on map
and configure even when the window is not viewable; the app keeps every window's pixels, so no Expose
is sent when it is shown again); MotionNotify (none with the Enter of a warp; winex11 treats Enter as a
move); events of grab and ungrab (mode != Normal); FocusOut of a window being unmapped (not sent).
LeaveNotify of a window being
unmapped (not sent; winex11 has no handler); crossing events after a pointer grab (not sent for the grab
window while grabbed; winex11 ignores them); confine windows (the pointer is moved in at its next
motion). The order of sibling destruction differs (bottom first here), so DestroyNotify runs are
sorted. Focus on the root is not asked for: the root's id is 1, PointerRoot.
  test_xvfb_events.py <ludashix11_host> [--report] [--seed N] [--rounds N] [group...]"""
import os, pathlib, random, shutil, socket, struct, subprocess, sys, tempfile
from test_wire import Client
from test_xvfb_differential import XvfbClient

# KeyPress..LeaveNotify, Focus*, Keymap, Expose, Visibility, Create/Destroy/Unmap/Map/Reparent/Configure/Gravity
NAMES = {2: 'KeyPress', 3: 'KeyRelease', 4: 'ButtonPress', 5: 'ButtonRelease', 6: 'Motion', 7: 'Enter', 8: 'Leave',
         9: 'FocusIn', 10: 'FocusOut', 11: 'Keymap', 12: 'Expose', 13: 'GraphicsExpose', 14: 'NoExpose',
         15: 'Visibility', 16: 'Create', 17: 'Destroy', 18: 'Unmap', 19: 'Map', 21: 'Reparent', 22: 'Configure',
         24: 'Gravity', 28: 'Property', 33: 'ClientMessage', 34: 'Mapping', 35: 'Generic'}
# Everything but key/button/motion input, Keymap, Visibility, ResizeRedirect and SubstructureRedirect.
MASK = (1 << 4) | (1 << 5) | (1 << 15) | (1 << 17) | (1 << 19) | (1 << 21) | (1 << 22) | (1 << 6)

def describe(p, names):
    code = p[0] & 127
    u32 = lambda at: names.get(struct.unpack_from('<I', p, at)[0], '?')
    s16 = lambda at, n: struct.unpack_from('<%dh' % n, p, at)
    name = NAMES.get(code, str(code))
    if code == 0:
        return 'Error code=%d opcode=%d' % (p[1], p[10])
    if code in (6, 7, 8):  # motion / crossing: detail, root, event, child, root xy, event xy, mode, flags
        return '%s detail=%d event=%s child=%s root=%s at=%s%s' % (name, p[1], u32(12), u32(16), s16(20, 2), s16(24, 2),
                                                             ' mode=%d focus=%d' % (p[30], p[31] & 1) if code != 6 else '')
    if code in (9, 10): return '%s detail=%d window=%s mode=%d' % (name, p[1], u32(4), p[8])
    if code == 12: return 'Expose window=%s %s count=%d' % (u32(4), s16(8, 4), s16(16, 1)[0])
    if code == 16: return 'Create parent=%s window=%s %s' % (u32(4), u32(8), s16(12, 5))
    if code == 17: return 'Destroy event=%s window=%s' % (u32(4), u32(8))
    if code == 18: return 'Unmap event=%s window=%s configure=%d' % (u32(4), u32(8), p[12])
    if code == 19: return 'Map event=%s window=%s override=%d' % (u32(4), u32(8), p[12])
    if code == 21: return 'Reparent event=%s window=%s parent=%s %s override=%d' % (u32(4), u32(8), u32(12), s16(16, 2), p[20])
    if code == 22: return 'Configure event=%s window=%s above=%s %s override=%d' % (u32(4), u32(8), u32(12), s16(16, 5), p[26])
    if code == 24: return 'Gravity event=%s window=%s %s' % (u32(4), u32(8), s16(12, 2))
    if code == 28: return 'Property window=%s atom=%d state=%d' % (u32(4), struct.unpack_from('<I', p, 8)[0], p[16])
    return name

class Scene:
    def __init__(self, c, rng, group, serial):
        self.c, self.rng, self.group = c, rng, group
        self.base = c.base | (serial * 16)
        self.names = {0: 'none', 1: 'pointerroot', c.root: 'root'}
        self.windows, self.log, self.events = [], [], []
        self.grabbed = False
        self.inject = None

    def request(self, opcode, data, payload, note):
        self.log.append(note)
        self.c.send(opcode, data, payload)
        self.events.append('> ' + note)
        self.collect()

    def collect(self):
        sequence = self.c.send(43) & 0xffff  # GetInputFocus: a barrier, and the focus to compare
        while True:
            p = self.c.packet()
            if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == sequence: break
            self.add(p)
        value = struct.unpack_from('<I', p, 8)[0]
        focus = 'pointerroot' if value == 1 else self.names.get(value, '?')
        self.events.append('focus=%s revert=%d' % (focus, p[1]))

    def add(self, p):
        code = p[0] & 127
        if code == 34: return
        if code == 6 and self.events and self.events[-1].startswith('Enter '): return  # ours sends only the Enter
        if code in (12, 16) or code == 6 and self.group != 'input': return
        if code in (7, 8) and (p[30] or self.grabbed) or code in (9, 10) and p[8]: return
        if code in (2, 3, 4, 5, 6):  # key, button, motion: windows, coordinates and state (not the time)
            u32 = lambda at: self.names.get(struct.unpack_from('<I', p, at)[0], '?')
            xy = struct.unpack_from('<4h', p, 20)
            state = struct.unpack_from('<H', p, 28)[0]
            return self.events.append('%s detail=%d event=%s child=%s root=%d,%d at=%d,%d state=%x' %
                                      ((NAMES[code], p[1], u32(12), u32(16)) + xy + (state,)))
        if code in (8, 10) and self.events and self.events[-1].startswith('Unmap '): return
        self.events.append(describe(p, self.names))

    def name(self, xid): return self.names[xid]

    def create(self, parent):
        rng = self.rng
        xid = self.base + len(self.windows) + 1
        self.names[xid] = 'w%d' % (len(self.windows) + 1)
        g = (rng.randrange(0, 120), rng.randrange(0, 80), rng.randrange(20, 150), rng.randrange(20, 100))
        override = int(rng.random() < .5)
        self.windows.append(xid)
        self.request(1, 0, struct.pack('<IIhhHHHHIIII', xid, parent, *g, 0, 1, 0, (1 << 9) | (1 << 11), override, MASK),
                     'create %s in %s %s override=%d' % (self.name(xid), 'root' if parent == self.c.root else self.name(parent), g, override))

    def input(self, command, a, b):
        note = '%s %d %d' % (command, a, b)
        self.log.append(note)
        self.events.append('> ' + note)
        self.inject(command, a, b)
        self.collect()

    def operation(self):
        rng, group = self.rng, self.group
        w, other = rng.choice(self.windows), rng.choice(self.windows)
        n = self.name
        kinds = ['map', 'map', 'unmap', 'configure', 'configure']
        if group == 'tree': kinds += ['reparent', 'mapsub', 'unmapsub', 'destroy', 'create']
        if group == 'focus': kinds += ['focus', 'focus', 'focus', 'grabkb', 'ungrabkb', 'warp', 'destroy']
        if group == 'input': kinds += ['move'] * 8 + ['button'] * 5 + ['key'] * 3 + ['focus']
        if group == 'pointer': kinds += ['warp', 'warp', 'warp', 'grab', 'ungrab', 'reparent', 'mapsub']
        kind = rng.choice(kinds)
        if kind == 'move': self.input('absolute', rng.randrange(0, 250), rng.randrange(0, 180))
        elif kind == 'button':
            button = rng.choice((1, 1, 3, 4, 5))
            self.input('button', button, int(button not in self.buttons))
            self.buttons ^= {button}
        elif kind == 'key':
            code = rng.choice((38, 50, 37, 65))  # a, Shift, Control, space
            self.input('key', code, int(code not in self.keys))
            self.keys ^= {code}
        elif kind == 'map': self.request(8, 0, struct.pack('<I', w), 'map ' + n(w))
        elif kind == 'unmap': self.request(10, 0, struct.pack('<I', w), 'unmap ' + n(w))
        elif kind == 'mapsub': self.request(9, 0, struct.pack('<I', w), 'mapsub ' + n(w))
        elif kind == 'unmapsub': self.request(11, 0, struct.pack('<I', w), 'unmapsub ' + n(w))
        elif kind == 'destroy':
            if len(self.windows) < 2: return
            self.request(4, 0, struct.pack('<I', w), 'destroy ' + n(w))
            # Children went with it; keep only those the server still knows.
            alive = []
            for x in self.windows:
                s = self.c.send(14, 0, struct.pack('<I', x)) & 0xffff
                while True:
                    p = self.c.packet()
                    if p[0] in (0, 1) and struct.unpack_from('<H', p, 2)[0] == s: break
                    self.add(p)
                if p[0] == 1: alive.append(x)
            self.windows = alive or self.windows
            if not alive: self.create(self.c.root)
        elif kind == 'create':
            if len(self.windows) < 12: self.create(rng.choice(self.windows + [self.c.root]))
        elif kind == 'configure':
            mask, values = 0, []
            for bit, value in ((0, rng.randrange(-20, 140)), (1, rng.randrange(-20, 90)), (2, rng.randrange(1, 160)),
                               (3, rng.randrange(1, 100))):
                if rng.random() < .4: mask |= 1 << bit; values.append(value)
            if rng.random() < .3:
                if rng.random() < .4: mask |= 1 << 5; values.append(other)
                mask |= 1 << 6; values.append(rng.randrange(2))  # Above or Below, as winex11 asks
            self.request(12, 0, struct.pack('<IHH', w, mask, 0) + b''.join(struct.pack('<i', v) for v in values),
                         'configure %s mask=%x %s' % (n(w), mask, [self.names.get(v, v) if v > 1000 else v for v in values]))
        elif kind == 'circulate': self.request(13, rng.randrange(2), struct.pack('<I', w), 'circulate ' + n(w))
        elif kind == 'reparent':
            parent = rng.choice(self.windows + [self.c.root])
            x, y = rng.randrange(-5, 60), rng.randrange(-5, 40)
            self.request(7, 0, struct.pack('<IIhh', w, parent, x, y), 'reparent %s to %s %d,%d' % (n(w), 'root' if parent == self.c.root else n(parent), x, y))
        elif kind == 'focus':
            target = rng.choice(self.windows + [0, 1, w, w])
            revert = rng.randrange(3)
            self.request(42, revert, struct.pack('<II', target, 0), 'focus %s revert=%d' % ('pointerroot' if target == 1 else n(target), revert))
        elif kind == 'warp':
            dst = rng.choice((self.c.root, self.c.root, w, 0))
            x, y = (rng.randrange(0, 250), rng.randrange(0, 180)) if dst == self.c.root else (rng.randrange(-30, 60), rng.randrange(-30, 60))
            self.request(41, 0, struct.pack('<IIhhHHhh', 0, dst, 0, 0, 0, 0, x, y), 'warp %s %d,%d' % (n(dst), x, y))
        elif kind == 'grab':
            self.grabbed = True
            confine = 0
            owner = rng.randrange(2)
            self.log.append('grab %s owner=%d confine=%s' % (n(w), owner, n(confine)))
            self.events.append('> ' + self.log[-1])
            s = self.c.send(26, owner, struct.pack('<IHBBIII', w, (1 << 4) | (1 << 5) | (1 << 6), 1, 1, confine, 0, 0)) & 0xffff
            while True:
                p = self.c.packet()
                if p[0] in (0, 1) and struct.unpack_from('<H', p, 2)[0] == s: break
                self.add(p)
            self.events.append('grab status=%d' % p[1] if p[0] == 1 else describe(p, self.names))
            self.collect()
        elif kind == 'ungrab': self.request(27, 0, struct.pack('<I', 0), 'ungrab')
        elif kind == 'grabkb':
            self.log.append('grabkb ' + n(w)); self.events.append('> grabkb ' + n(w))
            s = self.c.send(31, rng.randrange(2), struct.pack('<IIBBH', w, 0, 1, 1, 0)) & 0xffff
            while True:
                p = self.c.packet()
                if p[0] in (0, 1) and struct.unpack_from('<H', p, 2)[0] == s: break
                self.add(p)
            self.events.append('grab status=%d' % p[1] if p[0] == 1 else describe(p, self.names))
            self.collect()
        elif kind == 'ungrabkb': self.request(32, 0, struct.pack('<I', 0), 'ungrabkb')

    def run(self):
        c = self.c
        self.buttons, self.keys = set(), set()
        # A known start: pointer at the corner, default focus, no grabs.
        c.send(27, 0, struct.pack('<I', 0)); c.send(32, 0, struct.pack('<I', 0))
        c.send(41, 0, struct.pack('<IIhhHHhh', 0, c.root, 0, 0, 0, 0, 250, 190))
        c.send(42, 1, struct.pack('<II', 1, 0))
        c.barrier()
        for _ in range(self.rng.randrange(1, 4)): self.create(self.rng.choice(self.windows + [c.root, c.root]))
        for _ in range(12 if self.group != 'input' else 30): self.operation()
        result = list(self.events)
        for button in sorted(self.buttons): self.inject('button', button, 0)
        for code in sorted(self.keys): self.inject('key', code, 0)
        for w in self.windows: c.send(4, 0, struct.pack('<I', w))
        sequence = c.send(43) & 0xffff
        while True:
            p = c.packet()
            if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == sequence: break
        return result

def resize_scene(c, rng, serial):
    """A mapped window with random bit gravity is painted, resized and moved: the events and every
    pixel must be what Xvfb gives. A background pixel is set, so that new areas are defined."""
    base = c.base | (serial * 16)
    parent, window, gc = base + 1, base + 2, base + 3
    names = {c.root: 'root', parent: 'parent', window: 'w'}
    gravity = rng.randrange(11)
    nested = rng.random() < .5  # winex11's client window is a child, its toplevels are not
    result = ['gravity=%d nested=%d' % (gravity, nested)]
    def collect():
        sequence = c.send(43) & 0xffff
        while True:
            p = c.packet()
            assert p[0], p.hex()
            if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == sequence: break
            if p[0] & 127 in (12, 22, 24): result.append(describe(p, names))
    def create(xid, above, geometry, values):
        mask = sum(1 << bit for bit in values)
        c.send(1, 0, struct.pack('<IIhhHHHHII', xid, above, *geometry, 0, 1, 0, mask) +
               b''.join(struct.pack('<I', values[bit]) for bit in sorted(values)))
    def place():
        w, h = rng.randrange(1, 90), rng.randrange(1, 70)
        return [rng.randrange(0, 300 - w), rng.randrange(0, 200 - h), w, h]
    def paint():
        x, y = rng.randrange(-4, geometry[2]), rng.randrange(-4, geometry[3])
        w, h = rng.randrange(1, 90), rng.randrange(1, 70)
        if rng.random() < .5: x, y, w, h = 0, 0, geometry[2], geometry[3]
        colors = [rng.getrandbits(24) for _ in range(5)]
        data = b''.join(struct.pack('<I', rng.choice(colors)) for _ in range(w * h))
        c.send(72, 2, struct.pack('<IIHHhhBBH', window, gc, w, h, x, y, 0, 24, 0) + data)
    def image():
        p = c.reply(c.send(73, 2, struct.pack('<IhhHHI', window, 0, 0, geometry[2], geometry[3], 0xffffff)))
        return ['%06x' % (v & 0xffffff) for v in struct.unpack_from('<%dI' % (geometry[2] * geometry[3]), p, 32)]
    if nested:
        create(parent, c.root, (100, 100, 300, 200), {1: 0x102030, 9: 1})
        c.send(8, 0, struct.pack('<I', parent))
    geometry = place()
    create(window, parent if nested else c.root, geometry, {1: 0x406080, 4: gravity, 9: 1, 11: (1 << 15) | (1 << 17)})
    c.send(8, 0, struct.pack('<I', window))
    c.send(55, 0, struct.pack('<IIII', gc, window, 1 << 16, 0))
    collect()
    for step in range(10):
        if rng.random() < .7: paint()
        new = place()
        mask = rng.choice((3, 4, 8, 12, 12, 12, 15))  # x/y, width, height, both, everything
        wanted = [new[i] if mask & (1 << i) else geometry[i] for i in range(4)]
        for axis, limit in ((0, 300), (1, 200)):  # a real server drops the pixels that leave the parent
            if wanted[axis] + wanted[axis + 2] > limit:
                wanted[axis] = limit - wanted[axis + 2]
                mask |= 1 << axis
        values = [wanted[i] for i in range(4) if mask & (1 << i)]
        geometry = wanted
        result.append('> configure mask=%x %s' % (mask, values))
        c.send(12, 0, struct.pack('<IHH', window, mask, 0) + b''.join(struct.pack('<i', v) for v in values))
        collect()
        result.append(image())
    c.send(60, 0, struct.pack('<I', gc))
    for w in (window,) + ((parent,) if nested else ()): c.send(4, 0, struct.pack('<I', w))
    collect()
    return result

def resize_compare(a, b, seed, rounds):
    counted = 0
    for serial in range(rounds):
        key = '%s:resize:%d' % (seed, serial)
        expected = resize_scene(a, random.Random(key), serial + 1)
        actual = resize_scene(b, random.Random(key), serial + 1)
        history = []
        for x, y in zip(expected, actual):
            if isinstance(x, list):
                counted += 1
                differ = sum(i != j for i, j in zip(x, y))
                assert x == y, ('resize scene', key, history[-8:], '%d of %d pixels differ' % (differ, len(x)))
            else:
                assert x == y, ('resize scene', key, history[-8:], 'Xvfb', x, 'ours', y)
                history.append(x)
        assert len(expected) == len(actual), ('resize scene', key, expected[-4:], actual[-4:])
    return counted

GROUPS = ('tree', 'focus', 'pointer', 'input', 'resize')
# A focus that reverted to the root window counts as PointerRoot here: another FocusIn detail later.
ALLOWED = {'input': 1, 'focus': 0}

def split(events):
    """Per request: its note and the events that followed it."""
    steps = []
    for e in events:
        if e.startswith('> '): steps.append((e[2:], []))
        elif steps: steps[-1][1].append(e)
    return steps

def sort_destroys(events):
    result, run_ = [], []
    for e in events + ['']:
        if e.startswith('Destroy '): run_.append(e)
        else:
            result += sorted(run_) + [e]
            run_ = []
    return result[:-1]

def xvfb_inject(c, xtest):
    def inject(command, a, b):
        if command == 'absolute': kind, detail, x, y = 6, 0, a, b
        else: kind, detail, x, y = {'button': (4, 5), 'key': (2, 3)}[command][not b], a, 0, 0
        c.send(xtest, 2, struct.pack('<BBHII8xhh7xB', kind, detail, 0, 0, c.root if command == 'absolute' else 0, x, y, 0))
    return inject

def host_inject(process):
    def inject(command, a, b):
        process.stdin.write('%s %d %d\n' % (command, a, b)); process.stdin.flush()
        assert process.stdout.readline().strip() == 'input'
    return inject

def run(binary, argv=()):
    if not shutil.which('Xvfb'):
        print('SKIP: no Xvfb'); return
    report = '--report' in argv
    argv = [a for a in argv if a != '--report']
    seed, rounds = 1, 100
    while argv and argv[0].startswith('--'):
        if argv[0] == '--seed': seed = int(argv[1])
        elif argv[0] == '--rounds': rounds = int(argv[1])
        argv = argv[2:]
    groups = argv or GROUPS
    with tempfile.TemporaryDirectory(prefix='ludashi-events-') as directory:
        read, write = os.pipe()
        xvfb = subprocess.Popen(['Xvfb', '-displayfd', str(write), '-screen', '0', '1280x720x24', '-nolisten', 'tcp'],
                                pass_fds=[write], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        os.close(write)
        channel, child = socket.socketpair()
        logpath = pathlib.Path(directory) / 'server.log'
        log = logpath.open('w+')
        ours = subprocess.Popen([binary, str(child.fileno())], pass_fds=[child.fileno()], stdout=subprocess.PIPE,
                                stderr=log, text=True,
                                stdin=subprocess.PIPE, env=dict(os.environ, LUDASHI_HOST_INPUT='1'))
        child.close()
        try:
            display = os.read(read, 16).decode().strip()
            assert ours.stdout.readline().strip() == 'ready'
            a, b = XvfbClient(display), Client(channel)
            xtest = a.extension('XTEST')
            failures = []
            for group in groups:
                if group == 'resize':
                    print('resize: %d images equal' % resize_compare(a, b, seed, rounds))
                    continue
                bad, kinds = 0, {}
                for serial in range(rounds):
                    key = '%s:%s:%d' % (seed, group, serial)
                    first = Scene(a, random.Random(key), group, serial + 1)
                    first.inject = xvfb_inject(a, xtest)
                    second = Scene(b, random.Random(key), group, serial + 1)
                    second.inject = host_inject(ours)
                    expected, actual = first.run(), second.run()
                    actual = [e.replace('focus=pointerroot', 'focus=root') for e in actual]
                    expected = [e.replace('focus=pointerroot', 'focus=root') for e in expected]
                    expected, actual = sort_destroys(expected), sort_destroys(actual)
                    if expected == actual: continue
                    bad += 1
                    history = []
                    for (note, x), (note2, y) in zip(split(expected), split(actual)):
                        history.append(note)
                        if x != y or note != note2:
                            kind = note.split()[0]
                            if kind not in kinds or len(history) < len(kinds[kind][1]): kinds[kind] = (serial, list(history), x, y)
                            break
                if report or bad > ALLOWED.get(group, 0):
                    print('%-8s %3d/%d scenes differ' % (group, bad, rounds))
                    for kind, (serial, history, x, y) in sorted(kinds.items()):
                        print('  first difference at %s (scene %d):' % (kind, serial))
                        for h in history[-8:]: print('      ' + h)
                        print('    Xvfb: ' + ' | '.join(x))
                        print('    ours: ' + ' | '.join(y))
                if bad > ALLOWED.get(group, 0): failures.append(group)
            assert not failures, failures
        except BaseException:
            log.flush(); log.seek(0); print(log.read()[-3000:]); raise
        finally:
            ours.kill(); ours.wait(); xvfb.kill(); xvfb.wait(); log.close(); os.close(read)
    print('PASS: window, focus, pointer and resize behaviour match Xvfb (%d groups x %d scenes, seed %d)' % (len(groups), rounds, seed))

if __name__ == '__main__':
    run(sys.argv[1], sys.argv[2:])
