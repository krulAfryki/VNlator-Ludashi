package com.winlator.cmod.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestHelperTest {
    @Test fun helpersOfTheWindowsFolder() {
        assertTrue(GuestScheduler.isHelper("services", "C:\\windows\\system32\\services.exe", "game"))
        assertTrue(GuestScheduler.isHelper("explorer", "C:\\Windows\\explorer.exe", null))
        assertTrue(GuestScheduler.isHelper("vnclip", "C:\\vnprobe\\vnclip.exe", "game"))
        // A game may bring a program of the same name; Wine's own stays a helper.
        assertTrue(GuestScheduler.isHelper("start", "C:\\windows\\system32\\start.exe", "start"))
    }

    @Test fun launchersOfAGameAreNoHelpers() {
        assertFalse(GuestScheduler.isHelper("start", "D:\\Games\\VN\\Start.exe", "start"))
        assertFalse(GuestScheduler.isHelper("services", "D:\\Games\\VN\\services.exe", "other"))
        assertFalse(GuestScheduler.isHelper("start", "Start.exe", "start"))
        assertFalse(GuestScheduler.isHelper("start", null, "start"))
    }

    @Test fun withoutAPathTheNameDecides() {
        assertTrue(GuestScheduler.isHelper("winhandler", "winhandler.exe", "game"))
        assertTrue(GuestScheduler.isHelper("rundll32", null, null))
        assertFalse(GuestScheduler.isHelper("game", "game.exe", "game"))
        assertFalse(GuestScheduler.isHelper("explorers", null, null))
    }
}
