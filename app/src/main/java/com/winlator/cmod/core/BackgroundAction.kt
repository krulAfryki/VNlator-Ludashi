package com.winlator.cmod.core

import android.os.Handler
import android.os.Looper
import java.util.function.Consumer
import java.util.function.Supplier

/**
 * One background job at a time for the whole process, so that it survives a screen that is recreated. The result goes
 * to the screen that is attached when the job ends, or waits for the next one. Call everything from the main thread.
 */
class BackgroundAction(private val name: String) {
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var result: String? = null
    private var screen: Consumer<String>? = null

    /** False when the job is already running. */
    fun start(work: Supplier<String>): Boolean {
        if (running) return false
        running = true
        result = null
        Thread({
            val text = try { work.get() } catch (e: RuntimeException) { e.message ?: e.javaClass.simpleName }
            main.post {
                running = false
                result = text
                deliver()
            }
        }, name).start()
        return true
    }

    fun attach(screen: Consumer<String>) {
        this.screen = screen
        deliver()
    }

    fun detach() {
        screen = null
    }

    private fun deliver() {
        val target = screen ?: return
        val text = result ?: return
        result = null
        target.accept(text)
    }

    companion object {
        /** Settings → "Update Wine patches, WoWBox64 & VN Probe": two downloads would write the same staging folder. */
        @JvmField val patchUpdate = BackgroundAction("VnPatchUpdate")
    }
}
