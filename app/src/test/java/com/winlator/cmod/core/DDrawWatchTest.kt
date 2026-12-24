package com.winlator.cmod.core

import com.winlator.cmod.core.DDrawWatch.Blank
import com.winlator.cmod.core.DDrawWatch.Judge
import com.winlator.cmod.core.DDrawWatch.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DDrawWatchTest {
    @get:Rule val folder = TemporaryFolder()

    /** Feeds one sample every 3 s; the second of the first report, or -1. */
    private fun Judge.feed(from: Int, until: Int, picture: Blank?, cpu: Double, other: Boolean = false, tap: Int = -1): Pair<Int, Reason>? {
        for (s in from until until step 3)
            sample(s * 1000L, picture, cpu, other, inputMs = if (tap in 0..s) tap * 1000L else -1)?.let { return s to it }
        return null
    }

    @Test fun blackWindowOfAHungGameIsReportedQuickly() =
        assertEquals(12 to Reason.BLACK, Judge().feed(0, 60, Blank.BLACK, 0.0))

    @Test fun busyGameGetsMoreTimeToLoad() {
        assertEquals(24 to Reason.WHITE, Judge().feed(0, 60, Blank.WHITE, 80.0))
        val judge = Judge()
        assertNull(judge.feed(0, 21, Blank.BLACK, 80.0)) // loading
        assertNull(judge.feed(21, 600, null, 30.0))
    }

    @Test fun blackScenesOfARunningGameAreNormal() {
        val judge = Judge()
        assertNull(judge.feed(0, 9, null, 30.0))
        assertNull(judge.feed(9, 120, Blank.BLACK, 5.0)) // waits for a click, but its loop runs
        assertNull(judge.feed(120, 141, Blank.BLACK, 0.0))
        assertNull(judge.feed(141, 300, null, 0.0))
    }

    @Test fun hangAtTheFullScreenSwitchIsReportedOnceTheUserTaps() {
        val judge = Judge()
        assertNull(judge.feed(0, 9, null, 30.0))
        assertEquals(33 to Reason.HANG, judge.feed(9, 120, Blank.BLACK, 0.0, tap = 20))
        assertNull("only once", judge.feed(120, 300, Blank.BLACK, 0.0, tap = 130))
    }

    @Test fun blackStoryScreenThatIsOnlyReadIsNotAHang() {
        val judge = Judge()
        assertNull(judge.feed(0, 9, null, 30.0))
        assertNull(judge.feed(9, 600, Blank.BLACK, 0.0)) // no input
    }

    @Test fun tapThatChangesTheStoryScreenIsNotAHang() {
        val judge = Judge()
        assertNull(judge.feed(0, 9, null, 30.0))
        for (s in 9 until 600 step 3) // a tap every 30 s, and the next sample shows other text
            assertNull(judge.sample(s * 1000L, Blank.BLACK, 0.0, false, changed = s % 30 == 12, inputMs = (s / 30) * 30_000L + 10_000))
    }

    @Test fun textDrawnOnBlackShowsThatTheGameWorks() {
        val judge = Judge()
        assertNull(judge.feed(0, 6, Blank.BLACK, 40.0))
        assertNull(judge.sample(6_000, Blank.BLACK, 40.0, false, changed = true))
        assertNull(judge.feed(9, 600, Blank.BLACK, 0.0))
    }

    @Test fun switchFromWhiteToBlackIsNotDrawing() {
        val judge = Judge()
        assertNull(judge.feed(0, 6, Blank.WHITE, 40.0))
        assertNull(judge.sample(6_000, Blank.BLACK, 0.0, false, changed = true))
        assertEquals(18 to Reason.BLACK, judge.feed(9, 600, Blank.BLACK, 0.0))
    }

    @Test fun gameThatAlsoHasDirect3DMustHang() {
        assertNull(Judge().feed(0, 300, Blank.BLACK, 40.0, other = true, tap = 3))
        assertEquals(24 to Reason.HANG, Judge().feed(0, 300, Blank.BLACK, 0.5, other = true, tap = 3))
    }

    @Test fun errorsCountOnlyWithAnEmptyPicture() {
        val fine = Judge().apply { repeat(100) { error() } }
        assertNull(fine.feed(0, 300, null, 20.0, tap = 3))
        val black = Judge().apply { error() }
        assertEquals(6 to Reason.ERRORS, black.feed(0, 60, Blank.BLACK, 50.0))
        val story = Judge().apply { error() }
        assertNull(story.feed(0, 9, null, 30.0))
        assertNull(story.feed(9, 300, Blank.BLACK, 0.0))
    }

    @Test fun pauseStartsTheCountAgain() {
        val judge = Judge()
        assertNull(judge.feed(0, 12, Blank.BLACK, 0.0))
        judge.interrupted()
        assertNull(judge.feed(300, 312, Blank.BLACK, 0.0))
        assertEquals(312 to Reason.BLACK, judge.feed(312, 400, Blank.BLACK, 0.0))
    }

    private val w = 160
    private val h = 96
    private fun image(color: (Int, Int) -> Int) = IntArray(w * h) { color(it % w, it / w) }
    private val desktop = 0xff3a6ea5.toInt()
    private val black = 0xff000000.toInt()

    @Test fun findsTheEmptyWindow() {
        assertEquals(Blank.BLACK, DDrawWatch.blankPicture(image { _, _ -> black }, w, h))
        assertEquals(Blank.WHITE, DDrawWatch.blankPicture(image { _, _ -> -1 }, w, h))
        // 1280x701 below a menu bar
        assertEquals(Blank.BLACK, DDrawWatch.blankPicture(image { _, y -> if (y < 3) -0x101010 else black }, w, h))
        // 800x600 with title bar on a 1280x720 desktop, not centred
        assertEquals(Blank.BLACK, DDrawWatch.blankPicture(image { x, y -> if (x < 100 && y in 4 until 84) black else desktop }, w, h))
    }

    @Test fun picturesAreNotEmpty() {
        assertNull(DDrawWatch.blankPicture(image { x, y -> if ((x / 8 + y / 8) % 2 == 0) black else desktop }, w, h))
        assertNull(DDrawWatch.blankPicture(image { _, _ -> desktop }, w, h))
        // Two lines of text in the middle of a black screen
        assertNull(DDrawWatch.blankPicture(image { x, y -> if (y in 44..52 && x in 30..130 && (x + y) % 3 == 0) -1 else black }, w, h))
        // 4:3 picture between black bars
        assertNull(DDrawWatch.blankPicture(image { x, y -> if (x in 20 until 140) desktop + y else black }, w, h))
    }

    @Test fun readsTheMemoryMap() {
        val maps = folder.newFile().apply {
            writeText("""
                7bb20000-7bb21000 r--p 00000000 fe:00 1664671   /data/x/lib/wine/i386-windows/ddraw.dll
                7bb21000-7bb95000 r-xp 00001000 fe:00 1664671   /data/x/lib/wine/i386-windows/ddraw.dll
                7a000000-7a001000 r--p 00000000 fe:00 1664672   /data/x/drive_c/windows/syswow64/D3D9.dll
                79000000-79001000 r--p 00000000 fe:00 1664673   /data/x/drive_c/windows/syswow64/myddraw.dll.bak
                78000000-78001000 rw-p 00000000 00:00 0
            """.trimIndent())
        }
        assertEquals(setOf("ddraw", "d3d9"), DDrawWatch.loadedGraphics(maps))
        assertEquals(emptySet<String>(), DDrawWatch.loadedGraphics(java.io.File(folder.root, "gone")))
    }

    @Test fun messageBoxesAboutDirectDraw() {
        val line = """0024:trace:msgbox:MSGBOX_OnInit L"DirectDraw\306e\521d\671f\5316\306b\5931\6557\3057\307e\3057\305f""""
        assertTrue(DDrawWatch.isAboutDirectDraw(VnLogText.wideString(line)!!))
        assertFalse(DDrawWatch.isAboutDirectDraw("DirectX 9 is required"))
    }

    @Test fun wrapperConfig() {
        assertEquals("none", DDrawAdvisor.wrapperIn("version=2.3.1,csmt=3"))
        assertEquals("none", DDrawAdvisor.wrapperIn("version=2.3.1,ddrawrapper=wined3d"))
        assertEquals("dd7to9", DDrawAdvisor.wrapperIn("version=2.3.1,ddrawrapper=dd7to9,csmt=3"))
        assertEquals("version=2.3.1,csmt=3,ddrawrapper=d7vk", DDrawAdvisor.withWrapper("version=2.3.1,ddrawrapper=none,csmt=3", "d7vk"))
    }

    @Test fun offersWhatHasNotFailedYet() {
        assertEquals(listOf("cnc-ddraw", "dd7to9", "d7vk") to 0, DDrawAdvisor.choices("none", setOf("none")))
        assertEquals(listOf("dd7to9", "d7vk", "none") to 0, DDrawAdvisor.choices("cnc-ddraw", setOf("none", "cnc-ddraw")))
        assertEquals(listOf("cnc-ddraw", "d7vk", "none") to 1, DDrawAdvisor.choices("dd7to9", setOf("none", "cnc-ddraw", "dd7to9")))
        assertEquals(listOf("cnc-ddraw", "dd7to9", "none") to 0, DDrawAdvisor.choices("d7vk", setOf("none", "cnc-ddraw", "dd7to9", "d7vk")))
    }
}
