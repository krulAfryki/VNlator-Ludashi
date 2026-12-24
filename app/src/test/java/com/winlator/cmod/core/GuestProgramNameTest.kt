package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestProgramNameTest {
    @Test fun namesOfWindowsPrograms() {
        assertEquals("game.exe", GuestScheduler.programName("D:\\VN\\Game.EXE", "Game.EXE"))
        // Wine's crash handler is started as "winedbg --auto <pid> <event>".
        assertEquals("winedbg.exe", GuestScheduler.programName("winedbg", "winedbg.exe"))
        assertEquals("winedbg.exe", GuestScheduler.programName("winedbg", null))
        assertEquals("explorer.exe", GuestScheduler.programName("C:\\windows\\system32\\explorer", ""))
        // Without the extension, recognised by the thread name.
        assertEquals("setup.exe", GuestScheduler.programName("setup", "setup.exe"))
        assertNull(GuestScheduler.programName("/usr/bin/wineserver", "wineserver"))
        assertNull(GuestScheduler.programName("sh", "sh"))
        assertNull(GuestScheduler.programName(null, "x"))
    }

    @Test fun theSuitesProgramsAreNotTheGame() {
        assertEquals(true, GuestScheduler.isHelper("probe", "C:\\vnsuite\\probe.exe", "game"))
        assertEquals(false, GuestScheduler.isHelper("probe", "D:\\games\\probe.exe", "game"))
    }
}
