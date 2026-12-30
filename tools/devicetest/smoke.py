#!/usr/bin/env python3
"""Smoke test of the debug APK on a rooted Android emulator (or any rooted device given in $ADB).

usage: smoke.py --apk app.apk --programs DIR --out DIR [--res app/src/main/res] [--minutes 36]

Writes report.md, results.json, logcat.txt, shots/ and the app's own logs to --out.
Exit code: 1 when our package crashed or hung (ANR), 2 when a step failed, 0 otherwise."""
import argparse
import json
import os
import re
import sys
import time

import device
import fixtures
from device import PKG, Skip, StepError, q, sh, shell

SDCARD = "/sdcard/Download/VNTest"  # the file manager starts in Download
DATA = f"/data/data/{PKG}"
IMAGEFS = f"{DATA}/files/imagefs"
HOMES = f"{IMAGEFS}/home"
# The stand-in game of the X server tests (xclient.c) and the colours of its picture.
X_PROGRAM = f"{IMAGEFS}/usr/bin/vnxtest.exe"
X_SOCKET = f"{IMAGEFS}/usr/tmp/.X11-unix/X0"
X_BEAT = "/sdcard/Download/vntest-x.txt"
BLUE, RED, GREEN = (32, 64, 128), (200, 60, 40), (40, 200, 80)
PREFS = f"{DATA}/shared_prefs/{PKG}_preferences.xml"
# Never tapped by the screen crawler: destructive, long downloads, or leaving the app for good.
DENY = re.compile(r"reinstall|delete|remove|install|download|update|check for|reset|uninstall|clear|"
                  r"^(run|play)$|test suite|compatibility test|github|back$|up directory|exit|close", re.I)


