package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Test

class StartPhasesTest {
    private var time = 1000L
    private val lines = ArrayList<String>()
    private val phases = StartPhases(1000, { time }) { lines.add(it) }

    private fun after(ms: Long) { time += ms }

    @Test fun reportsStepsThenWindowAndPictureOnce() {
        after(120); phases.mark("open")
        after(30); phases.mark("setup")
        after(500); phases.exec("wine")
        after(900); phases.picture(); phases.picture()
        after(1100); phases.window()
        after(50); phases.window(); phases.mark("late"); phases.exec("again")
        assertEquals(listOf(
            "[start] phases: Wine started after 650 ms (ms per step: open 120, setup 30, wine 500)",
            "[start] phases: first picture after 1550 ms (900 ms after Wine started)",
            "[start] phases: first game window after 2650 ms (2000 ms after Wine started)"), lines)
    }

    @Test fun tapIsThePauseOfTheStartingScreenOnlyWhenRecent() {
        assertEquals(9000, StartPhases.tapTime(9000, 9400))
        assertEquals(20000, StartPhases.tapTime(9000, 20000))
        assertEquals(500, StartPhases.tapTime(0, 500))
    }
}
