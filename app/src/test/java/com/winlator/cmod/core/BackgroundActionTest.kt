package com.winlator.cmod.core

import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The update button: one download at a time, and the result reaches the screen that replaced the one that asked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class BackgroundActionTest {
    private fun idleUntil(done: () -> Boolean) {
        for (i in 0 until 100) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(20)
        }
    }

    @Test fun aSecondTapDoesNotStartASecondDownload() {
        val action = BackgroundAction("test")
        val gate = CountDownLatch(1)
        val runs = AtomicInteger()
        val work = { runs.incrementAndGet(); gate.await(5, TimeUnit.SECONDS); "done" }
        assertTrue(action.start(work))
        assertFalse(action.start(work))
        val seen = ArrayList<String>()
        action.attach { seen.add(it) }
        gate.countDown()
        idleUntil { seen.isNotEmpty() }
        assertEquals(listOf("done"), seen)
        assertEquals(1, runs.get())
        assertTrue(action.start { "again" })
    }

    @Test fun theResultWaitsForTheNextScreenAndIsShownOnce() {
        val action = BackgroundAction("test")
        val gate = CountDownLatch(1)
        val seen = ArrayList<String>()
        action.attach { seen.add("old $it") }
        action.start { gate.await(5, TimeUnit.SECONDS); "done" }
        action.detach()
        gate.countDown()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(seen.isEmpty())
        action.attach { seen.add("new $it") }
        action.detach()
        action.attach { seen.add("third $it") }
        assertEquals(listOf("new done"), seen)
    }
}
