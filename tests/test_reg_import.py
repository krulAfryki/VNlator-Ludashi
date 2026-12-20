#!/usr/bin/env python3
"""Host test for core/RegFileImport.java (merging .reg files into Wine's system.reg/user.reg). Needs javac."""
import os, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/java/com/winlator/cmod/core/RegFileImport.java")
MAIN = """import com.winlator.cmod.core.RegFileImport;
import java.io.File; import java.nio.file.*;
public class T { public static void main(String[] a) throws Exception {
  System.out.println(RegFileImport.importInto(Files.readAllBytes(Paths.get(a[0])), a[1].equals("32"), new File(a[2]), new File(a[3])));
}}"""
SYS = (";; All keys relative to REGISTRY\\\\Machine\n\n#arch=win64\n\n"
       "[Software\\\\Wow6432Node\\\\AGES\\\\game] 1\n#time=1\n\"Gone\"=\"1\"\n\"Keep\"=\"k\"\n")
USR = (";; All keys relative to REGISTRY\\\\User\\\\S-1-5-21-0-0-0-1000\n\n#arch=win64\n\n"
       "[Software\\\\Old] 1\n#time=1\n\"x\"=\"y\"\n\n[Software\\\\Old\\\\Child] 1\n#time=1\n\"x\"=\"y\"\n")
REG = ('Windows Registry Editor Version 5.00\r\n\r\n'
       '[HKEY_LOCAL_MACHINE\\SOFTWARE\\AGES\\game]\r\n"Dir"="D:\\\\Games\\\\"\r\n"Q"="a \\"b\\""\r\n"Ver"=dword:00000010\r\n'
       '"Exp"=hex(2):25,00,50,00,25,00,00,00\r\n"Gone"=-\r\n"Jp"="\u30e0"\r\n@="d"\r\n\r\n'
       '[HKEY_CURRENT_USER\\Software\\AGES]\r\n"F"=dword:00000001\r\n\r\n'
       '[-HKEY_CURRENT_USER\\Software\\Old]\r\n\r\n'
       '[HKEY_CURRENT_CONFIG\\X]\r\n"a"="b"\r\n')

def run(reg_bytes, view, system=SYS):
    with tempfile.TemporaryDirectory() as d:
        open(os.path.join(d, "T.java"), "w").write(MAIN)
        subprocess.check_call(["javac", "-d", d, SRC, os.path.join(d, "T.java")], stderr=subprocess.DEVNULL)
        open(os.path.join(d, "sys.reg"), "w").write(system)
        open(os.path.join(d, "usr.reg"), "w").write(USR)
        open(os.path.join(d, "t.reg"), "wb").write(reg_bytes)
        out = subprocess.check_output(["java", "-cp", d, "T", os.path.join(d, "t.reg"), view,
                                       os.path.join(d, "sys.reg"), os.path.join(d, "usr.reg")],
                                      stderr=subprocess.DEVNULL).decode()
        return out, open(os.path.join(d, "sys.reg")).read(), open(os.path.join(d, "usr.reg")).read(), os.path.exists(os.path.join(d, "sys.reg.vnreg.bak"))

def check(c, msg):
    if not c:
        print("FAIL:", msg); sys.exit(1)

utf16 = b"\xff\xfe" + REG.encode("utf-16le")
out, sys_reg, usr_reg, bak = run(utf16, "32")
check("[Software\\\\Wow6432Node\\\\AGES\\\\game]" in sys_reg, "32-bit view maps HKLM\\SOFTWARE to Wow6432Node")
check('"Dir"="D:\\\\Games\\\\"' in sys_reg and '"Q"="a \\"b\\""' in sys_reg, "string escapes")
check('"Ver"=dword:00000010' in sys_reg and '"Exp"=hex(2):25,00,50,00,25,00,00,00' in sys_reg, "dword/hex(2)")
check('"Jp"="\\x30e0"' in sys_reg and '@="d"' in sys_reg, "unicode escaped like wineserver, default value")
check('"Gone"' not in sys_reg and '"Keep"="k"' in sys_reg, "value delete keeps others")
check(sys_reg.count("[Software\\\\Wow6432Node\\\\AGES\\\\game]") == 1, "existing key reused")
check("[Software\\\\AGES] " in usr_reg and '"F"=dword:00000001' in usr_reg, "HKCU into user.reg")
check("Old" not in usr_reg, "[-key] removes the whole tree")
check("1 keys and 1 values deleted" in out and "HKEY_CURRENT_CONFIG" in out and bak, "summary, skipped hive, backup file")
out, sys_reg, *_ = run(utf16, "64")
check("[Software\\\\AGES\\\\game]" in sys_reg, "64-bit view keeps the key path")
out, sys_reg, *_ = run(b"REGEDIT4\r\n\r\n[HKEY_LOCAL_MACHINE\\SOFTWARE\\Wow6432Node\\AGES\\game]\r\n\"A\"=\"b\"\r\n", "32")
check("Wow6432Node\\\\Wow6432Node" not in sys_reg and '"A"="b"' in sys_reg, "file already naming Wow6432Node is not remapped")
print("ok")
