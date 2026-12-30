package com.winlator.cmod.core

import com.winlator.cmod.core.LastStart.End
import com.winlator.cmod.core.LastStart.Facts
import com.winlator.cmod.core.LastStart.Line
import com.winlator.cmod.core.LastStart.Reason
import com.winlator.cmod.core.LastStart.Report
import com.winlator.cmod.core.LastStart.Why
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) // org.json
@Config(sdk = [28], application = android.app.Application::class, shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
class LastStartTest {
    private val gameDll = "0024:err:module:import_dll Library ResourceLib.dll (which is needed by L\"D:\\\\VN\\\\Moon\\\\moon.exe\") not found"
    private val badDll = "0024:err:module:import_dll Loading library ogg.dll (which is needed by L\"D:\\\\VN\\\\Moon\\\\moon.exe\") failed (error c000007b)."
    private val stub = "wine: Call from 00000001400012F0 to unimplemented function d2d1.dll.D2D1ComputeMaximumScaleFactor, aborting"
    private val main = "wine: failed to create main module for L\"D:\\\\VN\\\\Moon\\\\moon.exe\", status c000007b"

    @Test fun readsWineLines() {
        assertEquals(Line(Line.Kind.GAME_DLL, "ResourceLib.dll", "moon.exe"), LastStart.Lines.parse(gameDll))
        assertEquals(Line(Line.Kind.BAD_DLL, "ogg.dll", "c000007b"), LastStart.Lines.parse(badDll))
        assertEquals(Line(Line.Kind.WINE_FUNCTION, "d2d1.dll.D2D1ComputeMaximumScaleFactor"), LastStart.Lines.parse(stub))
        assertEquals(Line(Line.Kind.LOAD_FAILED, "c000007b"), LastStart.Lines.parse(main))
        assertEquals(Line(Line.Kind.PREFIX, ""), LastStart.Lines.parse("wine: could not load kernel32.dll, status c0000135"))
        // A runtime MissingRuntime handles, Wine's own programs and unrelated lines are not the game's files.
        assertNull(LastStart.Lines.parse(gameDll.replace("ResourceLib.dll", "mfc140u.dll")))
        assertNull(LastStart.Lines.parse(gameDll.replace("D:\\\\VN\\\\Moon\\\\moon.exe", "C:\\\\windows\\\\system32\\\\x.dll")))
        assertNull(LastStart.Lines.parse("wine: Unhandled page fault on read access to 00000000, starting debugger..."))
        assertNull(LastStart.Lines.parse("err:module:loader_init Importing dlls for L\"D:\\\\a.exe\" failed, status c0000135"))
    }

    @Test fun theLogFilterHandsThemOn() {
        val filter = VnLogFilter { 0 }
        for (line in listOf(gameDll, badDll, stub, main)) repeat(200) {
            if (filter.drop(line)) fail("dropped: $line")
            filter.accept(line)
        }
    }

    private fun facts(seconds: Long = 600, byItself: Boolean = false, window: Boolean = true, crash: CrashWatch.Kind? = null,
                      message: String? = null, lines: List<Line> = emptyList(), hang: Long = -1, empty: Long = -1,
                      missing: MissingRuntime.Suggestion? = null) =
        Facts(seconds, byItself, window, crash, message, missing, lines, hang, empty)

    private val mfc = MissingRuntime.Suggestion("mfc140u.dll", "game.exe", "vcredist2022_dll", "Visual C++ 2015-2022 runtime")

    @Test fun normalSessionsAreNotReported() {
        assertNull(LastStart.ending(facts()))
        assertNull(LastStart.ending(facts(byItself = true)))
        assertNull(LastStart.ending(facts(seconds = 8))) // left by hand, window there
        assertNull(LastStart.ending(facts(seconds = 8, window = false))) // changed their mind
        assertNull(LastStart.ending(facts(byItself = true, message = "Do you want to quit?", seconds = 100)))
        // A hang long ago that the game got over.
        assertNull(LastStart.ending(facts(hang = LastStart.GAVE_UP_MS + 1)))
        // A plugin that did not load in a game that then ran.
        assertNull(LastStart.ending(facts(lines = listOf(Line(Line.Kind.GAME_DLL, "a.dll", "a.exe")))))
    }

    @Test fun failedSessionsAreReported() {
        assertEquals(End.CRASH, LastStart.ending(facts(crash = CrashWatch.Kind.MEMORY)))
        assertEquals(End.EARLY, LastStart.ending(facts(seconds = 3, byItself = true)))
        assertEquals(End.NO_WINDOW, LastStart.ending(facts(seconds = 90, byItself = true, window = false)))
        assertEquals(End.NO_WINDOW, LastStart.ending(facts(seconds = 60, window = false)))
        assertEquals(End.NO_WINDOW, LastStart.ending(facts(seconds = 8, window = false, missing = mfc)))
        assertEquals(End.HUNG, LastStart.ending(facts(hang = 20_000)))
        assertEquals(End.NO_PICTURE, LastStart.ending(facts(empty = 20_000)))
        assertEquals(End.MESSAGE, LastStart.ending(facts(seconds = 40, byItself = true, message = "Cannot open data.xp3")))
    }

    @Test fun strongestThreeReasonsFirst() {
        val report = Report(End.NO_WINDOW, Facts(50, false, false, missing = mfc, ddraw = true,
            lines = listOf(Line(Line.Kind.GAME_DLL, "a.dll", "a.exe")), findings = listOf("VULKAN", "nonsense")))
        val reasons = LastStart.reasons(report, listOf(Reason(Why.LONG_PATH, "300"), Reason(Why.DISK_FULL, "12")))
        assertEquals(listOf(Why.DISK_FULL, Why.COMPONENT, Why.GAME_DLL), reasons.map { it.why })
        assertFalse(LastStart.mayTryNextSetup(report, reasons))
        val plain = Report(End.EARLY, Facts(3, true, true, ddraw = true, findings = listOf("VULKAN")))
        val two = LastStart.reasons(plain, emptyList())
        assertEquals(listOf(Why.DDRAW, Why.VULKAN), two.map { it.why })
        assertTrue(LastStart.mayTryNextSetup(plain, two))
    }

    @Test fun messagesAndLocale() {
        val said = Report(End.MESSAGE, Facts(10, true, true, message = "Cannot open the file data.xp3"))
        assertEquals(listOf(Why.MESSAGE), LastStart.reasons(said, emptyList()).map { it.why })
        assertFalse(LastStart.mayTryNextSetup(said, emptyList()))
        val garbled = java.nio.charset.Charset.forName("windows-1252")
            .decode(java.nio.charset.Charset.forName("windows-31j").encode("ファイルがありません")).toString()
        val report = Report(End.EARLY, Facts(5, true, true, message = garbled))
        assertEquals(Reason(Why.GARBLED, "ファイルがありません"), LastStart.reasons(report, emptyList()).single())
        val crash = Report(End.CRASH, Facts(5, false, true, crash = CrashWatch.Kind.INVALID_PARAMETER, locale = "ja_JP.UTF-8"))
        assertEquals(Why.LOCALE, LastStart.reasons(crash, emptyList()).single().why)
    }

    @Test fun keptAsOneLine() {
        val report = Report(End.CRASH, Facts(125, false, true, CrashWatch.Kind.STACK, "two\nlines", mfc,
            listOf(Line(Line.Kind.BAD_DLL, "ogg.dll", "c000007b")), ddraw = true, locale = "ja_JP.UTF-8", setup = "Box64:X:0.4.4",
            findings = listOf("FONTS")))
        val text = LastStart.toJson(report)
        assertFalse(text.contains('\n'))
        assertEquals(report, LastStart.fromJson(text))
        assertNull(LastStart.fromJson("{"))
        assertNull(LastStart.fromJson("{\"end\":\"NEW_KIND\"}"))
    }

    private fun shortcut(): com.winlator.cmod.container.Shortcut {
        val root = java.io.File(org.robolectric.RuntimeEnvironment.getApplication().filesDir, "c").apply { mkdirs() }
        val file = java.io.File(root, "Moon.desktop")
        file.writeText("[Desktop Entry]\nName=Moon\nExec=wine \"D:\\\\x\\\\moon.exe\"\n")
        return com.winlator.cmod.container.Shortcut(com.winlator.cmod.container.Container(1).apply { rootDir = root }, file)
    }

    private fun reread(s: com.winlator.cmod.container.Shortcut) = LastStart.read(com.winlator.cmod.container.Shortcut(s.container, s.file))

    @Test fun recorderKeepsOnlyFailedStarts() {
        val s = shortcut()
        var now = 0L
        val message = GameMessage { now }
        var recorder = LastStart.Recorder(s) { now }
        recorder.start("k", "")
        recorder.lines.call(gameDll)
        now = 4_000
        recorder.end(true, false, null, message, false, emptyList())
        recorder.end(false, true, null, message, false, emptyList()) // only the first call counts
        assertEquals(End.EARLY, reread(s)!!.end)
        assertEquals("ResourceLib.dll", reread(s)!!.facts.lines.single().a)
        // The next start clears it; a normal session leaves nothing.
        recorder = LastStart.Recorder(s) { now }
        recorder.start("k", "")
        assertNull(reread(s))
        now += 600_000
        recorder.end(false, true, null, message, false, emptyList())
        assertNull(reread(s))
    }

    @Test fun hangAndMissingWindowSurviveAClosedApp() {
        val s = shortcut()
        var now = 0L
        val recorder = LastStart.Recorder(s) { now }
        recorder.start("k", "")
        now = 45_000
        recorder.noWindow()
        assertEquals(End.NO_WINDOW, reread(s)!!.end)
        recorder.windowSeen() // it was only slow
        assertNull(reread(s))
        now = 200_000
        recorder.hung()
        assertEquals(End.HUNG, reread(s)!!.end)
        now = 900_000
        recorder.end(false, true, null, GameMessage { now }, false, emptyList())
        assertNull(reread(s)) // it went on for a long while after
    }

    /** The line of a run where Android's loader refused Wine's libraries (device test, emulator). */
    @Test fun wineThatCannotBeStartedIsNotTheEmulatorsFault() {
        val line = "CANNOT LINK EXECUTABLE \"/system/bin/x\": \"/data/a/libandroid-sysvshm.so\" is for EM_AARCH64 (183) instead of EM_X86_64 (62)"
        val parsed = LastStart.Lines.parse(line)!!
        assertEquals(Line.Kind.NOT_STARTED, parsed.kind)
        val report = LastStart.Report(LastStart.End.EARLY, LastStart.Facts(0, true, false, lines = listOf(parsed)))
        val reasons = LastStart.reasons(report, emptyList())
        assertEquals(LastStart.Why.NOT_STARTED, reasons.first().why)
        assertEquals(false, LastStart.mayTryNextSetup(report, reasons))
        assertEquals(report, LastStart.fromJson(LastStart.toJson(report)))
    }
}
