#!/usr/bin/env python3
"""Host test for core/RegPathFix.java (only game-folder paths of a .reg are moved). Needs javac."""
import os, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CORE = os.path.join(ROOT, "app/src/main/java/com/winlator/cmod/core")
MAIN = """import com.winlator.cmod.core.*; import java.io.File; import java.nio.file.*; import java.util.*;
public class T { public static void main(String[] a) throws Exception {
  byte[] reg = Files.readAllBytes(Paths.get(a[0])); String root = a[1];
  List<RegPathFix.Game> games = new ArrayList<>();
  for (int i = 2; i < a.length; i++) games.add(new RegPathFix.Game("D:\\\\" + a[i], new File(root + "/d", a[i].replace('\\\\', '/'))));
  RegPathFix.Plan p = RegPathFix.plan(RegFileImport.stringValues(reg), games, l -> l.equals("c") || l.equals("d") ? new File(root, l) : null);
  RegFileImport.importInto(reg, true, new File(root, "s.reg"), new File(root, "u.reg"), p::apply);
}}"""
fails = 0
work = tempfile.TemporaryDirectory()
open(os.path.join(work.name, "T.java"), "w").write(MAIN)
subprocess.check_call(["javac", "-encoding", "UTF-8", "-d", work.name, os.path.join(CORE, "RegFileImport.java"),
                       os.path.join(CORE, "RegPathFix.java"), os.path.join(work.name, "T.java")])

def case(title, values, expect, files, games=("VisualNovels\\Muv-Luv",)):
    """values: raw .reg data by name; expect: Wine file form of the data, None = as in the input."""
    global fails
    with tempfile.TemporaryDirectory() as d:
        for f in files:
            p = os.path.join(d, f)
            os.makedirs(p if f.endswith("/") else os.path.dirname(p), exist_ok=True)
            if not f.endswith("/"): open(p, "w").write("x")
        for h in "su": open(os.path.join(d, h + ".reg"), "w").write(";; x\n\n#arch=win64\n")
        body = "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\Software\\G]\r\n"
        body += "".join('"%d"=%s\r\n' % (i, v) for i, v in enumerate(values))
        reg = os.path.join(d, "t.reg"); open(reg, "wb").write(b"\xff\xfe" + body.encode("utf-16le"))
        subprocess.check_call(["java", "-cp", work.name, "T", reg, d, *games])
        lines = open(os.path.join(d, "u.reg")).read().replace("\\\n  ", "").splitlines()
        for i, v in enumerate(values):
            want = '"%d"=%s' % (i, expect[i] if expect[i] is not None else v)
            if want not in lines:
                fails += 1
                print("FAIL %s:\n  want %s\n  got  %s" % (title, want, [l for l in lines if l.startswith('"%d"' % i)]))

def q(s): return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'
def hexs(t, s): return "hex(%d):" % t + ",".join("%02x" % b for b in s.encode("utf-16le"))
G = "d/VisualNovels/Muv-Luv/"
GAME = [G + "muvluv16.rio", G + "Plugins/", G + "readme.txt", "c/windows/system32/a.dll"]
N = "D:\\VisualNovels\\Muv-Luv"

case("Muv-Luv ages.reg", [q("C:\\Muv-Luv"), q("C:\\Muv-Luv\\muvluv16.rio"), q("C:\\Muv-Luv\\muvluv16.rio.ici"), q("C:\\Muv-Luv\\"),
      q("C:\\Muv-Luv\\Vmreg\\"), q("muvluv16.rbt"), q("\\\\.\\DISPLAY1")],
     [q(N), q(N + "\\muvluv16.rio"), q(N + "\\muvluv16.rio.ici"), q(N + "\\"), q(N + "\\Vmreg\\"), None, None], GAME)
case("other paths stay", [q("C:\\Games\\ML\\MUVLUV16.RIO"), q("C:\\Windows\\System32\\a.dll"), q("C:\\Program Files (x86)\\Tool\\tool.exe"),
      q("C:\\Users\\bob\\Documents\\ML\\muvluv16.rio"), q("C:\\Games\\ML2\\x.dat"), q("C:\\Games"), q("E:\\")],
     [q(N + "\\MUVLUV16.RIO"), None, None, None, None, None, None], GAME)
case("commands, slashes, case, hex strings",
     [q("\"c:\\games\\ml\\muvluv16.rio\" \"%1\""), q("C:/Games/ML/muvluv16.rio"), hexs(2, "C:\\Games\\ML\\Plugins\0"),
      hexs(7, "C:\\Games\\ML\0C:\\Other\0\0"), "hex:43,00,3a,00", "dword:00000001"],
     [q("\"" + N + "\\muvluv16.rio\" \"%1\""), q(N + "/muvluv16.rio"), hexs(2, N + "\\Plugins\0"), hexs(7, N + "\0C:\\Other\0\0"), None, None], GAME)
case("name only", [q("C:\\Program Files\\age\\Muv Luv\\"), q("C:\\Program Files\\age")], [q(N + "\\"), None], GAME)
case("generic file is no evidence", [q("C:\\Program Files\\Other\\readme.txt")], [None], GAME)
case("valid old paths stay", [q("C:\\Muv-Luv\\muvluv16.rio"), q("C:\\Muv-Luv")], [None, None], GAME + ["c/Muv-Luv/muvluv16.rio"])
case("leftover folder from a failed start", [q("C:\\Muv-Luv\\muvluv16.rio"), q("C:\\Muv-Luv")], [q(N + "\\muvluv16.rio"), q(N)], GAME + ["c/Muv-Luv/Vmreg/"])
case("already right", [q(N), q(N + "\\muvluv16.rio")], [None, None], GAME)
case("picks the fitting game", [q("C:\\ML\\muvluv16.rio")], [q(N + "\\muvluv16.rio")], GAME + ["d/Kanon/kanon.exe"], ("Kanon", "VisualNovels\\Muv-Luv"))
case("ambiguous games", [q("C:\\ML\\game.exe")], [None], ["d/A/game.exe", "d/B/game.exe"], ("A", "B"))
case("no game", [q("C:\\Muv-Luv\\muvluv16.rio")], [None], GAME, ())
case("Japanese folder", [q("C:\\ゲーム\\君\\kimi.dat")], ['"D:\\\\\\x30b2\\x30fc\\x30e0\\\\kimi.dat"'], ["d/ゲーム/kimi.dat"], ("ゲーム",))
if fails: sys.exit(1)
print("ok")
