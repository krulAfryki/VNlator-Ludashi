package com.winlator.cmod.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Line formats below are taken from Wine 11.9 output (tools/vnlab). */
class VnLogTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun wine(rest: String) = "761.129:0020:0024:$rest"

    @Test fun parsesPrefixAndEscapes() {
        val p = VnLogText.parse(wine("trace:msgbox:MSGBOX_OnInit L\"x\""))
        assertEquals("0020", p.pid); assertEquals("msgbox", p.channel); assertEquals("MSGBOX_OnInit", p.function)
        assertNull(VnLogText.parse("[BOX64] Using default(1) mode").level)
        assertEquals("ファイル\nx".replace('\n', ' '), VnLogText.decodeWide("""\30d5\30a1\30a4\30eb\nx"""))
        assertEquals("C:\\a", VnLogText.wideString("""f L"C:\\a", 1"""))
    }

    @Test fun templateIgnoresNumbersButKeepsNames() {
        assertEquals(VnLogText.template("(0x4,L\"Value1\",2,0x7fff)"), VnLogText.template("(0x1c,L\"Value1\",2,016435DC)"))
        assertNotEquals(VnLogText.template("key L\"A1\""), VnLogText.template("key L\"A2\""))
        assertEquals("avdec_wmv3 d3d9", VnLogText.template("avdec_wmv3 d3d9"))
    }

    @Test fun redactsMailAndSecrets() {
        val out = VnLogText.redact("user a.b@example.com STEAM_TOKEN=abc123 AUTH_KEY: xyz screen=1280x720")
        assertFalse(out.contains("example.com")); assertFalse(out.contains("abc123")); assertFalse(out.contains("xyz"))
        assertTrue(out.contains("screen=1280x720"))
    }

    @Test fun filterCountsRepeatsAndKeepsImportantLines() {
        var now = 0L
        val f = VnLogFilter { now }
        assertEquals(8, (1..100).count { f.accept(wine("trace:reg:NtOpenKeyEx (0x$it,L\"Same\")")) })
        assertEquals(5, (1..50).count { f.accept(wine("fixme:d3d:foo stub $it")) })
        assertFalse(f.accept(wine("trace:quartz:wg_parser_get_next_read_offset Returning 1")))
        assertTrue(f.accept("[vnsummary] anything"))
        assertEquals(20, (1..20).count { f.accept(wine("warn:font:x vnfont: missing L\"A\"")) })
        assertTrue(f.top(3).first().second >= 45)
    }

    @Test fun filterBudgetsNoisyFunctionsAndRefills() {
        var now = 0L
        val f = VnLogFilter { now }
        fun burst(tag: String) = (0 until 5000).count { f.accept(wine("trace:reg:NtOpenKeyEx L\"$tag$it\"")) }
        assertEquals(3000, burst("a"))
        now += 10_000
        assertEquals(1000, burst("b"))
    }

    @Test fun appAndPatchNotesAreAlwaysKept() {
        val f = VnLogFilter { 0 }
        val s = VnLogSummary { 0 }
        for (line in listOf("[start] engine: KiriKiri 2/Z", "[patchdll] using the game folder's own [winmm]",
            "[fonts] installed from the game folder: a.ttf", "vnscreen: mode 800x600 desktop 1280x720", "vnfont: missing L\"A\"")) {
            assertEquals(100, (1..100).count { f.accept(line) })
            s.observe(line)
            assertTrue(s.render("x", null).any { it.contains(line.take(20)) })
        }
    }

    @Test fun missingMonoAndGeckoStayReported() {
        for (debug in listOf(VnMediaDebug.wineDebug(false, null, false), VnMediaDebug.wineDebug(true, "-all", false),
            VnMediaDebug.wineDebug(false, null, true), VnMediaDebug.wineDebug(false, null, true, true)))
            assertTrue(debug, debug.endsWith(",err+module,err+ddraw,err+mscoree,err+mshtml,trace+msgbox"))
    }

    @Test fun fullDebugTurnsRasterWarningsOffAfterAllWarnings() {
        // Wine reads the list in order: "warn+all" after "warn-d3d" would switch them on again.
        val channels = VnMediaDebug.wineDebug(false, null, false, true).split(',')
        assertTrue(channels.indexOf("warn-d3d") > channels.indexOf("warn+all"))
        assertFalse(channels.any { it == "err-d3d" || it == "fixme-d3d" })
    }

    @Test fun summaryNamesTheProblem() {
        var now = 0L
        val s = VnLogSummary { now }
        s.observe(wine("trace:loaddll:build_module Loaded L\"D:\\\\g\\\\game.exe\" at 00400000: native"))
        assertEquals("[vnwin] message box: Cannot open data.xp3",
            s.observe(wine("trace:msgbox:MSGBOX_OnInit L\"Cannot open data.xp3\"")))
        s.observe(wine("trace:seh:dispatch_exception code=c0000005 (EXCEPTION_ACCESS_VIOLATION) flags=0 addr=00000000"))
        s.observe(wine("trace:seh:dispatch_exception code=40010006 (DBG_PRINTEXCEPTION_C) flags=0 addr=7B5A8927"))
        s.observe(wine("warn:module:load_dll Failed to load module L\"krmovie.dll\"; status=c0000135"))
        s.observe(wine("warn:module:load_dll Failed to load module L\"winemac.drv\"; status=c0000135"))
        s.observe(wine("warn:file:NtCreateFile L\"\\\\??\\\\D:\\\\g\\\\script.dat\" not found (c0000034)"))
        s.observe(wine("warn:file:NtCreateFile L\"\\\\??\\\\C:\\\\windows\\\\wininit.ini\" not found (c0000034)"))
        s.observe(wine("err:ole:com_get_class_object class {12345678-1234-1234-0102-030405060708} not registered"))
        s.observe(wine("trace:quartz:FilterGraph2_RenderFile (1/2)->(L\"D:\\\\g\\\\op.mpg\", (null))"))
        s.observe("0:00:00.1 1 0x7 INFO GST_ELEMENT_FACTORY gst.c:1:f: creating element \"avdec_mpeg2video\"")
        s.observe("vnfont: missing L\"Consolas\"")
        s.observe(wine("warn:debugstr:OutputDebugStringA \"script error\\n\""))
        s.observe("[vnperf] x11 X11Metrics seconds=2.00 present=60 submit=1")
        s.observe("[vnperf] threads: game.exe[12]/game.exe 93%; x 2%;")
        now = 5000
        val text = s.render("the program exited, status 5", null).joinToString("\n")
        for (part in listOf("status 5 after 5s", "Cannot open data.xp3", "code=c0000005", "krmovie.dll", "d:\\g\\script.dat",
            "class {12345678", "op.mpg via quartz:FilterGraph2_RenderFile", "avdec_mpeg2video", "Consolas", "script error",
            "avg=30.0", "93% of one core", "A COM class"))
            assertTrue("$part missing in\n$text", text.contains(part, true))
        assertFalse(text.contains("40010006"))
        assertFalse(text.contains("winemac"))
        assertFalse(text.contains("wininit"))
    }

    @Test fun summaryTellsLoopsSlowPresetsAndBlankTime() {
        val s = VnLogSummary { 0L }
        s.observe("[vndebug] env FEX_SMCCHECKS=full")
        val name = wine("trace:seh:dispatch_exception code=406d1388 (EXCEPTION_WINE_NAME_THREAD) flags=0 addr=0000007FFFF180A0")
        repeat(100) { s.observe(name) }
        fun metrics(seconds: String, presents: Int) = s.observe("[vnperf] x11 X11Metrics seconds=$seconds present=$presents submit=1")
        metrics("30.0", 0); metrics("12.0", 0); metrics("1.0", 60); metrics("6.0", 0); metrics("1.0", 30)
        var text = s.render("test", null).joinToString("\n")
        assertTrue(text, text.contains("FEX_SMCCHECKS=full"))
        assertFalse(text, text.contains("endlessly"))
        assertTrue(text, text.contains("avg=45.0 min=30.0 max=60.0 over 2s"))
        assertTrue(text, text.contains("no new picture: 48s in all, longest 42s"))
        repeat(5000) { s.observe(name) }
        text = s.render("test", null).joinToString("\n")
        assertTrue(text, text.contains("endlessly"))
    }

    @Test fun windowTimelineReportsChangesOnce() {
        val s = VnLogSummary { 0 }
        s.observe(wine("trace:loaddll:build_module Loaded L\"D:\\\\g\\\\game.exe\" at 00400000: native"))
        val line = wine("trace:x11drv:X11DRV_WindowPosChanged win 0x10056/400007 new_rects { window (10,10)-(650,490), client (14,40)-(646,486), visible (10,10)-(650,490) } style 14cf0000 flags 00000043")
        assertTrue(s.observe(line)!!.contains("shown 640x480 at 10,10 framed"))
        assertNull(s.observe(line))
        assertTrue(s.windowShownByGame)
    }

    @Test fun writerKeepsHeadAndTail() {
        val file = File(temporary.root, "game_2026-01-01_00-00-00.txt")
        val w = VnLogWriter(file, headLimit = 100, tailLimit = 100)
        for (i in 0 until 200) w.write("line-%04d".format(i))
        w.close(listOf("[vnsummary] end"))
        val lines = file.readLines()
        assertEquals("line-0000", lines.first())
        assertEquals("[vnsummary] end", lines.last())
        assertTrue("line-0199" in lines)
        assertTrue(lines.any { it.contains("lines dropped") })
        assertTrue(file.length() < 600)
        assertEquals(listOf(file.name), temporary.root.list()!!.toList())
    }

    private fun log(dir: File, name: String, size: Int = 10) = File(dir, name).apply { writeBytes(ByteArray(size) { 'x'.code.toByte() }) }

    @Test fun shareListsGamesByTheirLastSession() {
        val game = temporary.newFolder("Game_A")
        val other = temporary.newFolder("ゲーム")
        log(other, "x_2026-01-01_00-00-00.txt")
        val old = log(game, "g_2025-12-01_00-00-00.txt")
        // The Winlator log is made a moment later: still the same run.
        val run = listOf(log(game, "g_2026-01-02_00-00-59.txt"), log(game, "g_2026-01-02_00-00-59.tail1.txt"),
            log(game, "g_2026-01-02_00-00-59.summary.txt"), log(game, "g_winlator_2026-01-02_00-01-00.txt"))
        log(game, "notes.txt")
        log(temporary.newFolder("Empty"), "e_2026-02-01_00-00-00.txt", 0)
        val games = LogShare.games(temporary.root.walkTopDown().filter { it.isFile }.toList())
        assertEquals(listOf(game, other), games.map { it.folder })
        assertEquals(2, games[0].sessions.size)
        assertEquals(run.toSet(), games[0].sessions[0].files.toSet())
        assertEquals(listOf(old), games[0].sessions[1].files)
        assertEquals(50L, games[0].bytes)
    }

    @Test fun shareKeepsTheNewestSessionAndCutsOlderOnes() {
        val game = temporary.newFolder("Game")
        val newest = log(game, "g_2026-01-09_00-00-00.txt", 600_000)
        val middle = log(game, "g_2026-01-08_00-00-00.txt", 600_000)
        val summary = log(game, "g_2026-01-08_00-00-00.summary.txt", 100)
        val older = log(game, "g_2026-01-07_00-00-00.txt", 600_000)
        log(game, "g_2025-12-01_00-00-00.txt")
        val sessions = LogShare.games(game.listFiles()!!.toList()).single().sessions

        val all = LogShare.plan(sessions)
        assertEquals(listOf(newest, summary, middle, older), all.entries.map { it.file })
        assertTrue(all.notes.single().startsWith("1 older session(s)"))

        val tight = LogShare.plan(sessions, budget = 1_000_000)
        assertEquals(listOf(newest, summary, middle), tight.entries.map { it.file })
        assertEquals(399_900L, tight.entries.last().tail)
        assertTrue(tight.notes.any { it.startsWith("cut") && middle.name in it })
        assertTrue(tight.notes.any { it.startsWith("left out") && older.name in it })
        // The newest session is never cut to fit.
        assertEquals(600_000L, LogShare.plan(sessions, budget = 10).entries.single().tail)
    }

    @Test fun shareFindsTheShortcutOfAFolder() {
        val plain = LogShare.known("My Game.desktop", "[Desktop Entry]\nName=other\n[Extra Data]\nlastRunAt=5\n")
        assertEquals("My Game", plain.names.first())
        val later = LogShare.known("My  Game.desktop", "[Extra Data]\nlastRunAt=9\n")
        assertEquals(later, LogShare.match("My_Game", listOf(plain, later)))
        assertEquals(plain, LogShare.match("other", listOf(plain, later)))
        assertNull(LogShare.match("cs2", listOf(plain, later)))
        val store = LogShare.known("123.desktop", "Name=夏の日\nludashiStore=x\n")
        assertEquals(store, LogShare.match("夏の日", listOf(plain, store)))
    }

    @Test fun shareNamesTheZipAfterTheGame() {
        assertEquals("vnlator-logs-Ever17_the_out.zip", LogShare.zipName("Ever17: the out?"))
        assertEquals("vnlator-logs-素晴らしき日々.zip", LogShare.zipName("素晴らしき日々"))
        assertEquals("vnlator-logs.zip", LogShare.zipName("★ / ★"))
        assertTrue(LogShare.zipName("あ".repeat(200)).toByteArray().size < 200)
    }

    @Test fun sniffsMovieHeaders() {
        val mpeg = byteArrayOf(0, 0, 1, 0xBA.toByte(), 0x21) + ByteArray(10) + byteArrayOf(0, 0, 1, 0xB3.toByte(), 0x50, 0x02, 0xD0.toByte(), 0x13)
        assertEquals("MPEG program stream (MPEG-1) 1280x720", VnLogMedia.describe(mpeg))
        val mp4 = "\u0000\u0000\u0000\u0018ftypisom".toByteArray(Charsets.ISO_8859_1) + ByteArray(20) + "avc1....mp4a".toByteArray()
        assertEquals("MP4/MOV brand=isom codecs=avc1, mp4a", VnLogMedia.describe(mp4))
        assertTrue(VnLogMedia.describe(ByteArray(64) { 7 }).contains("unknown header"))
    }

    @Test fun readsPeHeaders() {
        val b = ByteBuffer.allocate(0x600).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 0x5a4d); b.putInt(0x3c, 0x80); b.putInt(0x80, 0x4550)
        b.putShort(0x84, 0x14c); b.putShort(0x86, 1); b.putShort(0x94, 224); b.putShort(0x96, 0x22)
        b.putShort(0x98, 0x10b); b.putShort(0x98 + 68, 2); b.putInt(0x98 + 92, 16)
        b.putInt(0x98 + 96 + 8, 0x1100) // import table RVA
        val section = 0x98 + 224
        "rjwkuulw".toByteArray().forEachIndexed { i, c -> b.put(section + i, c) }
        b.putInt(section + 8, 0x400); b.putInt(section + 12, 0x1000); b.putInt(section + 16, 0x400); b.putInt(section + 20, 0x200)
        b.putInt(0x300 + 12, 0x1140)
        "kDays.dll".toByteArray().forEachIndexed { i, c -> b.put(0x340 + i, c) }
        val file = temporary.newFile("game.exe").apply { writeBytes(b.array()) }
        val info = VnLogPe.read(file)
        assertEquals("i386", info.machineName)
        assertTrue(info.largeAddressAware)
        assertEquals(listOf("kDays.dll"), info.imports)
        assertEquals(listOf("rjwkuulw"), info.oddSections)
        assertEquals("not a Windows program", VnLogPe.read(temporary.newFile("a.exe")).format)
    }

    @Test fun gameFolderFacts() {
        val dir = temporary.newFolder("g")
        File(dir, "game.exe").writeBytes(ByteArray(5))
        File(dir, "winmm.dll").writeBytes(ByteArray(5))
        File(dir, "savedata").mkdir()
        File(dir, "savedata/krkr.console.log").writeText("a\nb a@b.com\n")
        assertTrue("game.exe 5" in VnLogGame.listing(dir))
        assertTrue("savedata/" in VnLogGame.listing(dir))
        assertTrue(VnLogGame.dlls(dir, setOf("winmm.dll")).single().contains("replaces a Wine DLL"))
        val log = VnLogGame.engineLogs(dir, 0).single()
        assertEquals(listOf("a", "b <email>"), VnLogGame.tail(log))
        assertTrue(VnLogGame.isNoexec("/storage/emulated/0/a.exe", "x /storage/emulated fuse rw,noexec 0 0\nr / ext4 rw 0 0"))
        assertFalse(VnLogGame.isNoexec("/data/a.exe", "x /storage/emulated fuse rw,noexec 0 0\nr / ext4 rw 0 0"))
        assertEquals(listOf("*ddraw=native,builtin", "g.exe: d3d9=native"), VnLogGame.dllOverrides(
            "[Software\\\\Wine\\\\DllOverrides] 1\n\"*ddraw\"=\"native,builtin\"\n[Software\\\\Wine\\\\AppDefaults\\\\g.exe\\\\DllOverrides] 1\n\"d3d9\"=\"native\"\n[Other] 1\n\"x\"=\"y\""))
    }

    @Test fun threadReportTellsSpinFromWait() {
        fun t(tid: Int, ticks: Long) = VnLogProc.parseStat("$tid (game.exe) R 1 1 1 0 -1 0 0 0 0 0 $ticks 0 0 0", "0")!!
        val spin = VnLogProc.report("game.exe", 5, listOf(t(5, 0)), listOf(t(5, 200)), 2.0, 100)
        assertTrue(spin[0].contains("spinning"))
        assertTrue(spin[1].contains("cpu=100%"))
        assertTrue(VnLogProc.report("game.exe", 5, listOf(t(5, 7)), listOf(t(5, 7)), 2.0, 100)[0].contains("idle"))
    }

    @Test fun buildStamp() {
        assertEquals("build=#77 branch=claude/x commit=abcdef0", VnLogSession.buildText("v1:claude/x:abcdef012345:77:1"))
        assertEquals("build=local", VnLogSession.buildText("local"))
    }

    @Test
    fun mouseInputIsNotTreatedAsARepeat() {
        var now = 0L
        val filter = VnLogFilter { now }
        val clicks = (1..200).flatMap {
            listOf(
                "100.$it:00e4:00e8:trace:event:call_event_handler $it ButtonPress for hwnd/window 0x10060/1400001",
                "100.$it:00e4:00e8:trace:x11drv:window_set_user_time window 0x10060/1400001, requesting _NET_WM_USER_TIME $it serial 177",
                "100.$it:00e4:00e8:trace:message:spy_enter_message (0x10060)  L\"[0201] WM_LBUTTONDOWN dispatched  wp=00000001 lp=00100010",
            )
        }
        val kept = clicks.count { now += 50; !filter.drop(it) && filter.accept(it) }
        assertEquals(clicks.size, kept)
        val other = (1..200).count { val line = "100.$it:00e4:00e8:trace:event:call_event_handler $it Expose for hwnd/window 0x1/2"
            !filter.drop(line) && filter.accept(line) }
        assertEquals(8, other)
    }
}
