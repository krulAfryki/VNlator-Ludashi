"""Small adb driver for the device test: UI by text/description/bounds, crash and ANR detection, step report.

No third-party modules. Everything talks to one device through $ADB (default "adb")."""
import json
import os
import re
import shlex
import signal
import subprocess
import time
import traceback
import xml.etree.ElementTree as ET

PKG = "com.winlator.cmod"
ADB = os.environ.get("ADB", "adb")


def sh(args, timeout=60, binary=False):
    """Runs adb with the given arguments; never raises. Returns (exit code, output)."""
    try:
        r = subprocess.run([ADB] + args, capture_output=True, timeout=timeout)
        out = r.stdout if binary else (r.stdout + r.stderr).decode("utf-8", "replace")
        return r.returncode, out
    except subprocess.TimeoutExpired:
        return 124, b"" if binary else "timeout"
    except OSError as e:
        return 127, b"" if binary else str(e)


def shell(command, timeout=60):
    return sh(["shell", command], timeout)[1]


def q(path):
    return shlex.quote(path)


def colour_shares(raw, colours, tolerance=24, step=4):
    """From a raw `screencap` (header, then RGBA rows): the share of the screen near each colour."""
    width = int.from_bytes(raw[0:4], "little")
    height = int.from_bytes(raw[4:8], "little")
    head = len(raw) - width * height * 4
    if width <= 0 or head < 8 or head > 32:
        raise ValueError("not a raw screen capture")
    counts = [0] * len(colours)
    total = 0
    for y in range(0, height, step):
        for x in range(0, width, step):
            at = head + (y * width + x) * 4
            total += 1
            for i, colour in enumerate(colours):
                if all(abs(raw[at + c] - colour[c]) <= tolerance for c in range(3)):
                    counts[i] += 1
    return [n / total for n in counts]


# ---------------------------------------------------------------- app strings

def load_strings(res_dir):
    """English app strings by resource name, so the test follows label changes."""
    strings = {}
    values = os.path.join(res_dir, "values")
    for name in sorted(os.listdir(values)):
        if not name.endswith(".xml"):
            continue
        for node in ET.parse(os.path.join(values, name)).getroot():
            if node.tag == "string" and node.get("name"):
                strings[node.get("name")] = unescape("".join(node.itertext()))
    return strings


def unescape(text):
    text = text.strip()
    if len(text) >= 2 and text[0] == '"' and text[-1] == '"':
        text = text[1:-1]
    return re.sub(r"\\(.)", lambda m: {"n": "\n", "t": "\t"}.get(m.group(1), m.group(1)), text)


# ---------------------------------------------------------------- UI tree

class Node:
    def __init__(self, element, parent):
        a = element.attrib
        self.parent = parent
        self.text = a.get("text", "")
        self.desc = a.get("content-desc", "")
        self.rid = a.get("resource-id", "")
        self.cls = a.get("class", "")
        self.package = a.get("package", "")
        self.clickable = a.get("clickable") == "true"
        self.checkable = a.get("checkable") == "true"
        self.enabled = a.get("enabled") != "false"
        self.scrollable = a.get("scrollable") == "true"
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", a.get("bounds", ""))
        self.bounds = tuple(int(v) for v in m.groups()) if m else (0, 0, 0, 0)
        self.children = []

    @property
    def center(self):
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2

    def visible(self):
        x1, y1, x2, y2 = self.bounds
        return x2 > x1 and y2 > y1

    def walk(self):
        yield self
        for child in self.children:
            yield from child.walk()

    def label(self):
        """Own text or description, else the first ones below (Compose puts them on children)."""
        for node in self.walk():
            if node.text or node.desc:
                return node.text or node.desc
        return self.rid.rsplit("/", 1)[-1]


def parse_ui(xml):
    root = ET.fromstring(xml)
    top = Node(ET.Element("node"), None)

    def build(element, parent):
        node = Node(element, parent)
        parent.children.append(node)
        for child in element:
            build(child, node)

    for child in root:
        build(child, top)
    return top


