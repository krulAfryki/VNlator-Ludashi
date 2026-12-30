package com.winlator.cmod.core

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock

/**
 * How long a game start takes, step by step, in the game log: "[start] phases: ..." once when Wine has been started,
 * then when the first window and the first picture appear. With logs off the lines go nowhere.
 */
class StartPhases(private val tap: Long, private val clock: () -> Long, private val emit: (String) -> Unit) {
    private val steps = StringBuilder()
    private var last = tap
    private var execAt = 0L
    private var window = false
    private var picture = false

    /** Ends the step that began at the previous mark. */
    @Synchronized
    fun mark(step: String) {
        if (execAt != 0L) return
        val now = clock()
        if (steps.isNotEmpty()) steps.append(", ")
        steps.append(step).append(' ').append(now - last)
        last = now
    }

    /** The last step: Wine has been started. */
    @Synchronized
    fun exec(step: String) {
        if (execAt != 0L) return
        mark(step)
        execAt = last
        emit("[start] phases: Wine started after ${execAt - tap} ms (ms per step: $steps)")
    }

    @Synchronized
    fun window() {
        if (window) return
        window = true
        emit("[start] phases: first game window after ${since()}")
    }

    /** The X server has something to show, so the loading screen goes: may be before the game's own window. */
    @Synchronized
    fun picture() {
        if (picture) return
        picture = true
        emit("[start] phases: first picture after ${since()}")
    }

    private fun since(): String {
        val now = clock()
        return "${now - tap} ms" + if (execAt != 0L) " (${now - execAt} ms after Wine started)" else ""
    }

    companion object {
        private const val TAP_WINDOW_MS = 3000L
        @Volatile private var lastPause = 0L

        /** The screen that starts a game is paused right after the tap: this serves every place that can start one. */
        @JvmStatic
        fun install(app: Application) {
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityPaused(activity: Activity) { lastPause = SystemClock.elapsedRealtime() }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }

        /** The time of the tap, or [now] when the game was started from outside the app. */
        @JvmStatic
        fun tapTime(pausedAt: Long, now: Long): Long = if (pausedAt > 0 && now - pausedAt in 0..TAP_WINDOW_MS) pausedAt else now

        /** For the start of the game screen; its first step is "open" (tap until here). */
        @JvmStatic
        fun begin(): StartPhases {
            val now = SystemClock.elapsedRealtime()
            return StartPhases(tapTime(lastPause, now), SystemClock::elapsedRealtime, ProcessHelper::emitDebugLine)
                .apply { mark("open") }
        }
    }
}
