package com.winlator.cmod

import android.view.Choreographer

/**
 * Compose has one drawing queue per process. A test that ends with work in it leaves the queue "scheduled", but Robolectric
 * throws the wake-up away between tests, so the next test in this process is never drawn. Call this before drawing.
 */
object ComposeQueue {
    fun wake() {
        val type = Class.forName("androidx.compose.ui.platform.AndroidUiDispatcher")
        val companion = type.getDeclaredField("Companion").get(null)
        val main = companion.javaClass.getMethod("getMain").invoke(companion) as kotlin.coroutines.CoroutineContext
        val queue = main.fold(null as Any?) { found, part -> if (type.isInstance(part)) part else found }!!
        val callback = type.getDeclaredField("dispatchCallback").apply { isAccessible = true }.get(queue)
        (callback as Runnable).run()
        (callback as Choreographer.FrameCallback).doFrame(System.nanoTime())
    }
}
