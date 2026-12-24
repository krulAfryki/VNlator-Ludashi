package com.winlator.cmod.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingGesturesTest {
    private val events = ArrayList<String>()
    private val off = HashSet<ReadingSlot>(listOf(ReadingSlot.EDGE_UP, ReadingSlot.EDGE_DOWN))

    private fun recogniser(continuous: Boolean = true) = ReadingGestures(16f, 100f, 60f, object : ReadingGestures.Listener {
        override fun hasAction(slot: ReadingSlot) = slot !in off
        override fun gesture(slot: ReadingSlot) { events.add(slot.name) }
        override fun hold(slot: ReadingSlot) { events.add("hold ${slot.name}") }
        override fun release(slot: ReadingSlot) { events.add("release ${slot.name}") }
    }).also { it.continuous = continuous; it.width = 2000f }

    @Test fun aTapIsNeverClaimed() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        assertFalse(g.claimed)
        g.move(0, 505f, 508f, 40)
        g.up(0, 505f, 508f, 90)
        assertFalse(g.claimed)
        assertFalse(g.longPressDue(500))
        assertEquals(emptyList<String>(), events)
    }

    @Test fun aSwipeDownScrollsOneStepPerDistance() {
        val g = recogniser()
        g.down(0, 500f, 100f, 0)
        g.move(0, 505f, 150f, 20)
        assertFalse("too short to be a swipe", g.claimed)
        g.move(0, 505f, 230f, 40)
        assertTrue(g.claimed)
        g.move(0, 510f, 440f, 200)
        g.up(0, 510f, 440f, 900)
        assertEquals(List(3) { "SWIPE_DOWN" }, events)
    }

    @Test fun aSidewaysDragStaysAnOrdinaryTouch() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        g.move(0, 800f, 640f, 100)
        g.up(0, 900f, 650f, 200)
        assertFalse(g.claimed)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun trackpadModeOnlyTakesAQuickFlick() {
        val slow = recogniser(continuous = false)
        slow.down(0, 500f, 800f, 0)
        slow.move(0, 500f, 600f, 300)
        slow.up(0, 500f, 300f, 900)
        assertEquals(emptyList<String>(), events)
        val quick = recogniser(continuous = false)
        quick.down(0, 500f, 800f, 0)
        quick.move(0, 500f, 600f, 60)
        assertFalse(quick.claimed)
        quick.up(0, 500f, 300f, 150)
        assertTrue(quick.claimed)
        assertEquals(listOf("SWIPE_UP"), events)
    }

    @Test fun longPressHoldsUntilTheFingerLifts() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        assertFalse(g.longPressDue(200))
        assertTrue(g.longPressDue(450))
        assertTrue(g.claimed)
        g.move(0, 900f, 900f, 600)
        g.up(0, 900f, 900f, 2000)
        assertEquals(listOf("hold LONG_PRESS", "release LONG_PRESS"), events)
    }

    @Test fun noLongPressAfterMovingOrWithoutAnAction() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        g.move(0, 540f, 500f, 100)
        assertFalse(g.longPressDue(500))
        off.add(ReadingSlot.LONG_PRESS)
        val none = recogniser()
        none.down(0, 500f, 500f, 0)
        assertFalse(none.longPressDue(500))
        assertFalse(none.claimed)
    }

    @Test fun twoFingerTapFiresOnce() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        g.down(1, 700f, 500f, 20)
        assertTrue(g.claimed)
        g.up(0, 500f, 500f, 100)
        g.up(1, 700f, 505f, 120)
        assertEquals(listOf("TWO_TAP"), events)
    }

    @Test fun twoFingerSwipeDownIsNotATap() {
        val g = recogniser()
        g.down(0, 500f, 100f, 0)
        g.down(1, 700f, 100f, 10)
        g.move(0, 500f, 300f, 60)
        g.move(1, 700f, 300f, 60)
        g.move(0, 500f, 400f, 90)
        g.move(1, 700f, 400f, 90)
        g.up(0, 500f, 400f, 120)
        g.up(1, 700f, 400f, 130)
        assertEquals(listOf("TWO_SWIPE_DOWN"), events)
    }

    @Test fun aPinchDoesNothing() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        g.down(1, 500f, 600f, 10)
        g.move(0, 500f, 300f, 60)
        g.move(1, 500f, 800f, 60)
        g.up(0, 500f, 300f, 100)
        g.up(1, 500f, 800f, 100)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun fourFingersAreLeftToTheApp() {
        val g = recogniser()
        for (i in 0..3) g.down(i, 200f * i + 100, 500f, i.toLong())
        assertFalse(g.claimed)
        for (i in 0..3) g.up(i, 200f * i + 100, 500f, 100)
        assertEquals(emptyList<String>(), events)
    }

    @Test fun edgeSwipeHasItsOwnActionWhenSet() {
        val plain = recogniser()
        plain.down(0, 1990f, 100f, 0)
        plain.up(0, 1990f, 220f, 100)
        assertEquals(listOf("SWIPE_DOWN"), events)
        events.clear()
        off.clear()
        val g = recogniser(continuous = false)
        g.down(0, 20f, 600f, 0)
        g.move(0, 20f, 480f, 500)
        g.up(0, 20f, 480f, 900)
        assertEquals(listOf("EDGE_UP"), events)
    }

    @Test fun aTakenAwayTouchLetsGoOfTheHeldKey() {
        val g = recogniser()
        g.down(0, 500f, 500f, 0)
        g.longPressDue(600)
        g.cancel()
        assertEquals(listOf("hold LONG_PRESS", "release LONG_PRESS"), events)
        assertFalse(g.claimed)
    }
}
