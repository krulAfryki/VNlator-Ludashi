"""Host tests of the device test's own parts: python3 tools/devicetest/test_device.py"""
import os
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import device  # noqa: E402
import fixtures  # noqa: E402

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


if __name__ == "__main__":
    unittest.main()
