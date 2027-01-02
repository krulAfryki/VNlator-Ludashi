#!/usr/bin/env python3
"""Host test for tools/agent/vnlog.py (game log triage digest). Stdlib only."""
import json
import os
import subprocess
import sys
import tempfile
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOL = os.path.join(ROOT, "tools", "agent", "vnlog.py")


def check(cond, msg):
    if not cond:
        print("FAIL:", msg)
        sys.exit(1)


def run(*args):
    return subprocess.run([sys.executable, TOOL] + list(args),
                          capture_output=True, text=True)


def make_main_log(path, build="#120", commit="abc1234", extra_err=""):
    lines = [
        "[vn] app=1.0 build=%s branch=experimental commit=%s patches=app build #45 "
        "device=TestDev soc=TestSoC android=14" % (build, commit),
        "[vndebug] device: TestDev soc=TestSoC android=14 sdk=34 abi=arm64-v8a",
        "[vndebug] memory: total=11800MB avail=5200MB cores=8",
        "[vndebug] x86 memory order: cheap=true",
        "[vndebug] panel: 2400x1080 120Hz",
        "[vndebug] settings: wine=wine-11.9 emulator=Box64 box64Preset=Performance (TSO) "
        "fexPreset=Intermediate dxwrapper=DXVK graphicsDriver=System screen=1280x720 "
        "cpus=fc/0 cpuTopology=1 vnMediaDebug=true",
        "[vndebug] env WINEDEBUG=err+all,warn+all,fixme+all,seh,msgbox",
        "[vndebug] env FEX_SMCCHECKS=full",
        "[vndebug] wowbox64 0.4.5-vn: app build #44",
        "[vndebug] patches: app build #45, 52/52 patched DLLs in place",
        "[vndebug] exe: /storage/game.exe size=123456",
        "[vndebug] exe pe: i386 PE32 subsystem=gui entryRva=0x1000",
        "[vndebug] exe sections: .text(v=100 r=200 e=6.0) .upx0(v=1 r=2 e=7.9)",
        "[vndebug] exe unusual section names: [.upx0] (packer/protection likely)",
        "[vndebug] engine: KiriKiri 2/Z (judged from the file names below)",
        "[vndebug] game dll winmm.dll 5000 no version info "
        "(replaces a Wine DLL: proxy or patch)",
        "[vndebug] fonts: 12 files, Windows Japanese fonts present",
        "[locale] Japanese program: using ja_JP.UTF-8",
        "[patches] app build #45: 52 files patched, 2 skipped",
        "[start] game engine: KiriKiri 2/Z",
        "[protect] none",
        "[patchdll] using the game folder's own [winmm]",
        "[vnsched] affinity set for pid 1234 mask=fc",
        "[vnperf] config: wine=wine-11.9 emulator=Box64 box64Preset=Performance (TSO) "
        "dxwrapper=DXVK graphicsDriver=System nativeX11=true memoryOrder=cheap",
        "[vnperf] started: CPU % below = share of ONE core (8 cores = 800%).",
        "[vnperf] t=3s total=45% (5.6% of all 8 cores) | game.exe 40% wineserver 5%",
        "[vnperf] threads: game.exe[12]/game.exe 93%; x 2%;",
        "[vnperf] t=6s total=10% (1.2% of all 8 cores) | game.exe 9% wineserver 1%",
        "[vnperf] t=9s total=7% (0.9% of all 8 cores) | wineserver 7%",
        "[vnperf] frames: D3D9 1280x720 pid=1234 60.0 fps;",
        "761.100:0020:0024:err:seh:dispatch_exception code=c0000005 "
        "(EXCEPTION_ACCESS_VIOLATION) flags=0 addr=00000000",
        "761.200:0020:0024:err:seh:dispatch_exception code=c0000005 "
        "(EXCEPTION_ACCESS_VIOLATION) flags=0 addr=7B5A8927",
        "761.300:0020:0024:err:module:import_dll Library mfc140u.dll not found",
        "761.301:0020:0024:warn:module:load_dll Failed to load module "
        'L"krmovie.dll"; status=c0000135',
        "761.302:0020:0024:err:quartz:FilterGraph2_RenderFile Failed to render "
        'L"D:\\\\Game\\\\op.mpg" hr=0x80004005',
        "761.303:0020:0024:trace:quartz:FilterGraph2_RenderFile "
        '(1/2)->(L"D:\\\\Game\\\\op.mpg", (null))',
        '0:00:00.123456789  1234 0x7f WARN default gst.c:1:f creating element "avdec_mpeg2video"',
        '761.304:0020:0024:trace:msgbox:MSGBOX_OnInit L"Cannot open data.xp3"',
        "[vnwin] message box: Cannot open data.xp3",
        "[vnwin] t=1.2s pid=1234 hwnd=0x1005a shown 1280x720 at 0,0 framed style=14cf0000",
        "[vnproc] start game.exe pid=1234",
        "[vnproc] no game window after 30s",
        "err:   DXVK: Failed to create Vulkan device",
        "[BOX64] Error: segfault at 0x1234",
        "[FEX] virtual_setup_exception stack overflow",
        "[hud] draw failed, HUD switched off",
        "[ddraw] possible DirectDraw failure: black picture",
        '761.305:0020:0024:warn:file:NtCreateFile L"\\\\??\\\\D:\\\\Game\\\\save.dat" '
        "not found (c0000034)",
        "[vnlog] size limit reached: the rest is kept as a rolling tail",
        "[vnlog] 50 lines dropped here; the last part of the session follows",
        "761.306:0020:0024:err:sync:wait_single WaitForSingleObject timed out",
        "[vnsummary] ended: the program exited, status 5 after 5s; game window seen=yes",
        "[vnsummary] log lines written=1000 suppressed=2000",
    ]
    if extra_err:
        lines.append(extra_err)
    with open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def main():
    with tempfile.TemporaryDirectory() as d:
        gamedir = os.path.join(d, "logs", "Test_Game")
        os.makedirs(gamedir)
        a = os.path.join(gamedir, "game_2027-01-01_10-00-00.txt")
        make_main_log(a)

        # --- default text digest -------------------------------------------------
        r = run(a)
        check(r.returncode == 0, "default run rc: %s %s" % (r.returncode, r.stderr))
        out = r.stdout
        for part in (
            "game_2027-01-01_10-00-00.txt",
            "[files] 0.00 MB", "timestamps 761.100 .. 761.306", "truncated: yes",
            "[vnlog] size limit reached", "log lines written=1000 suppressed=2000",
            "[header/config]", "header: app=1.0 build=#120", "commit=abc1234",
            "settings: emulator=Box64", "box64Preset=Performance (TSO)",
            "dxwrapper=DXVK", "i386 PE32", "unusual_sections", "packer/protection likely",
            "engine: KiriKiri 2/Z", "replaces Wine: winmm.dll",
            "env: WINEDEBUG=", "FEX_SMCCHECKS=full", "wowbox64 0.4.5-vn",
            "[locale] Japanese program", "[patchdll] using the game folder",
            "[windows/message boxes/processes]", "Cannot open data.xp3",
            '1x Cannot open data.xp3', "[vnwin] t=1.2s",
            "[vnproc] start game.exe pid=1234", "[vnproc] no game window after 30s",
            "[vnsummary] ended: the program exited, status 5",
            "[perf]", "samples: 3 t= lines, vnsched lines: 1",
            "game.exe: 2x, last=9%, max=40%", "expected process absent from last sample: game.exe",
            "busiest thread: game.exe[12]/game.exe 93%",
            "t=3s total=45% game.exe 40% wineserver 5%",
            "[errors] err=", "2x err:seh:dispatch_exception code=c0000005 "
            "(EXCEPTION_ACCESS_VIOLATION) flags=# addr=#  (line ",
            "err:module:import_dll Library mfc140u.dll not found",
            'warn:module:load_dll Failed to load module L"krmovie.dll"; status=c0000135',
            "[notable]", "crash/exceptions",
            "media/movies (DirectShow/MF/GStreamer)",
            'avdec_mpeg2video', 'FilterGraph2_RenderFile Failed to render',
            "emulator (Box64/FEX)", "[BOX64] Error: segfault at #",
            "graphics/render", "Failed to create Vulkan device",
            "fonts/locale", "[locale] Japanese program",
            "[ddraw] possible DirectDraw failure", "[hud] draw failed",
            "waits/hangs", "WaitForSingleObject timed out",
            "[tail] last", "761.306:0020:0024:err:sync:wait_single WaitForSingleObject timed out",
        ):
            check(part in out, "expected in output: %r" % part)
        # two different addresses merged into ONE template with count 2
        errors_part = out.split("[errors]", 1)[1].split("[notable]", 1)[0]
        check(errors_part.count("2x err:seh:dispatch_exception") == 1,
              "merged seh template count 2")
        errors_raw = out.split("[errors]", 1)[1].split("[notable]", 1)[0]
        check("00000000" not in errors_raw and "7B5A8927" not in errors_raw,
              "addresses normalised in error histogram")
        # perf lines never flood tail
        tail_part = out.split("[tail]", 1)[1]
        check("[vnperf]" not in tail_part, "perf lines not in tail")
        # bounded default output
        check(len(out.splitlines()) <= 200, "default output bounded: %d" % len(out.splitlines()))

        # --- JSON structure ------------------------------------------------------
        r = run("--json", "--top", "5", a)
        check(r.returncode == 0, "json rc")
        j = json.loads(r.stdout)
        check(len(j["files"]) == 1, "json one file")
        fj = j["files"][0]
        check(fj["lines"] == 53, "json line count %s" % fj["lines"])
        check(fj["first_ts"] == "761.100" and fj["last_ts"] == "761.306", "json timestamps")
        check(fj["truncated"] is True, "json truncated flag")
        check(fj["header"]["vn"]["build"] == "#120", "json header build")
        check(fj["header"]["settings"]["emulator"] == "Box64", "json settings emulator")
        check(fj["header"]["exe"]["pe"].startswith("i386 PE32"), "json exe pe")
        check(len(fj["windows"]["message_boxes"]) >= 1, "json message box")
        check(fj["perf"]["samples"] == 3, "json perf samples")
        check(fj["perf"]["processes"]["game.exe"]["max_cpu"] == 40, "json perf max cpu")
        top = fj["errors"]["top"]
        seh = [t for t in top if t["channel"] == "seh"]
        check(len(seh) == 1 and seh[0]["count"] == 2, "json merged seh template %s" % seh)
        check("addr=#" in seh[0]["template"] and "00000000" in seh[0]["example"],
              "json template normalised, example raw")
        check(any(t["function"] == "import_dll" and "mfc140u.dll" in t["template"] for t in top),
              "json import_dll top")
        gl = {g["group"]: g for g in fj["notable"]["groups"]}
        for g in ("crash", "emulator", "modules", "files", "media", "graphics", "fonts", "waits", "app"):
            check(g in gl, "json notable group %s missing" % g)
        check(gl["media"]["lines"] >= 3, "json media lines: %s" % gl["media"]["lines"])
        check(gl["crash"]["lines"] >= 3, "json crash lines: %s" % gl["crash"]["lines"])
        check(len(fj["tail"]) > 0 and any("WaitForSingleObject" in t for t in fj["tail"]),
              "json tail")

        # --- --sections and --tail/--top ----------------------------------------
        r = run("--sections", "header,errors", "--top", "1", a)
        check(r.returncode == 0, "sections rc")
        check("[header/config]" in r.stdout and "[errors]" in r.stdout, "selected sections present")
        check("[perf]" not in r.stdout and "[tail]" not in r.stdout and "[notable]" not in r.stdout,
              "unselected sections absent")
        check(r.stdout.count("err:seh:dispatch_exception") == 1, "--top 1 limits histogram")
        r = run("--sections", "tail", "--tail", "2", a)
        check(r.returncode == 0 and len(r.stdout.splitlines()) <= 6, "tail 2 bounded")
        r = run("--sections", "bogus", a)
        check(r.returncode != 0, "bad section rejected")

        # --- missing / binary / no input -----------------------------------------
        missing = os.path.join(d, "missing.txt")
        r = run(missing)
        check(r.returncode != 0 and "no such file" in r.stderr, "missing file reported")
        r = run(a, missing)
        check(r.returncode == 0 and "no such file" in r.stderr, "mixed valid+missing still works")
        binary = os.path.join(d, "binary.txt")
        with open(binary, "wb") as f:
            f.write(b"\x00\x01\x02\xff\xfe junk\x00" * 200)
        r = run(binary)
        check(r.returncode != 0 and "binary" in r.stderr, "binary file skipped")
        r = run(a, binary)
        check(r.returncode == 0 and "binary" in r.stderr, "mixed valid+binary works")
        r = run()
        check(r.returncode != 0, "no input fails")

        # --- huge single line ----------------------------------------------------
        huge = os.path.join(d, "huge.log")
        with open(huge, "w") as f:
            f.write("A" * 2_000_000 + "\n" + "last short line\n")
        t0 = time.time()
        r = run(huge)
        dt = time.time() - t0
        check(r.returncode == 0, "huge line rc")
        check("2 lines" in r.stdout and "last short line" in r.stdout, "huge line counted once, tail kept")
        check(dt < 3.0, "huge line fast: %.2fs" % dt)
        check(len(r.stdout.splitlines()) <= 200, "huge line output bounded")

        # --- directory scan + multiple files + cross-file summary ----------------
        b = os.path.join(gamedir, "game_2027-01-02_10-00-00.txt")
        make_main_log(b, build="#121", commit="def5678",
                      extra_err="761.400:0020:0024:err:ole:com_get_class_object class "
                                "{12345678-1234-1234-0102-030405060708} not registered")
        os.utime(a, (time.time() - 100, time.time() - 100))
        os.utime(b, (time.time(), time.time()))
        ignored = os.path.join(gamedir, "notes.bin")
        with open(ignored, "wb") as f:
            f.write(b"\x00\x01binary")
        r = run(gamedir)
        check(r.returncode == 0, "directory rc: %s" % r.stderr)
        out = r.stdout
        check(out.index("game_2027-01-01") < out.index("game_2027-01-02"), "dir sorted by mtime")
        check("notes.bin" not in out, "non log extension ignored in directory")
        check("== cross-file summary (2 files) ==" in out, "cross-file summary")
        check("build/header: differs" in out, "build differs")
        check("build=#120" in out and "build=#121" in out, "both builds listed")
        check("only in game_2027-01-02_10-00-00.txt" in out and "com_get_class_object" in out,
              "single-file error template")
        check(len(out.splitlines()) <= 200, "multi-file output bounded: %d" % len(out.splitlines()))
        # JSON multiple files
        r = run("--json", a, b)
        check(r.returncode == 0, "multi json rc")
        j = json.loads(r.stdout)
        check(len(j["files"]) == 2 and "builds" in j["summary"], "multi json summary")
        check("game_2027-01-02_10-00-00.txt" in j["summary"]["unique_error_templates"],
              "multi json unique errors")

        # --- light performance check (~5 MB) -------------------------------------
        big = os.path.join(d, "big.txt")
        block = []
        for i in range(60000):
            if i % 6 == 0:
                block.append("761.%03d:0020:0024:err:module:import_dll Library x%d.dll not found\n"
                             % (i % 1000, i % 30))
            elif i % 6 == 1:
                block.append("761.%03d:0020:0024:err:seh:dispatch_exception code=c0000005 "
                             "(EXCEPTION_ACCESS_VIOLATION) flags=0 addr=%08x\n"
                             % (i % 1000, (i * 7919) & 0xffffffff))
            elif i % 6 == 2:
                block.append('761.%03d:0020:0024:trace:reg:NtOpenKeyEx '
                             '(0x%08x,L"Software\\\\G\\\\Key%d",%d)\n'
                             % (i % 1000, (i * 13) & 0xffffffff, i % 500, i % 5))
            elif i % 6 == 3:
                block.append("761.%03d:0020:0024:fixme:quartz:RenderFile stub %d\n" % (i % 1000, i))
            elif i % 6 == 4:
                block.append('761.%03d:0020:0024:warn:module:load_dll Failed to load module '
                             'L"plugin%d.dll"; status=c0000135\n' % (i % 1000, i % 20))
            else:
                block.append("761.%03d:0020:0024:warn:file:NtCreateFile L\"\\\\??\\\\D:\\\\g\\\\f%d.dat\" "
                             "not found (c0000034)\n" % (i % 1000, i % 300))
        with open(big, "w") as f:
            f.write("[vn] app=1.0 build=#1 branch=experimental commit=abc1234 patches=x "
                    "device=Dev soc=SoC android=14\n")
            for k in range(0, len(block), 5000):
                f.write("".join(block[k:k + 5000]))
        size_mb = os.path.getsize(big) / (1024.0 * 1024.0)
        check(size_mb > 3.0, "synthetic big file %.2f MB" % size_mb)
        t0 = time.time()
        r = run(big)
        dt = time.time() - t0
        check(r.returncode == 0, "big file rc")
        check(dt < 3.0, "big synthetic %.2f MB took %.2fs" % (size_mb, dt))
        check("[errors]" in r.stdout and len(r.stdout.splitlines()) <= 200, "big output bounded")
        # no files left in repo by this test
        r = run("--help")
        check(r.returncode == 0 and "--sections" in r.stdout and "--json" in r.stdout, "help")
    print("ok")


if __name__ == "__main__":
    main()