def find_all(tree, pattern, clickable=None):
    """Nodes whose whole text, description or resource id matches the regular expression (ignoring case)."""
    rx = re.compile(pattern, re.I | re.S)
    found = []
    for node in tree.walk():
        if not node.visible():
            continue
        if any(v and rx.fullmatch(v.strip()) for v in (node.text, node.desc, node.rid)):
            if clickable is None or node.clickable == clickable:
                found.append(node)
    return found


class Ui:
    def __init__(self, out):
        self.out = out
        self.shots = 0
        self.dismissed = []  # foreign windows this object closed, in order
        self.our_dialog = None  # called with the text of a crash or "not responding" box naming our app

    def interrupt(self, tree):
        """Closes a window that is not the app's and lies on top of it: Android's full-screen hint,
        a permission question, a crash or "not responding" box. True when something was tapped."""
        def first(*patterns):
            for pattern in patterns:
                found = find_all(tree, pattern)
                if found:
                    return found[-1]
            return None

        box = first(r".*(isn.t responding|keeps stopping|has stopped).*")
        if box:
            what = box.text
            self.shot("system_dialog")
            if re.search(r"vnlator|winlator", what, re.I) and self.our_dialog:
                self.our_dialog(what)
                button = first(r"Close app", r"Close", r"OK", r"Wait")
            else:
                button = first(r"Wait", r"Close app", r"Close", r"OK")
        elif first(r"Viewing full screen"):
            what, button = "full screen hint", first(r"Got it")
        elif any(n.package.endswith("permissioncontroller") for n in tree.walk()):
            button = first(r"Allow", r"While using the app", r"Only this time", r"Allow all.*")
            what = "permission question: " + " ".join(n.text for n in tree.walk() if n.text)[:120]
        else:
            return False
        if not button:
            return False
        self.dismissed.append(what)
        print("   closed: " + what, flush=True)
        self.tap_xy(*button.center, wait=1.5)
        return True

    def tree(self, tries=3):
        """The window tree of the screen, after closing whatever foreign window covered it."""
        for _ in range(4):
            tree = self.dump(tries)
            if not self.interrupt(tree):
                break
        return tree

    def dump(self, tries=3):
        for _ in range(tries):
            shell("rm -f /sdcard/uidump.xml", 20)
            shell("uiautomator dump /sdcard/uidump.xml", 30)
            code, xml = sh(["exec-out", "cat", "/sdcard/uidump.xml"], 30, binary=True)
            if code == 0 and xml.startswith(b"<?xml"):
                try:
                    return parse_ui(xml.decode("utf-8", "replace"))
                except ET.ParseError:
                    pass
            time.sleep(1)
        return Node(ET.Element("node"), None)

    def find(self, pattern, timeout=0, **kw):
        end = time.time() + timeout
        while True:
            found = find_all(self.tree(), pattern, **kw)
            if found:
                return found[0]
            if time.time() >= end:
                return None
            time.sleep(1)

    def texts(self, tree=None):
        tree = tree or self.tree()
        return [v for n in tree.walk() for v in (n.text, n.desc) if v]

    def tap_xy(self, x, y, wait=1.0):
        shell(f"input tap {x} {y}", 20)
        time.sleep(wait)

    def tap(self, pattern, timeout=10, wait=1.0, scroll=False, last=False, required=True):
        node = None
        end = time.time() + timeout
        swipes = 0
        while node is None:
            found = find_all(self.tree(), pattern)
            if found:
                node = found[-1] if last else found[0]
            elif scroll and swipes < 8:
                self.scroll_down()
                swipes += 1
                continue
            elif time.time() >= end:
                break
            else:
                time.sleep(1)
        if node is None:
            if required:
                raise StepError(f"not on screen: {pattern!r}")
            return False
        self.tap_xy(*node.center, wait=wait)
        return True

    def long_press(self, x, y, wait=1.0):
        shell(f"input swipe {x} {y} {x} {y} 900", 20)
        time.sleep(wait)

    def size(self):
        m = re.findall(r"(\d+)x(\d+)", shell("wm size", 20))
        w, h = (int(v) for v in m[-1]) if m else (1080, 2400)
        rotation = re.search(r"mCurrentRotation=ROTATION_(\d+)|mRotation=(\d)", shell("dumpsys window displays", 30))
        if rotation and (rotation.group(1) in ("90", "270") or rotation.group(2) in ("1", "3")):
            w, h = h, w
        return w, h

    def scroll_down(self):
        w, h = self.size()
        shell(f"input swipe {w // 2} {int(h * 0.75)} {w // 2} {int(h * 0.35)} 500", 20)
        time.sleep(0.8)

    def back(self, wait=1.0):
        shell("input keyevent 4", 20)
        time.sleep(wait)

    def shot(self, name):
        self.shots += 1
        safe = re.sub(r"[^A-Za-z0-9._-]+", "_", name)[:60]
        code, png = sh(["exec-out", "screencap", "-p"], 40, binary=True)
        if code == 0 and png:
            path = os.path.join(self.out, "shots", f"{self.shots:03d}_{safe}.png")
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as f:
                f.write(png)
            return path
        return None

    def foreground(self):
        out = shell("dumpsys activity activities | grep -E 'ResumedActivity' | head -3", 30)
        m = re.search(r" ([A-Za-z0-9_.]+)/([A-Za-z0-9_.$]+)", out)
        return (m.group(1), m.group(2)) if m else ("", "")


