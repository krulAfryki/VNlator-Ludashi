package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpinWatchTest {
    /** Seconds until a hang is seen, or -1. [cpu] in percent, [waits] in five seconds. */
    private fun hang(cpu: Int, waits: Int, still: (Int) -> Boolean = { true }): Int {
        val judge = SpinWatch.Judge()
        for (s in 0..200 step 5)
            if (judge.sample(1000L * s, mapOf(7 to SpinWatch.Use(cpu * s.toLong(), waits * s / 5L), 8 to SpinWatch.Use(s.toLong(), s * 60L)), still(s))) return s
        return -1
    }

    @Test fun anEndlessLoopIsSeen() {
        assertEquals(40, hang(99, 0))
        // Other programs take a part of the core.
        assertTrue(hang(80, 1) > 0)
    }

    @Test fun loadingWaitingAndPlayingAreNot() {
        assertEquals("reads files", -1, hang(99, 400))
        assertEquals("asks for messages", -1, hang(95, 5))
        assertEquals("idle", -1, hang(1, 0))
        assertEquals("draws", -1, hang(99, 0) { it % 30 != 0 })
        assertEquals("from the last new picture on", 80, hang(99, 0) { it > 40 })
    }

    @Test fun aPauseStartsAnew() {
        val judge = SpinWatch.Judge()
        for (s in 0..35 step 5) assertFalse(judge.sample(1000L * s, mapOf(7 to SpinWatch.Use(100L * s, 0)), true))
        judge.interrupted()
        for (s in 40..75 step 5) assertFalse(judge.sample(1000L * s, mapOf(7 to SpinWatch.Use(100L * s, 0)), true))
        assertTrue(judge.sample(80_000, mapOf(7 to SpinWatch.Use(8000, 0)), true))
    }

    @Test fun thePointerDoesNotCount() {
        val a = IntArray(1000)
        assertTrue(SpinWatch.same(a, a.copyOf().also { it.fill(1, 0, 19) }))
        assertFalse(SpinWatch.same(a, a.copyOf().also { it.fill(1, 0, 40) }))
    }

    @Test fun readsTheKernelsCounters() {
        val tasks = File("/proc/self/task")
        if (!tasks.isDirectory) return
        val threads = SpinWatch.read(tasks).toMap()
        assertTrue(threads.isNotEmpty() && threads.values.any { it.waits > 0 })
    }
}
