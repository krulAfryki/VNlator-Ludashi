package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The log reader must keep up: a game waits while its output is handled. Lines are shaped like Wine's, with made-up values. */
class VnLogSpeedTest {
    private val lines = ArrayList<String>().apply {
        var i = 0
        while (size < 100_000) {
            val h = Integer.toHexString(i * 977 + 4096)
            val p = "761.${100 + i % 900}:0020:0024:"
            add("${p}trace:quartz:filter_inner_Release $h decreasing refcount to ${i % 7}.")
            add("${p}warn:d3d:wined3d_output_get_raster_status Failed to get raster status, hr 0x8876086a.")
            add("${p}trace:reg:NtOpenKeyEx (0x38,L\"CLSID\\\\{4315d437-5b8c-11d0-bd3b-00a0c911ce86}\",20019,${h.uppercase()})")
            add("${p}trace:seh:RtlUnwindEx x16=00000000$h x17=0000007ffd$h x18=000000000021f000 x19=$h")
            add("${p}trace:x11drv:client_surface_update_offscreen $h offscreen 1")
            i++
        }
    }

    /** Lines per second once every message has used up its repeats, best of [ROUNDS]. */
    private fun speed(handle: (String) -> Unit): Long {
        lines.forEach(handle)
        var best = 0L
        repeat(ROUNDS) {
            val started = System.nanoTime()
            lines.forEach(handle)
            best = maxOf(best, (lines.size * 1e9 / (System.nanoTime() - started)).toLong())
        }
        return best
    }

    @Test fun suppressedLinesAreCheap() {
        // The clock stands still: no budget refills, so after the first pass everything is suppressed.
        val old = OldVnLogFilter { 0 }
        val oldSummary = VnLogSummary { 0 }
        // Every line also went to these detectors (and, with more switches on, to more).
        val detectors = listOf<Callback<String>>(MissingRuntime.Detector {}, CrashWatch { 0 }, GameMessage { 0 },
            ScreenAdvisor.Detector { _, _ -> })
        val before = speed { line -> detectors.forEach { it.call(line) }; oldSummary.observe(line); old.accept(line) }
        val filter = VnLogFilter { 0 }
        val summary = VnLogSummary { 0 }
        val after = speed { if (!filter.drop(it)) { summary.observe(it); filter.accept(it) } }
        println("SPEED suppressed lines/s: before $before, after $after (${"%.1f".format(after.toDouble() / before)}x)")
        assertEquals(old.written, filter.written)
        assertEquals(old.suppressed, filter.suppressed)
        // Generous, as build machines differ and share their cores.
        assertTrue("$before before, $after after", after > before * 3 && after > 300_000)
    }

    private companion object {
        const val ROUNDS = 8
    }
}
