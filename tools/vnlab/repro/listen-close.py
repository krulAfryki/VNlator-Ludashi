#!/usr/bin/env python3
# What WinHandler's rumble listener relies on: closing a listening socket does not wake a
# thread blocked in accept(), so the abstract name stays taken. shutdown() first does.
# Android's LocalServerSocket.close() is a plain close().
import ctypes, os, socket, sys, threading, time

libc = ctypes.CDLL(None, use_errno=True)

def attempt(shutdown_first):
    name = "\0vn-listen-%d-%d" % (os.getpid(), shutdown_first)
    server = socket.socket(socket.AF_UNIX)
    server.bind(name)
    server.listen(1)
    fd = server.fileno()
    # The raw call: Python's accept() would poll and notice the close itself.
    waiter = threading.Thread(target=libc.accept, args=(fd, None, None), daemon=True)
    waiter.start()
    time.sleep(0.2)
    if shutdown_first:
        server.shutdown(socket.SHUT_RDWR)
    server.close()
    waiter.join(0.5)
    again = socket.socket(socket.AF_UNIX)
    try:
        again.bind(name)
        result = "name free again"
    except OSError as error:
        result = "name still taken (%s)" % error.strerror
    print("%-18s accept thread %s, %s" % ("shutdown + close:" if shutdown_first else "close only:",
          "still blocked" if waiter.is_alive() else "returned", result))

attempt(False)
attempt(True)