# ---------------------------------------------------------------- crashes

EXIT_REASONS = {2: "signaled", 3: "low memory", 4: "crash", 5: "native crash", 6: "ANR", 9: "excessive resource use"}
FATAL = {4, 5, 6}


def parse_exit_info(text):
    """ApplicationExitInfo records of `dumpsys activity exit-info <package>`."""
    records = []
    for block in re.split(r"ApplicationExitInfo #\d+:", text)[1:]:
        stamp = re.search(r"timestamp=(.*?) pid=(\d+)", block)
        process = re.search(r"process=(\S+) reason=(\d+)", block)
        if stamp and process:
            status = re.search(r"status=(-?\d+)", block)
            records.append({"time": stamp.group(1), "pid": int(stamp.group(2)), "process": process.group(1),
                            "reason": int(process.group(2)), "status": int(status.group(1)) if status else 0})
    return records


def scan_logcat(text):
    """Crash and ANR blocks of our package, and native crashes of other processes (the Wine side)."""
    ours, guest = [], []
    lines = text.splitlines()
    for i, line in enumerate(lines):
        if "FATAL EXCEPTION" in line and any(f"Process: {PKG}" in l for l in lines[i:i + 4]):
            ours.append("\n".join(lines[i:i + 40]))
        elif re.search(rf"\bANR in {re.escape(PKG)}\b", line):
            ours.append("\n".join(lines[i:i + 25]))
        else:
            m = re.search(r">>> (.+?) <<<", line)
            if m and "pid:" in line:
                block = "\n".join(lines[i:i + 30])
                (ours if m.group(1).split(":")[0] == PKG else guest).append(block)
    return ours, guest


class Watcher:
    def __init__(self, out):
        self.out = out
        self.logcat_path = os.path.join(out, "logcat.txt")
        self.offset = 0
        self.seen = set()
        self.process = None

    def start(self):
        sh(["logcat", "-G", "16M"], 30)
        sh(["logcat", "-c"], 30)
        self.process = subprocess.Popen([ADB, "logcat", "-v", "threadtime"],
                                        stdout=open(self.logcat_path, "wb"), stderr=subprocess.DEVNULL)

    def stop(self):
        if self.process:
            self.process.kill()

    def new_crashes(self):
        found = []
        try:
            with open(self.logcat_path, "rb") as f:
                f.seek(self.offset)
                data = f.read()
            # Keep the last lines for the next round: a crash block may still be being written.
            cut = data.rfind(b"\n") + 1
            self.offset += cut
            ours, guest = scan_logcat(data[:cut].decode("utf-8", "replace"))
            found += [("logcat", block) for block in ours]
            if guest:
                with open(os.path.join(self.out, "guest-native-crashes.txt"), "a") as f:
                    f.write("\n\n".join(guest) + "\n\n")
        except OSError:
            pass
        for r in parse_exit_info(shell(f"dumpsys activity exit-info {PKG}", 30)):
            key = (r["time"], r["pid"])
            if key in self.seen:
                continue
            self.seen.add(key)
            if r["reason"] in EXIT_REASONS:
                text = f"{EXIT_REASONS[r['reason']]}: process {r['process']} pid {r['pid']} status {r['status']} at {r['time']}"
                if r["reason"] in FATAL:
                    found.append(("exit-info", text))
                else:
                    with open(os.path.join(self.out, "other-exits.txt"), "a") as f:
                        f.write(text + "\n")
        return found


