package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashWatchTest {
    private val fault = "wine: Unhandled page fault on read access to 0000011B at address 00406AC6 (thread 0024), starting debugger..."

    @Test fun namesTheKindOfCrash() {
        assertEquals(CrashWatch.Kind.MEMORY, CrashWatch.kindOf(fault))
        assertEquals(CrashWatch.Kind.INVALID_PARAMETER,
            CrashWatch.kindOf("wine: Unhandled exception 0xc0000417 in thread 24 at address 7B00F5A2 (thread 0024), starting debugger..."))
        assertEquals(CrashWatch.Kind.INSTRUCTION, CrashWatch.kindOf("wine: Unhandled privileged instruction at address 00401000 (thread 0024), starting debugger..."))
        assertEquals(CrashWatch.Kind.OTHER, CrashWatch.kindOf("wine: Unhandled division by zero at address 00401000 (thread 0024), starting debugger..."))
        assertNull(CrashWatch.kindOf("0024:trace:msgbox:MessageBoxIndirectW L\"Unhandled exception\""))
        assertNull(CrashWatch.kindOf("err:module:import_dll Library x.dll not found"))
    }

    @Test fun onlyACrashAtTheEndCounts() {
        var now = 0L
        val watch = CrashWatch { now }
        assertNull(watch.atEnd())
        watch.call(fault)
        now = CrashWatch.RECENT_MS
        assertEquals(CrashWatch.Kind.MEMORY, watch.atEnd())
        now++
        assertNull(watch.atEnd())
        assertTrue(LastSession.isWorthTelling(3_600_000, null, CrashWatch.Kind.MEMORY))
        assertFalse(LastSession.isWorthTelling(3_600_000, null))
    }
}