class Smoke:
    def __init__(self, args):
        self.args = args
        self.out = args.out
        os.makedirs(self.out, exist_ok=True)
        self.ui = device.Ui(self.out)
        self.watcher = device.Watcher(self.out)
        self.report = device.Report(self.out, self.ui, self.watcher, time.time() + args.minutes * 60)
        self.strings = device.load_strings(args.res)
        self.wine_seen = False  # once a Wine process has been seen, later runs get their full time
        self.no_guest = None  # why Wine cannot run here, once that is known
        self.beat = "/sdcard/Download/vntest-win32.txt"  # where the running program reports

    # ------------------------------------------------------------ helpers

    def S(self, *names):
        """Regular expression for any of the app strings with these resource names."""
        values = []
        for name in names:
            if name in self.strings:
                values.append(re.sub(r"%\d\$[sd]", "\x00", self.strings[name]))
            else:
                self.report.note(f"string resource missing: {name}")
                values.append(name)
        return "(?:" + "|".join(re.escape(v).replace("\x00", ".*") for v in values) + ")"

    def pid(self):
        return shell(f"pidof {PKG}", 20).strip()

    def start_app(self, fresh=False):
        if fresh:
            shell(f"am force-stop {PKG}", 30)
            time.sleep(1)
        shell(f"am start -W -n {PKG}/.MainActivity", 90)
        time.sleep(3)

    def rotation(self, value):
        shell("settings put system accelerometer_rotation 0; "
              f"settings put system user_rotation {value}", 20)
        time.sleep(3)

    def nav(self, name):
        """Opens a main tab by the bottom bar (portrait), restarting the app if the bar is not there."""
        label = self.S(name)
        for attempt in range(3):
            tree = self.ui.tree()
            found = [n for n in device.find_all(tree, label) if n.center[1] > self.ui.size()[1] * 0.85]
            if found:
                self.ui.tap_xy(*found[-1].center, wait=2)
                return
            if attempt == 0:
                self.ui.back()
            else:
                self.start_app(fresh=True)
        raise StepError(f"bottom bar entry {name} not found: {self.ui.texts()[:30]}")

    def toast_free(self, seconds=2.5):
        time.sleep(seconds)

    def exists(self, path):
        return shell(f"[ -e {q(path)} ] && echo yes", 20).strip() == "yes"

    def read(self, path):
        return shell(f"cat {q(path)} 2>/dev/null", 30)

    def containers(self):
        out = {}
        for home in shell(f"ls -d {HOMES}/xuser-* 2>/dev/null", 20).split():
            try:
                out[home] = json.loads(self.read(home + "/.container"))
            except ValueError:
                out[home] = {}
        return out

    def set_prefs(self, values):
        """Writes booleans into the app's preferences while it is not running."""
        shell(f"am force-stop {PKG}", 30)
        xml = self.read(PREFS)
        if "</map>" not in xml:
            raise StepError("preferences file not readable")
        for key, value in values.items():
            xml = re.sub(rf'\s*<boolean name="{key}" value="\w+" />', "", xml)
            xml = xml.replace("</map>", f'    <boolean name="{key}" value="{str(value).lower()}" />\n</map>')
        local = os.path.join(self.out, "prefs.xml")
        with open(local, "w") as f:
            f.write(xml)
        sh(["push", local, "/data/local/tmp/prefs.xml"], 60)
        shell(f"cat /data/local/tmp/prefs.xml > {PREFS}", 30)

    # ------------------------------------------------------------ install and first start

    def device_info(self):
        info = shell("getprop ro.build.fingerprint; getprop ro.product.cpu.abilist; "
                     "getprop ro.dalvik.vm.native.bridge; getprop ro.enable.native.bridge.exec; "
                     "ls /proc/sys/fs/binfmt_misc; cat /proc/sys/fs/binfmt_misc/arm64_exe; "
                     "getconf PAGE_SIZE; df -h /data; wm size; wm density", 60)
        with open(os.path.join(self.out, "device.txt"), "w") as f:
            f.write(info)
        abis = shell("getprop ro.product.cpu.abilist", 20)
        if "arm64-v8a" not in abis:
            raise StepError("this image does not run arm64 apps: " + abis)
        return abis.strip()

    def install(self):
        start = time.time()
        code, out = sh(["install", "-r", self.args.apk], 900)
        if code != 0 or "Success" not in out:
            raise StepError(out[-600:])
        abi = re.search(r"primaryCpuAbi=(\S+)", shell(f"dumpsys package {PKG}", 60))
        return f"installed in {int(time.time() - start)} s, abi {abi.group(1) if abi else '?'}"

    def system_files(self):
        """(size in KB of the unpacked system files, whether the install has written its version mark)."""
        size = shell(f"du -sk {DATA}/files/imagefs 2>/dev/null", 30).split()
        done = bool(shell(f"find {DATA}/files/imagefs -maxdepth 3 -name .img_version 2>/dev/null", 30).strip())
        return int(size[0]) if size and size[0].isdigit() else 0, done

    def onboarding(self, stall=120, limit=8 * 60):
        """Walks whatever page is shown until the main screen: theme, components, runtime, permissions.
        The system files are unpacked meanwhile: it fails only when neither the screen nor their size
        moves for `stall` seconds."""
        self.start_app()
        start = moved = time.time()
        last, seen, state, installed = "", [], None, False
        while time.time() < start + limit and time.time() < moved + stall:
            tree = self.ui.tree()

            def has(pattern):
                return device.find_all(tree, pattern)

            def tap(nodes, wait=2.0):
                self.ui.tap_xy(*nodes[-1].center, wait=wait)

            if has(self.S("library")) and has(self.S("containers")):
                page = "main"
            elif has(r".*(all files|manage all files).*"):
                page = "all files access"
            elif has(r"Grant permissions"):
                page = "access"
            elif has(self.S("ui_choose_environment")) or has(self.S("ui_preparing_environment")):
                page = "runtime"
            elif has(self.S("ui_choose_your_theme")):
                page = "theme"
            elif has(self.S("ui_continue")) or has(self.S("_continue")):
                page = "components"
            else:
                page = "other"
            size, done = self.system_files()
            if done and not installed:
                installed = True
                self.report.note(f"system files installed {int(time.time() - start)} s after the first "
                                 f"start was begun, {size // 1024} MB")
            now = (page, tuple(self.ui.texts(tree)), size // 1024)
            if now != state:
                state, moved = now, time.time()
            if page != last:
                print(f"   onboarding page: {page}", flush=True)
                self.ui.shot("onboarding_" + page)
                self.report.check_crashes("onboarding " + page)
                last = page
                seen.append(page)
            if page == "main":
                return " > ".join(seen)
            if page == "all files access":
                switch = [n for n in tree.walk() if n.checkable and n.visible()]
                tap(switch if switch else has(r".*(all files|manage all files).*"))
                self.ui.back(2)
            elif page == "access":
                tap(has(r"Grant permissions"), 3)
            elif page in ("runtime", "theme", "components"):
                height = self.ui.size()[1]
                buttons = [n for n in has(self.S("_continue")) + has(self.S("ui_continue"))
                           if n.bounds[3] < height - 8 and n.bounds[3] - n.bounds[1] >= 30]
                if buttons:
                    tap(buttons, 4)
                else:
                    self.ui.scroll_down()  # the theme list is longer than the screen
                    time.sleep(2)
            else:
                if not self.pid():
                    self.start_app()
                time.sleep(5)
        why = "no progress" if time.time() >= moved + stall else "time is up"
        size, done = self.system_files()
        raise StepError(f"main screen not reached ({why}); pages: {seen}; system files {size // 1024} MB, "
                        f"complete: {done}; on screen: {self.ui.texts()[:30]}")

    def skip_onboarding(self):
        """After a failed first start: mark it done, let the main screen install what is missing."""
        self.set_prefs({"winz_onboarding_complete": True, "dark_mode": True})
        for permission in ("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "POST_NOTIFICATIONS"):
            shell(f"pm grant {PKG} android.permission.{permission}", 30)
        shell(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow", 20)
        self.start_app(fresh=True)
        end = time.time() + 240
        while time.time() < end and not self.system_files()[1]:
            time.sleep(10)
        if not self.system_files()[1]:
            raise StepError("system files still not installed")
        time.sleep(10)
        self.container_create()
        return "onboarding skipped, container created on the Containers tab"

    def first_container(self):
        containers = self.containers()
        if not containers:
            raise StepError("onboarding created no container")
        home = next(iter(containers))
        if not self.exists(home + "/.wine/drive_c/windows/system32"):
            raise StepError("container has no Windows folder: " + shell(f"ls -a {home} {home}/.wine", 20))
        return f"{len(containers)} container(s): " + ", ".join(c.get("name", "?") for c in containers.values())

    def permissions(self):
        grants = shell(f"dumpsys package {PKG} | grep -E 'STORAGE|NOTIFICATIONS'", 40)
        ops = shell(f"appops get {PKG} MANAGE_EXTERNAL_STORAGE", 20).strip()
        for permission in ("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "POST_NOTIFICATIONS"):
            shell(f"pm grant {PKG} android.permission.{permission}", 30)
        shell(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow", 20)
        missing = [l.strip() for l in grants.splitlines() if "granted=false" in l]
        if missing or "allow" not in ops:
            self.report.note(f"after onboarding, before the test granted them itself: {missing} {ops}")
        return ops

    # ------------------------------------------------------------ containers

    def open_containers(self):
        self.start_app(fresh=True)
        self.nav("containers")
        self.ui.shot("containers")

    def container_create(self):
        self.open_containers()
        before = len(self.containers())
        self.ui.tap(self.S("add", "ui_add_container"))
        self.ui.shot("container_new")
        self.ui.tap(self.S("ui_create_container"), timeout=30, wait=3)
        end = time.time() + 240
        while time.time() < end and len(self.containers()) <= before:
            time.sleep(5)
        time.sleep(5)
        self.ui.shot("container_created")
        if len(self.containers()) <= before:
            raise StepError("no new container folder after 240 s")
        return f"{before} -> {len(self.containers())}"

    def container_duplicate(self):
        self.open_containers()
        before = len(self.containers())
        self.ui.tap(self.S("duplicate"), wait=3)
        end = time.time() + 300
        while time.time() < end and len(self.containers()) <= before:
            time.sleep(5)
        time.sleep(8)
        self.ui.shot("container_duplicated")
        if len(self.containers()) <= before:
            raise StepError("no copy after 300 s")
        return f"{before} -> {len(self.containers())}"

    def container_edit(self):
        self.open_containers()
        names = [c.get("name", "") for c in self.containers().values()]
        self.ui.tap(self.S("edit"), wait=4)
        self.ui.shot("container_editor")
        tree = self.ui.tree()
        field = next((n for n in tree.walk() if n.text in names and "EditText" in n.cls), None)
        if field is None:
            raise StepError(f"name field not found, on screen: {self.ui.texts(tree)[:40]}")
        self.ui.tap_xy(*field.center)
        shell("input keyevent 123; for i in $(seq 1 30); do input keyevent 67; done; input text EditedBox", 60)
        time.sleep(1)
        self.ui.shot("container_editor_renamed")
        self.ui.back(1)  # keyboard
        self.ui.back(3)  # editor
        if self.ui.find(self.S("save"), timeout=2):
            self.ui.tap(self.S("save"), wait=3)
        names = [c.get("name", "") for c in self.containers().values()]
        if "EditedBox" not in names:
            raise StepError(f"name was not saved: {names}")
        return ", ".join(names)

    def container_remove(self):
        self.open_containers()
        before = len(self.containers())
        if before < 2:
            raise Skip("only one container")
        self.ui.tap(self.S("remove"), last=True, wait=2)
        self.ui.shot("container_remove_question")
        self.ui.tap(self.S("remove"), last=True, wait=3)
        end = time.time() + 120
        while time.time() < end and len(self.containers()) >= before:
            time.sleep(3)
        if len(self.containers()) >= before:
            raise StepError("container still there")
        return f"{before} -> {len(self.containers())}"

    # ------------------------------------------------------------ file manager

    def push_fixtures(self):
        local = os.path.join(self.out, "..", "fixtures")
        fixtures.build(local, self.args.programs)
        shell(f"rm -rf {SDCARD} /sdcard/Download/vntest-*.txt", 30)
        code, out = sh(["push", local, SDCARD], 300)
        if code != 0:
            raise StepError(out)
        return shell(f"ls -R {SDCARD} | head -40", 30).replace("\n", " ")

    def open_file_manager(self, *folders):
        self.start_app(fresh=True)
        self.nav("library")
        # The toolbar's "Open File Manager" (and the empty library's "Add games") open a sheet first.
        if not self.ui.tap(self.S("ui_open_file_manager"), timeout=5, wait=2, required=False):
            self.ui.tap(self.S("ui_add_games"), wait=2)
        self.ui.tap("File Manager", last=True, wait=2)
        for folder in folders:
            self.ui.tap(re.escape(folder), scroll=True, wait=2)

    def open_menu(self, name):
        node = self.ui.find(re.escape(name), timeout=5)
        if node is None:
            self.ui.scroll_down()
            node = self.ui.find(re.escape(name), timeout=3)
        if node is None:
            raise StepError(f"file {name} not listed: {self.ui.texts()[:40]}")
        self.ui.long_press(*node.center)

    def file_action(self, name, action):
        self.open_menu(name)
        self.ui.tap(self.S(action), wait=1.5)

    def paste(self, answer=None):
        self.ui.tap(self.S("ui_paste"), wait=2)
        if answer:
            self.ui.shot("paste_conflict")
            self.ui.tap(answer, wait=2)
        self.toast_free()

    def go_up(self):
        self.ui.tap(self.S("ui_up_directory"), wait=1.5)

    def files_copy_move_replace(self):
        work = f"{SDCARD}/work"
        self.open_file_manager("VNTest", "work", "src")
        self.ui.shot("file_manager_src")
        self.file_action("copy_me.txt", "ui_copy")
        self.go_up()
        self.ui.tap("dst", wait=2)
        self.paste()
        if self.read(f"{work}/dst/copy_me.txt") != "copy" or self.read(f"{work}/src/copy_me.txt") != "copy":
            raise StepError("copy: " + shell(f"ls -lR {work}", 20))
        self.go_up()
        self.ui.tap("src", wait=2)
        self.file_action("move_me.txt", "ui_cut_move")
        self.go_up()
        self.ui.tap("dst", wait=2)
        self.paste()
        if self.read(f"{work}/dst/move_me.txt") != "move" or self.exists(f"{work}/src/move_me.txt"):
            raise StepError("move: " + shell(f"ls -lR {work}", 20))
        self.go_up()
        self.ui.tap("src", wait=2)
        self.file_action("replace_me.txt", "ui_copy")
        self.go_up()
        self.ui.tap("dst", wait=2)
        self.paste(answer="Replace")
        if self.read(f"{work}/dst/replace_me.txt") != "new content":
            raise StepError("replace: dst holds " + self.read(f"{work}/dst/replace_me.txt"))
        return "copy, move, replace ok"

    def files_rename_delete(self):
        src = f"{SDCARD}/work/src"
        self.open_file_manager("VNTest", "work", "src")
        self.file_action("rename_me.txt", "ui_rename")
        self.ui.shot("rename_prompt")
        field = [n for n in self.ui.tree().walk() if "EditText" in n.cls and n.visible()]
        if not field:
            raise StepError("the rename box has no text field: " + str(self.ui.texts()[:20]))
        self.ui.tap_xy(*field[0].center, wait=1)
        shell("input keyevent 123; for i in $(seq 1 30); do input keyevent 67; done; input text renamed.txt", 60)
        self.ui.tap("OK", wait=2)
        if self.read(f"{src}/renamed.txt") != "rename":
            raise StepError("rename: " + shell(f"ls {src}", 20))
        self.toast_free()
        self.file_action("delete_me.txt", "ui_delete")
        self.ui.shot("delete_question")
        self.ui.tap(self.S("ui_delete"), last=True, wait=2)
        if self.exists(f"{src}/delete_me.txt"):
            raise StepError("delete: file still there")
        self.toast_free()
        self.file_action("inner", "ui_delete")
        self.ui.tap(self.S("ui_delete"), last=True, wait=3)
        if self.exists(f"{src}/inner"):
            raise StepError("delete: folder still there")
        return "rename, delete ok"

    def files_links(self):
        """Links exist only in the app's own storage (Drive C:). Deleting, copying over and moving a
        folder with a link must never touch what the link points to."""
        home = next(iter(self.containers()), None)
        if not home:
            raise Skip("no container")
        drive_c = home + "/.wine/drive_c"
        owner = shell(f"stat -c %U:%G {q(home)}", 20).strip()
        sentinel = f"{drive_c}/aaa_precious"
        shell(f"rm -rf {q(drive_c)}/aaa_*; mkdir -p {sentinel} {drive_c}/aaa_folder {drive_c}/aaa_copy_of; "
              f"echo keep > {sentinel}/keep.txt; ln -s {sentinel} {drive_c}/aaa_folder/link; "
              f"echo x > {drive_c}/aaa_folder/x.txt; chown -h -R {owner} {drive_c}/aaa_*; "
              f"chcon -h -R \"$(stat -c %C {q(drive_c)})\" {drive_c}/aaa_*; ls -laZ {drive_c}/aaa_folder", 60)
        self.open_file_manager()
        self.ui.tap(r"Drive [CD]:", wait=2)
        self.ui.shot("drive_sheet")
        self.ui.tap(r"Drive C:", last=True, wait=2)
        if self.ui.find(r"Select Container.*", timeout=2):
            self.ui.tap(re.escape(self.containers()[home].get("name", "")), wait=2)
        self.ui.shot("drive_c")

        def intact(what):
            if self.read(f"{sentinel}/keep.txt").strip() != "keep":
                raise StepError(f"{what} destroyed the link's target")

        self.file_action("aaa_folder", "ui_copy")
        self.ui.tap("aaa_copy_of", wait=2)
        self.paste()
        intact("copy")
        if not self.exists(f"{drive_c}/aaa_copy_of/aaa_folder/x.txt"):
            raise StepError("the folder with a link was not copied: " + shell(f"ls -lR {q(drive_c)}/aaa_copy_of", 20))
        link = shell(f"ls -l {drive_c}/aaa_copy_of/aaa_folder", 20)
        self.go_up()
        self.file_action("aaa_folder", "ui_delete")
        self.ui.tap(self.S("ui_delete"), last=True, wait=3)
        intact("delete")
        if self.exists(f"{drive_c}/aaa_folder"):
            raise StepError("folder with a link was not deleted")
        self.toast_free()
        self.file_action("aaa_copy_of", "ui_delete")
        self.ui.tap(self.S("ui_delete"), last=True, wait=3)
        intact("delete of the copy")
        shell(f"rm -rf {q(drive_c)}/aaa_*", 30)
        return "copied link listed as: " + " ".join(link.split())

    def files_japanese_zip(self):
        src = f"{SDCARD}/work/src"
        self.open_file_manager("VNTest", "work", "src")
        self.file_action("nihongo.zip", "vnlib_extract_japanese")
        self.ui.shot("zip_preview")
        self.ui.tap(self.S("vnlib_extract"), last=True, wait=2)
        time.sleep(6)
        self.ui.shot("zip_extracted")
        listing = shell(f"find {src}", 30)
        if fixtures.JP_DIR not in listing or fixtures.JP_TEXT not in listing or "ゲーム.exe" not in listing:
            raise StepError("names not decoded: " + listing)
        if self.ui.find(self.S("cancel"), timeout=2):
            self.ui.tap(self.S("cancel"), last=True, wait=1)
        return "cp932 names decoded"

    # ------------------------------------------------------------ games

    def add_game(self, folder):
        self.open_file_manager("VNTest", folder)
        self.open_menu(folder + ".exe")
        self.ui.tap(self.S("ui_add_this_game"), wait=3)
        if self.ui.find(r"Select Container", timeout=2):
            self.ui.tap(".*", required=False)
        self.ui.shot("add_game_" + folder)
        if self.ui.find(self.S("vnfind_not_now"), timeout=20):
            self.ui.tap(self.S("vnfind_not_now"), wait=2)
        time.sleep(2)

    def add_games(self):
        shell("cmd connectivity airplane-mode enable", 30)
        try:
            for folder in ("vntest32", "vntest64", "vntestd3d"):
                self.add_game(folder)
        finally:
            shell("cmd connectivity airplane-mode disable", 30)
        desktops = shell(f"find {HOMES}/ -name '*.desktop' -path '*vntest*'", 30).split()
        if len(desktops) < 3:
            raise StepError(f"shortcuts found: {desktops}")
        return f"{len(desktops)} shortcuts, added while offline"

    def processes(self):
        out = shell("ps -A -o PID,PPID,USER,RSS,TIME,NAME,ARGS", 30)
        return [l for l in out.splitlines() if re.search(r"wine|\.exe|box64|FEX|pulseaudio|vnlator|winlator", l, re.I)]

    def watch_session(self, tag, seconds, heartbeat=None, goal=r"tick 50"):
        """Watches a running container: processes, screenshots, the test program's file."""
        end = time.time() + min(seconds, self.report.left() - 120)
        log = os.path.join(self.out, f"session_{tag}.txt")
        beat, names, n, up, gone = "", set(), 0, 0, 0
        while time.time() < end:
            time.sleep(10)
            procs = self.processes()
            names |= {m.group(0) for p in procs for m in [re.search(r"[\w.-]+\.exe|wineserver|wineboot", p)] if m}
            beat = self.read(heartbeat).strip() if heartbeat else ""
            with open(log, "a") as f:
                f.write(f"--- t={int(time.time())}\n" + "\n".join(procs) + "\n" + beat + "\n")
            if n % 3 == 0:
                self.ui.shot(f"run_{tag}")
            n += 1
            self.report.check_crashes("run " + tag)
            if heartbeat and re.search(goal, beat):
                break
            # The session closed and nothing of a guest was ever seen: there is nothing to wait for.
            gone = gone + 1 if "XServerDisplayActivity" not in self.ui.foreground()[1] else 0
            if not self.pid() or (gone >= 2 and not names):
                break
            if names & {"wineserver", "explorer.exe", "winhandler.exe"}:
                self.wine_seen = True
            # A bare desktop has no file to wait for: watch it for another minute once Explorer is there.
            up += "explorer.exe" in names
            if not heartbeat and up >= 6:
                break
        self.ui.shot(f"run_{tag}_end")
        return beat, names

    def play(self, name):
        self.start_app(fresh=True)
        self.nav("library")
        self.ui.shot("library")
        node = self.ui.find(re.escape(name), timeout=10)
        if node is None:
            raise StepError(f"{name} not in the library: {self.ui.texts()[:40]}")
        plays = device.find_all(self.ui.tree(), self.S("play"))
        if plays:
            # The play button of the card that shows this name.
            best = min(plays, key=lambda p: abs(p.center[1] - node.center[1]) + abs(p.center[0] - node.center[0]))
            self.ui.tap_xy(*best.center, wait=3)
        else:
            self.ui.tap_xy(*node.center, wait=2)
            self.ui.tap(self.S("play"), wait=3)

    def run_test_program(self, folder, kind, seconds):
        if self.no_guest:
            raise Skip(self.no_guest)
        heartbeat = f"/sdcard/Download/vntest-{kind}.txt"
        shell(f"rm -f {heartbeat}", 20)
        self.play(folder)
        beat, names = self.watch_session(folder, seconds if self.wine_seen else 70, heartbeat)
        if not beat:
            raise StepError(f"the program never ran; guest processes seen: {sorted(names) or 'none'}, "
                            f"screen: {self.ui.foreground()}")
        if "tick" not in beat:
            raise StepError("the program started but did not get to tick 25: " + beat)
        return beat.replace("\n", "; ") + f" | processes: {sorted(names)}"

    def input_to_game(self):
        heartbeat = "/sdcard/Download/vntest-win32.txt"
        if not self.read(heartbeat):
            raise Skip("test program is not running")
        w, h = self.ui.size()
        self.ui.tap_xy(w // 2, h // 2, wait=1)
        self.ui.tap_xy(w // 2, h // 2, wait=1)
        shell("input text ab", 20)
        time.sleep(5)
        beat = self.read(heartbeat)
        self.ui.shot("after_input")
        if "click" not in beat:
            raise StepError("a tap did not reach the program: " + beat)
        if "char 97" not in beat:
            raise StepError("keys did not reach the program: " + beat)
        return "tap and keys arrive"

    def open_sidebar(self):
        if not self.ui.find(self.S("ui_exit"), timeout=1):
            self.ui.back(2)
        if not self.ui.find(self.S("ui_exit"), timeout=8):
            self.ui.shot("no_sidebar")
            raise StepError("Back did not open the sidebar")

    def close_sidebar(self):
        """An open sidebar darkens the picture, and a step before may have left it open."""
        if self.ui.find(self.S("ui_exit"), timeout=1):
            self.ui.back(2)

    def in_session(self):
        if "XServerDisplayActivity" not in self.ui.foreground()[1]:
            raise Skip("no session on screen")

    def sidebar_panels(self):
        self.in_session()
        self.open_sidebar()
        done = []
        for name in ("ui_rendering", "ui_screen", "ui_input", "ui_task_manager", "ui_disc_drive", "ui_hud"):
            if self.report.left() < 180:
                break
            self.open_sidebar()
            if self.ui.tap(self.S(name), timeout=3, wait=2, required=False):
                self.ui.shot("sidebar_" + name)
                done.append(name)
            self.report.check_crashes("sidebar " + name)
        if len(done) < 4:
            raise StepError(f"panels found: {done}")
        return ", ".join(done)

    def sidebar_hud(self):
        """Every switch and choice of the HUD panel, on and off."""
        self.in_session()
        self.open_sidebar()
        self.ui.tap(self.S("ui_hud"), wait=2)
        tried = []
        for tab in (None, "hud_tab_values"):
            if tab:
                self.open_sidebar()
                if not self.ui.tap(self.S(tab), timeout=3, required=False):
                    break
            tree = self.ui.tree()
            rail = max((n.bounds[2] for n in device.find_all(tree, self.S("ui_exit"))), default=0)
            targets = [(n.label(), n.center, n.checkable) for n in tree.walk()
                       if (n.clickable or n.checkable) and n.visible() and n.center[0] > rail + 20]
            for label, center, checkable in targets[:14]:
                if self.report.left() < 180 or DENY.search(label):
                    continue
                self.ui.tap_xy(*center, wait=1.5)
                self.ui.shot("hud_" + label)
                if checkable:
                    self.ui.tap_xy(*center, wait=1)
                tried.append(label)
                self.report.check_crashes("hud " + label)
        if not tried:
            raise StepError("nothing to switch in the HUD panel")
        return ", ".join(tried)

    def pause_resume(self):
        self.in_session()
        heartbeat = self.beat
        self.open_sidebar()
        self.ui.tap(self.S("ui_pause"), wait=2)
        self.ui.shot("paused")
        a = self.read(heartbeat)
        time.sleep(15)
        b = self.read(heartbeat)
        self.open_sidebar()
        self.ui.tap(self.S("ui_resume"), wait=2)
        self.close_sidebar()
        time.sleep(15)
        c = self.read(heartbeat)
        if a != b:
            raise StepError("the program kept running while paused")
        if c == b:
            raise StepError("the program did not continue after resume")
        return "paused and resumed"

    def background(self):
        self.in_session()
        shell("input keyevent 3", 20)
        time.sleep(8)
        self.start_app()
        time.sleep(5)
        self.ui.shot("back_from_home")
        now = self.ui.foreground()
        if not self.pid():
            raise StepError("the app is gone after Home")
        shell(f"am start -n {PKG}/.XServerDisplayActivity", 30)
        time.sleep(5)
        self.ui.shot("back_to_game")
        return f"launcher shows {now[1]}"

    def exit_session(self):
        if "XServerDisplayActivity" not in self.ui.foreground()[1]:
            raise Skip("no session on screen")
        self.open_sidebar()
        self.ui.tap(self.S("ui_exit"), wait=2)
        self.ui.shot("exit_question")
        self.ui.tap(self.S("ui_exit"), last=True, wait=3)
        end = time.time() + 60
        while time.time() < end:
            if "XServerDisplayActivity" not in self.ui.foreground()[1]:
                break
            time.sleep(3)
        time.sleep(8)
        left = [p for p in self.processes() if re.search(r"wineserver|\.exe", p)]
        self.ui.shot("after_exit")
        if "XServerDisplayActivity" in self.ui.foreground()[1]:
            raise StepError("the session did not close")
        if left:
            raise StepError("processes left after exit: " + " / ".join(left)[:600])
        return "closed, no guest process left"

    def stop_session(self):
        shell(f"am force-stop {PKG}", 30)
        time.sleep(3)

    def desktop(self):
        self.open_containers()
        self.ui.tap(self.S("run"), wait=5)
        beat, names = self.watch_session("desktop", 240, None)
        refused = self.translator_refusal()
        if refused and not names & {"wineserver", "explorer.exe"}:
            self.no_guest = "Wine cannot start in this emulator, not the app's fault: " + refused
            raise Skip(self.no_guest)
        if "XServerDisplayActivity" not in self.ui.foreground()[1]:
            raise StepError(f"session closed by itself; processes seen: {sorted(names)}")
        if not any(n.endswith(".exe") or n == "wineserver" for n in names):
            raise StepError("no Wine process appeared")
        return f"processes: {sorted(names)}"

    def translator_refusal(self):
        """The arm64 translator is started through binfmt_misc, inherits the guest's LD_PRELOAD of arm64
        libraries and its own x86_64 loader refuses them. A phone has no translator."""
        lines = shell("logcat -d | grep -E 'CANNOT LINK EXECUTABLE.*ndk_translation' | tail -1", 60).strip()
        return lines[lines.find("CANNOT"):][:300] if "CANNOT" in lines else ""

    def why_it_ended(self):
        """After a session that ended at once the app has to say something."""
        if not self.no_guest:
            raise Skip("the desktop did not end at once")
        self.start_app()
        wanted = "|".join(self.S(n) for n in ("vn_session_ended_title",))
        node = self.ui.find(wanted, timeout=20)
        texts = self.ui.texts()
        self.ui.shot("why_it_ended")
        if node is None:
            raise StepError(f"nothing was said about the session that died: {texts[:20]}")
        said = " | ".join(t for t in texts if "started" in t or "closed" in t)
        self.ui.tap(self.S("ok"), timeout=3, required=False)
        return said[:300]

    def container_env(self, add=None, remove=()):
        """Changes environment variables of the first container, as the user can in its settings."""
        home = next(iter(self.containers()), None)
        if not home:
            raise Skip("no container")
        shell(f"am force-stop {PKG}", 30)
        data = self.containers()[home]
        env = dict(v.split("=", 1) for v in data.get("envVars", "").split() if "=" in v)
        for name in remove:
            env.pop(name, None)
        env.update(add or {})
        data["envVars"] = " ".join(f"{k}={v}" for k, v in env.items())
        local = os.path.join(self.out, "container.json")
        with open(local, "w") as f:
            json.dump(data, f)
        sh(["push", local, "/data/local/tmp/vn-container.json"], 60)
        # Written over the old file, which keeps its owner and label.
        shell(f"cat /data/local/tmp/vn-container.json > {q(home + '/.container')}", 30)
        os.remove(local)

    def wine_without_preload(self):
        """Is Wine itself able to run under the translator? Without the two preloaded helper libraries,
        which only the translator cannot take."""
        if not self.no_guest:
            raise Skip("Wine started with them")
        wine = f"{IMAGEFS}/opt/wine-11.9-arm64ec/bin/wine"
        # The translator's x86_64 loader reads LD_LIBRARY_PATH too: the system's folder has to come first.
        libraries = f"/system/lib64:{IMAGEFS}/usr/lib"
        direct = shell(f"cd {IMAGEFS} && LD_LIBRARY_PATH={libraries} {wine} --version 2>&1 | tail -3", 90).strip()
        if not re.search(r"^wine-\d", direct, re.M):
            raise Skip(f"Wine does not run under the translator: {direct[:400]}")
        self.container_env(add={"LD_PRELOAD": "", "LD_LIBRARY_PATH": libraries})
        shell("logcat -c", 30)
        self.open_containers()
        self.ui.tap(self.S("run"), wait=5)
        beat, names = self.watch_session("desktop_no_preload", 150, None)
        if names & {"wineserver", "explorer.exe"}:
            self.no_guest = None
            self.report.note("Wine runs under the translator only with LD_PRELOAD cleared: no System V shared "
                             "memory and no controller input, and nothing here says anything about speed")
            return f"Wine runs: {sorted(names)}; wine --version: {direct}"
        lines = shell("logcat -d | grep -E 'CANNOT|berberis|ndk_translation|Fatal signal' | tail -3", 60).strip()
        self.container_env(remove=("LD_PRELOAD", "LD_LIBRARY_PATH"))
        raise Skip(f"Wine answers --version under the translator but no session: {direct[:100]}; {lines[:400]}")

    # ------------------------------------------------------------ X server without Wine

    def x_colours(self, name):
        self.ui.shot(name)
        code, raw = sh(["exec-out", "screencap"], 60, binary=True)
        if code != 0:
            raise StepError("screencap failed")
        return device.colour_shares(raw, (BLUE, RED, GREEN))

    def x_picture(self, name, what):
        """The still picture of the stand-in game is on the screen: mostly blue, the box red or green."""
        blue, red, green = self.x_colours(name)
        if blue < 0.15 or red + green < 0.015:
            raise StepError(f"{what}: the picture is not there (blue {blue:.0%}, red {red:.1%}, green {green:.1%})")
        return f"blue {blue:.0%}, box {red + green:.1%}"

    def x_start(self):
        program = os.path.join(self.args.programs, "vnxtest.exe")
        if not os.path.exists(program):
            raise Skip("vnxtest.exe was not built (no Android NDK)")
        sh(["push", program, "/data/local/tmp/vnxtest.exe"], 120)
        owner = shell(f"stat -c %U:%G {IMAGEFS}/usr/bin", 20).strip()
        shell(f"cp /data/local/tmp/vnxtest.exe {X_PROGRAM}; chown {owner} {X_PROGRAM}; chmod 755 {X_PROGRAM}; "
              f"chcon \"$(stat -c %C {IMAGEFS}/usr/bin)\" {X_PROGRAM}; rm -f {X_BEAT}", 60)
        self.container_env(add={"GUEST_PROGRAM_LAUNCHER_COMMAND": f"{X_PROGRAM};{X_SOCKET};{X_BEAT}"})
        self.open_containers()
        self.ui.tap(self.S("run"), wait=5)
        end = time.time() + 120
        while time.time() < end and "window ok" not in self.read(X_BEAT):
            time.sleep(5)
            self.report.check_crashes("X server")
        if "window ok" not in self.read(X_BEAT):
            raise StepError("the stand-in game did not open its window: " + self.read(X_BEAT)[-400:])
        # "Starting up..." lies over the picture until the app has seen the window draw.
        end = time.time() + 60
        while time.time() < end and self.ui.find(self.S("starting_up"), timeout=1):
            time.sleep(3)
        if self.ui.find(self.S("starting_up"), timeout=1):
            self.ui.shot("x_still_starting")
            raise StepError("the game drew but the app still says it is starting")
        time.sleep(3)
        return self.x_picture("x_start", "first picture") + "; " + self.read(X_BEAT).splitlines()[1]

    def x_session(self):
        self.in_session()
        # Back during "Starting up..." cancels the launch: do not go on there.
        if self.ui.find(self.S("starting_up"), timeout=1):
            raise Skip("the app is still starting the session")
        if "window ok" not in self.read(X_BEAT):
            raise Skip("the stand-in game is not running")
        self.close_sidebar()

    def x_input(self):
        self.x_session()
        w, h = self.ui.size()
        self.ui.tap_xy(w // 2, h // 2, wait=1)
        self.ui.tap_xy(w // 2, h // 2, wait=1)
        shell("input text ab", 20)
        time.sleep(5)
        beat = self.read(X_BEAT)
        self.x_picture("x_after_tap", "after a tap")
        missing = [n for n in ("click ", "key ") if n not in beat]
        if missing:
            raise StepError(f"did not reach the program: {missing}: " + beat[-300:])
        return "tap and keys arrive"

    def x_after_menus(self):
        self.x_session()
        self.ui.back(2)
        if self.ui.find(self.S("ui_exit"), timeout=1):
            self.ui.back(2)
        return self.x_picture("x_after_menus", "after the sidebar and HUD")

    def x_rotate(self):
        self.x_session()
        out = []
        for value in (1, 0):
            self.rotation(value)
            time.sleep(4)
            out.append(self.x_picture(f"x_rotation_{value}", f"rotation {value}"))
        return "; ".join(out)

    def x_leave_and_return(self):
        """Home for a while, then back: the game draws nothing by itself, so the app has to keep the picture."""
        self.x_session()
        out = []
        for seconds in (5, 30):
            shell("input keyevent 3", 20)
            time.sleep(seconds)
            shell(f"am start -n {PKG}/.XServerDisplayActivity", 30)
            time.sleep(8)
            out.append(self.x_picture(f"x_back_after_{seconds}s", f"back after {seconds} s"))
        # The screen off and on, which destroys the surface in another way.
        shell("input keyevent 223", 20)
        time.sleep(8)
        shell("input keyevent 224; input keyevent 82", 20)
        time.sleep(8)
        out.append(self.x_picture("x_after_screen_off", "after screen off and on"))
        return "; ".join(out)

    def x_screenshot(self):
        self.x_session()
        shell("rm -rf /sdcard/Pictures/VNlator", 30)
        self.open_sidebar()
        self.ui.tap(self.S("ui_screen"), wait=2)
        self.ui.tap(self.S("vn_screenshot"), scroll=True, wait=5)
        files = shell("find /sdcard/Pictures/VNlator -name '*.png'", 30).split()
        self.ui.back(2)
        if not files:
            raise StepError("no screenshot file")
        sh(["pull", files[0], os.path.join(self.out, "game_screenshot.png")], 60)
        return files[0]

    def x_end(self):
        shell(f"rm -f {X_PROGRAM}", 30)
        self.stop_session()
        self.container_env(remove=("GUEST_PROGRAM_LAUNCHER_COMMAND",))
        return "container restored"

    # ------------------------------------------------------------ screens

    def relevant(self, tree):
        out = []
        for node in tree.walk():
            if not (node.clickable and node.enabled and node.visible() and node.package == PKG):
                continue
            label = node.label()
            if label and not DENY.search(label) and "EditText" not in node.cls:
                out.append((label, node.center, node.checkable or any(c.checkable for c in node.walk())))
        return out

    def crawl(self, name, open_screen, budget=150, pages=5):
        """Taps everything harmless on one screen (scrolling down), and goes back each time."""
        end = time.time() + min(budget, self.report.left() - 90)
        open_screen()
        visited, previous = set(), None
        page = 0
        while page < pages and time.time() < end:
            tree = self.ui.tree()
            shown = self.ui.texts(tree)
            if shown == previous:
                break
            self.ui.shot(f"{name}_page{page}")
            for label, center, checkable in self.relevant(tree):
                if label in visited or time.time() > end:
                    continue
                visited.add(label)
                self.ui.tap_xy(*center, wait=1.5)
                self.report.check_crashes(f"{name}: {label}")
                if checkable:
                    self.ui.tap_xy(*center, wait=1)
                    continue
                after = self.ui.texts()
                if after != shown:
                    self.ui.shot(f"{name}_{label}")
                    self.ui.back(1.5)
                    if self.ui.foreground()[0] != PKG or set(self.ui.texts()).isdisjoint(shown[:6]):
                        open_screen()
                        for _ in range(page):
                            self.ui.scroll_down()
            previous = shown
            self.ui.scroll_down()
            page += 1
        return f"{len(visited)} things tapped: " + ", ".join(sorted(visited))[:600]

    def tab(self, key):
        def open_screen():
            self.start_app(fresh=True)
            self.nav(key)
        return open_screen

    def vndb_offline(self):
        shell("cmd connectivity airplane-mode enable", 30)
        try:
            return self.crawl("vndb_offline", self.tab("vndb"), budget=90, pages=2)
        finally:
            shell("cmd connectivity airplane-mode disable", 30)

    def game_page(self):
        def open_screen():
            self.start_app(fresh=True)
            self.nav("library")
            self.ui.tap("vntest32", wait=2)
        return self.crawl("game_page", open_screen, budget=120, pages=3)

    def game_menu(self):
        def open_screen():
            self.start_app(fresh=True)
            self.nav("library")
            self.ui.tap(self.S("ui_more_options"), wait=2)
        return self.crawl("game_menu", open_screen, budget=90, pages=1)

    def container_editor(self):
        def open_screen():
            self.open_containers()
            self.ui.tap(self.S("edit"), wait=4)
        return self.crawl("container_editor", open_screen, budget=150, pages=6)

    def rotate_screens(self):
        done = []
        try:
            for key in ("library", "containers", "input_controls", "vndb", "settings"):
                if self.report.left() < 90:
                    break
                self.rotation(0)
                self.start_app(fresh=True)
                self.nav(key)
                self.rotation(1)
                self.ui.shot(f"landscape_{key}")
                self.report.check_crashes("rotate " + key)
                self.rotation(0)
                self.ui.shot(f"portrait_again_{key}")
                done.append(key)
        finally:
            self.rotation(0)
        return ", ".join(done)

    def dark_mode(self):
        self.start_app(fresh=True)
        self.nav("settings")
        for mode in ("yes", "no", "yes"):
            shell(f"cmd uimode night {mode}", 20)
            time.sleep(3)
            self.ui.shot(f"night_{mode}")
            self.report.check_crashes("night " + mode)
        return "switched while Settings was open"

    def back_button(self):
        self.start_app(fresh=True)
        self.nav("settings")
        self.ui.back(2)
        first = self.ui.foreground()
        self.start_app()
        self.ui.shot("after_back")
        return f"Back on Settings leaves to {first[0]}"

    def process_death(self):
        done = []
        for key in ("settings", "containers", "library"):
            if self.report.left() < 60:
                break
            self.start_app(fresh=True)
            self.nav(key)
            before = self.pid()
            shell("input keyevent 3", 20)
            time.sleep(2)
            shell(f"am kill {PKG}", 30)
            time.sleep(2)
            if self.pid() == before:
                # A foreground service keeps "am kill" off; the low-memory killer would not ask.
                shell(f"kill -9 {before}", 30)
                time.sleep(2)
            self.start_app()
            self.ui.shot(f"restored_{key}")
            self.report.check_crashes("process death " + key)
            if not self.pid():
                raise StepError(f"app did not come back after process death on {key}")
            done.append(key)
        return ", ".join(done)

    def first_start_interrupted(self):
        """A second, fresh first start with the theme changing during the installation of the system
        files, as happens when Android's scheduled dark theme switches."""
        shell(f"pm clear {PKG}", 120)
        shell(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow", 20)
        self.start_app()
        time.sleep(10)
        for mode in ("no", "yes", "no"):
            shell(f"cmd uimode night {mode}", 20)
            time.sleep(4)
        self.rotation(1)
        self.rotation(0)
        result = self.onboarding()
        self.first_container()
        return result

    # ------------------------------------------------------------ run

    def collect(self):
        sh(["pull", "/sdcard/Winlator/logs", os.path.join(self.out, "app-logs")], 180)
        sh(["pull", "/data/tombstones", os.path.join(self.out, "tombstones")], 120)
        for name, command in (("meminfo.txt", "dumpsys meminfo | head -60"),
                              ("exit-info.txt", f"dumpsys activity exit-info {PKG}"),
                              ("dmesg.txt", "dmesg | tail -400"),
                              ("denials.txt", "logcat -d -b all | grep -E 'avc: +denied|StrictMode' | tail -300"),
                              ("vntest.txt", "tail -n 50 /sdcard/Download/vntest-*.txt")):
            with open(os.path.join(self.out, name), "w") as f:
                f.write(shell(command, 90))

    def run(self):
        step = self.report.step
        shell("settings put system screen_off_timeout 2400000; svc power stayon true; "
              "settings put global window_animation_scale 0; settings put global transition_animation_scale 0; "
              "settings put global animator_duration_scale 0; input keyevent 82", 60)
        # Windows of Android itself that would lie over the app: the full-screen hint, other apps' boxes.
        shell("settings put secure immersive_mode_confirmations confirmed; "
              "settings put global hide_error_dialogs 1", 30)
        for noisy in ("com.google.android.youtube", "com.google.android.apps.messaging",
                      "com.google.android.googlequicksearchbox"):
            shell(f"pm disable-user --user 0 {noisy}", 30)
        self.rotation(0)
        self.watcher.start()
        try:
            if not (step("device runs arm64 apps", self.device_info, 0) and step("install APK", self.install, 0)):
                return
            if not step("first start and onboarding", self.onboarding, 120, 500):
                step("go on without the first start", self.skip_onboarding, 300, 420)
            step("first container is complete", self.first_container, 30, 60)
            step("permissions after onboarding", self.permissions, 30, 60)
            step("push test files", self.push_fixtures, 30, 150)
            step("add games offline", self.add_games, 200, 240)
            step("turn logs on", lambda: self.set_prefs({"enable_wine_debug": True, "enable_winlator_logs": True,
                                                           "enable_box64_logs": True}), 30, 60)
            # The app's own X server and game screen with a native stand-in game: no Wine needed.
            self.beat = X_BEAT
            step("X server: window and picture", self.x_start, 200, 180)
            step("X server: tap and keys", self.x_input, 30, 60)
            step("X server: sidebar panels", self.sidebar_panels, 200, 150)
            step("X server: HUD on and off", self.sidebar_hud, 200, 150)
            step("X server: picture after menus", self.x_after_menus, 30, 60)
            step("X server: pause and resume", self.pause_resume, 90, 90)
            step("X server: rotation", self.x_rotate, 60, 90)
            step("X server: Home and back, screen off", self.x_leave_and_return, 90, 150)
            step("X server: screenshot", self.x_screenshot, 60, 90)
            step("X server: exit", self.exit_session, 60, 120)
            step("X server: restore container", self.x_end, 30, 60)
            self.beat = "/sdcard/Download/vntest-win32.txt"

            # The real question first, while there is time: does Wine run under the translator?
            step("container desktop", self.desktop, 420, 300)
            step("the app says why the session ended", self.why_it_ended, 60, 60)
            self.stop_session()
            step("Wine under the translator without preloads", self.wine_without_preload, 300, 240)
            self.stop_session()

            step("64-bit x86 program", lambda: self.run_test_program("vntest64", "win64", 180), 300, 210)
            self.stop_session()
            step("32-bit program", lambda: self.run_test_program("vntest32", "win32", 240), 300, 240)
            step("tap and keys reach the program", self.input_to_game, 30, 60)
            step("sidebar panels", self.sidebar_panels, 200, 150)
            step("HUD on and off", self.sidebar_hud, 200, 150)
            step("pause and resume", self.pause_resume, 120, 90)
            step("Home and back", self.background, 90, 90)
            step("exit", self.exit_session, 90, 120)
            self.stop_session()
            step("Direct3D 9 program", lambda: self.run_test_program("vntestd3d", "d3d9", 180), 500, 210)
            self.stop_session()

            step("file manager copy, move, replace", self.files_copy_move_replace, 120, 150)
            step("file manager rename, delete", self.files_rename_delete, 90, 150)
            step("file manager and links", self.files_links, 90, 150)
            step("zip with Japanese names", self.files_japanese_zip, 60, 120)
            step("container create", self.container_create, 180, 300)
            step("container duplicate", self.container_duplicate, 180, 360)
            step("container edit", self.container_edit, 90, 120)
            step("container remove", self.container_remove, 90, 150)
            step("rotation", self.rotate_screens, 120, 180)
            step("dark mode", self.dark_mode, 60, 60)
            step("back button", self.back_button, 40, 60)
            step("process death", self.process_death, 90, 150)
            step("game page", self.game_page, 120, 170)
            step("game menu and editor", self.game_menu, 100, 130)
            step("VNDB offline", self.vndb_offline, 100, 140)
            step("settings", lambda: self.crawl("settings", self.tab("settings"), budget=300, pages=10), 150, 330)
            step("input controls", lambda: self.crawl("controls", self.tab("input_controls"), budget=90, pages=2), 100, 140)
            step("container editor", self.container_editor, 120, 190)
            step("first start again with theme changes", self.first_start_interrupted, 420, 500)
        finally:
            self.report.check_crashes("end")
            if self.ui.dismissed:
                self.report.note("windows of Android closed on the way: " + "; ".join(self.ui.dismissed)[:800])
            self.collect()
            self.watcher.stop()
            self.report.write()


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True)
    parser.add_argument("--programs", required=True, help="folder with the vntest exes (build-testwin.sh)")
    parser.add_argument("--out", required=True)
    parser.add_argument("--res", default=os.path.join(here, "..", "..", "app", "src", "main", "res"))
    parser.add_argument("--minutes", type=int, default=36)
    smoke = Smoke(parser.parse_args())
    smoke.run()
    if smoke.report.crashes:
        print(f"{len(smoke.report.crashes)} crash(es)/ANR(s) of {PKG}")
        return 1
    failed = [s["name"] for s in smoke.report.steps if s["result"] in ("FAIL", "CRASH")]
    if failed or not smoke.report.steps:
        print("failed steps:", ", ".join(failed))
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