# ---------------------------------------------------------------- steps

class StepError(Exception):
    pass


class Skip(Exception):
    pass


class StepTimeout(BaseException):
    """Not an Exception: nothing inside a step may swallow it."""


def _alarm(signum, frame):
    raise StepTimeout()


class Report:
    def __init__(self, out, ui, watcher, deadline):
        self.out = out
        self.ui = ui
        self.watcher = watcher
        self.deadline = deadline
        self.steps = []
        self.crashes = []
        self.notes = []
        ui.our_dialog = lambda text: self.crashes.append(
            {"step": "system dialog", "source": "screen", "text": text})

    def left(self):
        return self.deadline - time.time()

    def note(self, text):
        print("   note:", text, flush=True)
        self.notes.append(text)
        self.write()

    def check_crashes(self, where):
        for source, text in self.watcher.new_crashes():
            self.crashes.append({"step": where, "source": source, "text": text})
            print(f"!! CRASH/ANR during {where} ({source}):\n{text[:1500]}", flush=True)

    def step(self, name, function, need=30, limit=180):
        if self.left() < need:
            self.steps.append({"name": name, "result": "SKIP", "detail": "out of time", "seconds": 0})
            self.write()
            return False
        print(f"== {name} (left {int(self.left())} s)", flush=True)
        start = time.time()
        limit = max(1, int(min(limit, self.left())))
        result, detail = "PASS", ""
        before = len(self.crashes)
        signal.signal(signal.SIGALRM, _alarm)
        try:
            signal.alarm(limit)
            detail = function() or ""
        except Skip as e:
            result, detail = "SKIP", str(e)
        except StepError as e:
            result, detail = "FAIL", str(e)
        except Exception:
            result, detail = "FAIL", "test script error: " + traceback.format_exc()
        except StepTimeout:
            result, detail = "FAIL", f"not done after {limit} s"
        finally:
            signal.alarm(0)
        self.check_crashes(name)
        if len(self.crashes) > before:
            result = "CRASH"
        if result in ("FAIL", "CRASH"):
            slug = re.sub(r"\W+", "_", name)
            self.ui.shot("fail_" + slug)
            with open(os.path.join(self.out, f"ui_{slug}.txt"), "w") as f:
                f.write("\n".join(self.ui.texts()))
        self.steps.append({"name": name, "result": result, "detail": detail, "seconds": int(time.time() - start)})
        print(f"   {result} {detail}", flush=True)
        self.write()
        return result == "PASS"

    def write(self):
        with open(os.path.join(self.out, "results.json"), "w") as f:
            json.dump({"steps": self.steps, "crashes": self.crashes, "notes": self.notes}, f, indent=1)
        lines = ["# Device test", "", f"App crashes/ANRs: {len(self.crashes)}", "",
                 "| step | result | s | detail |", "|---|---|---|---|"]
        for s in self.steps:
            detail = s["detail"].replace("\n", " ").replace("|", "/")[:400]
            lines.append(f"| {s['name']} | {s['result']} | {s['seconds']} | {detail} |")
        if self.notes:
            lines += ["", "## Notes", ""] + [f"- {n}" for n in self.notes]
        for c in self.crashes:
            lines += ["", f"## Crash during {c['step']} ({c['source']})", "```", c["text"][:6000], "```"]
        with open(os.path.join(self.out, "report.md"), "w") as f:
            f.write("\n".join(lines) + "\n")
