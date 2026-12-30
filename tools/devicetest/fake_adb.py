#!/usr/bin/env python3
"""A stand-in for adb for test_device.py: a phone on its first start, with the windows Android itself
puts over an app (full-screen hint, a permission question, another app's "not responding" box). State in
$FAKE_STATE. A page only moves on when its own button is tapped with nothing lying over it."""
import json
import os
import sys

args = sys.argv[1:]
line = " ".join(args)
path = os.environ["FAKE_STATE"]
try:
    with open(path) as f:
        state = json.load(f)
except OSError:
    state = {"page": "theme", "over": ["hint", "anr"], "scrolled": False, "log": []}

WINDOWS = {"hint": ("android", [("Viewing full screen", 400), ("Got it", 650)]),
           "anr": ("android", [("Pixel Launcher isn't responding", 900), ("Close app", 1100), ("Wait", 1250)]),
           "permission": ("com.google.android.permissioncontroller",
                          [("Allow VNlator to access files?", 900), ("Allow", 1100), ("Don’t allow", 1250)])}
PAGES = {"theme": [("Choose your theme", 200)],
         "components": [("Components", 200), ("Continue", 2200)],
         "runtime": [("Choose environment", 200), ("Continue", 2200)],
         "access": [("Grant permissions", 1500)],
         "allfiles": [("All files access", 200), ("Allow access to manage all files", 600)],
         "main": [("Library", 2300), ("Containers", 2301), ("Settings", 2302)]}
NEXT = {"theme": "components", "components": "runtime", "runtime": "access", "access": "allfiles"}


def screen():
    if state["over"]:
        return WINDOWS[state["over"][0]]
    nodes = list(PAGES[state["page"]])
    if state["page"] == "theme" and state["scrolled"]:
        nodes.append(("Continue", 2200))
    return "com.winlator.cmod", nodes


if "uidump.xml" in line and args[0] == "exec-out":
    package, nodes = screen()
    print('<?xml version="1.0"?><hierarchy rotation="0">' + "".join(
        f'<node text="{t}" package="{package}" clickable="true" checkable="{str(t.startswith("Allow access")).lower()}" '
        f'bounds="[40,{y}][1040,{y + 80}]"/>' for t, y in nodes) + "</hierarchy>")
elif "input tap" in line:
    y = int(line.split()[-1])
    hit = [t for t, top in screen()[1] if top <= y <= top + 80]
    state["log"].append((screen()[0], hit[0] if hit else None))
    if state["over"]:
        if hit and hit[0] in ("Got it", "Wait", "Allow"):
            state["over"].pop(0)
    elif hit and hit[0] in ("Continue", "Grant permissions"):
        state["page"] = NEXT[state["page"]]
        if state["page"] == "allfiles":
            state["over"] = ["permission"]
    elif hit and hit[0].startswith("Allow access"):
        state["page"] = "main"
elif "input swipe" in line:
    state["scrolled"] = True
elif "du -sk" in line:
    print("2000000 /data/data/com.winlator.cmod/files/imagefs")
elif "img_version" in line:
    print("/data/data/com.winlator.cmod/files/imagefs/.winlator/.img_version")
elif "screencap" in line:
    sys.stdout.buffer.write(b"\x89PNG")
elif "wm size" in line:
    print("Physical size: 1080x2400")
elif "pidof" in line:
    print("123")

with open(path, "w") as f:
    json.dump(state, f)
