#!/usr/bin/env python3
# Stands in for the app's WineRequestHandler: prints each request, answers vnopen.exe (code 4) with 0.
#   vnopen-server.py [--mute]   (--mute: an app that does not know the request, closes without answer)
import socket, struct, sys

s = socket.socket()
s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(("127.0.0.1", 20000))
s.listen(8)
s.settimeout(90)
try:
    while True:
        c, _ = s.accept()
        c.settimeout(3)
        data = c.recv(8)
        if len(data) == 8:
            code, size = struct.unpack(">II", data)
            body = c.recv(size, socket.MSG_WAITALL) if size else b""
            print(code, body.decode("utf-8", "replace"), flush=True)
            if code == 4 and "--mute" not in sys.argv:
                c.sendall(struct.pack(">I", 0))
        c.close()
except socket.timeout:
    pass
