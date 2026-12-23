#!/usr/bin/env python3
"""Text input by keysym (nativeInput kind 6): a keysym the layout types unshifted uses its
key; anything else (accents, kana, emoji, shifted symbols) is bound to a spare keycode,
announced with MappingNotify before the KeyPress, and released on that keycode."""
import os, socket, struct, subprocess, sys, tempfile
from test_wire import Client

def run(binary):
    channel, child = socket.socketpair()
    with channel, child, tempfile.TemporaryFile(mode="w+") as log:
        process = subprocess.Popen([binary, str(child.fileno())], pass_fds=(child.fileno(),),
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=log, text=True,
            env=dict(os.environ, LUDASHI_HOST_INPUT="1"))
        child.close()
        try:
            assert process.stdout.readline().strip() == "ready"
            c = Client(channel); other = Client(channel)
            window = c.base | 1
            c.send(1, payload=struct.pack("<IIhhHHHHIII", window, c.root, 0, 0, 32, 32, 0, 1, 0, 1 << 11, 3))
            c.send(8, payload=struct.pack("<I", window))
            c.send(42, 1, struct.pack("<II", window, 0)); c.barrier(); other.barrier()
            def keysym(value, pressed):
                process.stdin.write(f"keysym {value} {int(pressed)}\n"); process.stdin.flush()
                assert process.stdout.readline().strip() == "input"
            def events(client):  # (type, keycode or first remapped keycode) until a reply
                seq = client.send(43); result = []
                while True:
                    p = client.packet()
                    assert p[0] != 0, p.hex()
                    if p[0] == 1 and struct.unpack_from('<H', p, 2)[0] == seq & 0xffff: return result
                    if p[0] in (2, 3): result.append((p[0], p[1]))
                    if p[0] == 34: result.append((34, p[5], p[4], p[6]))
            def mapping(code):
                reply = c.reply(c.send(101, payload=struct.pack("<BBH", code, 1, 0)))
                return struct.unpack_from("<2I", reply, 32)

            # 'a' is on its own key: no remap, release matches.
            keysym(ord('a'), 1); keysym(ord('a'), 0)
            assert events(c) == [(2, 38), (3, 38)] and events(other) == []

            # Hiragana and an emoji keysym: two different spare keycodes, MappingNotify first
            # (also to clients without the focus), releases on the same keycode.
            used = []
            for value in (0x01003042, 0x0101f600, ord('A'), 0xe9):
                keysym(value, 1); got = events(c)
                assert [g[0] for g in got] == [34, 2], (hex(value), got)
                code = got[0][1]
                assert got[0][2:] == (1, 1) and got[1][1] == code, got   # request=Keyboard, count 1
                assert events(other) == [(34, code, 1, 1)]
                assert mapping(code) == (value, value)
                keysym(value, 1)                        # repeat press: suppressed
                keysym(value, 0); keysym(value, 0)      # second release: ignored
                assert events(c) == [(3, code)]
                used.append(code)
            assert len(set(used)) == 4 and not set(used) & {38, 133, 134}, used
            assert mapping(38) == (ord('a'), ord('A'))

            # Only a few spare keycodes are ever bound at once (Wine runs out of virtual keys
            # otherwise and types wrong characters); the newest ones keep their meaning.
            codes = []
            for value in range(0x01004e00, 0x01004e00 + 40):
                keysym(value, 1); keysym(value, 0)
                codes.append(events(c)[1][1]); events(other)
            table = c.reply(c.send(101, payload=struct.pack("<BBH", 8, 248, 0)))
            syms = struct.unpack_from("<496I", table, 32)
            assert sum(1 for k in range(248) if syms[2 * k] >= 0x01000000) == 10
            assert len(set(codes)) == 10
            for back in range(10):
                assert syms[2 * (codes[-1 - back] - 8)] == 0x01004e00 + 39 - back, back
            keysym(0x01003042, 1); keysym(0x01003042, 0); used[0] = events(c)[1][1]; events(other)

            # A bound keysym is reused without another MappingNotify.
            keysym(0x01003042, 1); keysym(0x01003042, 0)
            assert events(c) == [(2, used[0]), (3, used[0])]

            # Many distinct characters recycle spares and never touch the layout.
            before = c.reply(c.send(101, payload=struct.pack("<BBH", 8, 248, 0)))[32:]
            for value in range(0x01004e00, 0x01004e00 + 300):
                keysym(value, 1); keysym(value, 0)
                got = events(c); events(other)
                assert [g[0] for g in got] == [34, 2, 3] and got[0][1] == got[1][1] == got[2][1], got
            after = c.reply(c.send(101, payload=struct.pack("<BBH", 8, 248, 0)))[32:]
            pairs = lambda data: [struct.unpack_from('<2I', data, i * 8) for i in range(248)]
            for old, new in zip(pairs(before), pairs(after)):
                if old != new: assert new[0] == new[1] and new[0] >= 0x01000000 and (old == (0, 0) or old[0] == old[1])
            # Invalid values do nothing.
            for value in (0, -1, 0x20000000):
                keysym(value, 1); keysym(value, 0)
            assert events(c) == []
            c.close(); other.close()
            print('PASS: keysym injection (existing key, spare rebinding + MappingNotify, pairing, reuse)')
        finally:
            process.terminate(); process.wait(10)
            log.seek(0); output = log.read()
            assert process.returncode == 0 and 'ERROR: AddressSanitizer' not in output and 'runtime error:' not in output, output

if __name__ == '__main__':
    run(sys.argv[1])
