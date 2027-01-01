"""Host tests of the device test's own parts: python3 tools/devicetest/test_device.py"""
import json
import os
import sys
import tempfile
import time
import struct
import unittest
import zipfile
from types import SimpleNamespace
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import device  # noqa: E402
import fixtures  # noqa: E402
import smoke  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))


def fake_adb(directory):
    """Wrap fake_adb.py with the current interpreter so the test does not need /usr/bin/env (Termux)."""
    path = os.path.join(directory, "fake_adb")
    with open(path, "w") as f:
        f.write('#!/bin/sh\nexec "%s" "%s" "$@"\n' % (sys.executable, os.path.join(HERE, "fake_adb.py")))
    os.chmod(path, 0o755)
    return path

XML = ('<?xml version="1.0"?><hierarchy rotation="0"><node text="" bounds="[0,0][1080,2400]" clickable="false">'
       '<node text="" content-desc="" clickable="true" bounds="[10,20][110,220]"><node text="Continue" bounds="[20,30][90,60]"/>'
       '</node><node text="gone" bounds="[0,0][0,0]"/></node></hierarchy>')

EXIT = """  package: com.winlator.cmod
    ApplicationExitInfo #0:
      timestamp=2026-12-30 10:00:01.000 pid=4321 realUid=10190 packageUid=10190 definingUid=10190 user=0
      process=com.winlator.cmod reason=5 (CRASH NATIVE) subreason=0 (UNKNOWN) status=11
      importance=100 pss=0.00 rss=0.00 description=crash
    ApplicationExitInfo #1:
      timestamp=2026-12-30 09:00:00.000 pid=99 realUid=10190
      process=com.winlator.cmod:testwatch reason=10 (USER REQUESTED) subreason=0 status=0
"""

LOG = """12-30 10:00:00.000  1  1 E AndroidRuntime: FATAL EXCEPTION: main
12-30 10:00:00.001  1  1 E AndroidRuntime: Process: com.winlator.cmod, PID: 4321
12-30 10:00:00.002  1  1 E AndroidRuntime: java.lang.NullPointerException
12-30 10:00:01.000  2  2 F DEBUG   : pid: 77, tid: 77, name: wine  >>> wine <<<
12-30 10:00:02.000  2  2 F DEBUG   : pid: 88, tid: 90, name: x  >>> com.winlator.cmod <<<
"""


class DeviceTest(unittest.TestCase):
    def test_tree(self):
        tree = device.parse_ui(XML)
        node = device.find_all(tree, "continue")[0]
        self.assertEqual(node.center, (55, 45))
        self.assertEqual(node.parent.label(), "Continue")
        self.assertEqual(device.find_all(tree, "gone"), [])

    def test_exit_info(self):
        records = device.parse_exit_info(EXIT)
        self.assertEqual([(r["pid"], r["reason"]) for r in records], [(4321, 5), (99, 10)])

    def test_logcat(self):
        ours, guest = device.scan_logcat(LOG)
        self.assertEqual(len(ours), 2)
        self.assertEqual(len(guest), 1)

    def test_strings(self):
        self.assertEqual(device.unescape('"Container settings"'), "Container settings")
        self.assertEqual(device.unescape("Don\\'t"), "Don't")

    def test_zip(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "a.zip")
            fixtures.japanese_zip(path, b"MZ")
            with zipfile.ZipFile(path) as z:
                info = z.infolist()[0]
                self.assertFalse(info.flag_bits & 0x800)
                self.assertEqual(info.filename.encode("cp437").decode("cp932"), "テストゲーム/説明書.txt")

    def test_first_start_with_windows_of_android_on_top(self):
        with tempfile.TemporaryDirectory() as d, mock.patch.object(device, "ADB", fake_adb(d)), \
                mock.patch.dict(os.environ, FAKE_STATE=os.path.join(d, "state.json")), \
                mock.patch.object(device.time, "sleep"):
            args = SimpleNamespace(out=d, minutes=5, res=os.path.join(HERE, "..", "..", "app", "src", "main", "res"))
            test = smoke.Smoke(args)
            self.assertTrue(test.report.step("first start", test.onboarding, 30, 60), test.report.steps)
            with open(os.path.join(d, "state.json")) as f:
                state = json.load(f)
        self.assertEqual(state["page"], "main")
        self.assertEqual(test.ui.dismissed[0], "full screen hint")
        self.assertIn("isn't responding", test.ui.dismissed[1])
        self.assertIn("permission question", test.ui.dismissed[2])
        self.assertEqual(test.report.crashes, [])  # the launcher's box is not ours

    def test_our_not_responding_box_counts(self):
        tree = device.parse_ui('<?xml version="1.0"?><hierarchy><node text="VNlator isn\'t responding" '
                               'bounds="[0,0][9,9]"/><node text="Close app" bounds="[0,10][9,19]"/></hierarchy>')
        with tempfile.TemporaryDirectory() as d, mock.patch.object(device, "shell"), \
                mock.patch.object(device, "sh", return_value=(1, b"")):
            ui = device.Ui(d)
            seen = []
            ui.our_dialog = seen.append
            self.assertTrue(ui.interrupt(tree))
        self.assertEqual(len(seen), 1)

    def test_step_is_cut_off(self):
        with tempfile.TemporaryDirectory() as d:
            report = device.Report(d, SimpleNamespace(shot=lambda name: None, texts=lambda: []),
                                   SimpleNamespace(new_crashes=lambda: []), time.time() + 100)

            def hang():
                while True:
                    try:
                        time.sleep(5)
                    except Exception:  # a step's own error handling must not keep it alive
                        pass

            self.assertFalse(report.step("hang", hang, 0, 1))
            self.assertTrue(report.step("next", lambda: "ran", 0, 5))
        self.assertEqual(report.steps[0]["detail"], "not done after 1 s")


class Colours(unittest.TestCase):
    def test_shares_of_a_raw_capture(self):
        width, height = 40, 20
        blue, red = bytes((32, 64, 128, 255)), bytes((200, 60, 40, 255))
        pixels = blue * (width * height // 2) + red * (width * height // 2)
        raw = struct.pack("<IIII", width, height, 1, 0) + pixels
        self.assertEqual(device.colour_shares(raw, ((32, 64, 128), (200, 60, 40), (0, 0, 0)), step=1), [0.5, 0.5, 0.0])
        with self.assertRaises(ValueError):
            device.colour_shares(b"Error: no display", ((0, 0, 0),))


if __name__ == "__main__":
    unittest.main()
