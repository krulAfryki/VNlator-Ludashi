// SPDX-License-Identifier: GPL-3.0-only

package com.winlator.cmod.widget.gpu

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.winlator.cmod.core.CrashReports
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Read-only Adreno fallback. No GPU commands, frequency probing, or clock changes. */
object KgslLoadFallback {
    private const val RETRY_MS = 30_000L
    private const val IDLE_CLOSE_MS = 5_000L
    private val eligible by lazy { File("/dev/kgsl-3d0").exists() }
    private var reader: KgslBusy.Reader? = null
    private var load: MemstoreLoad? = null
    private var retryAt = 0L
    private var lastAsk = 0L
    private var worker: ScheduledExecutorService? = null
    private var idleCheck: ScheduledFuture<*>? = null

    private const val STARTED = "started"
    private const val OFF = "off"
    private const val TRUST_MS = 20_000L
    private var off: Boolean? = null
    private var startedAt = 0L
    private var marks: SharedPreferences? = null

    /** The app died in native code within 20 s after this reader started: leave it off on this phone. */
    private fun checkLastRun(context: Context, prefs: SharedPreferences): Boolean {
        if (prefs.getBoolean(OFF, false)) return true
        val started = prefs.getLong(STARTED, 0)
        if (started == 0L) return false
        val crashed = CrashReports.nativeCrashSince(context, started)
        prefs.edit().remove(STARTED).putBoolean(OFF, crashed).commit()
        if (crashed) KgslBusy.status = "off: the app crashed while it was starting"
        return crashed
    }

    /** Called on the HUD stats thread only after its sysfs candidates failed. */
    @JvmStatic @Synchronized fun busyPercent(context: Context): Int? {
        if (!eligible) return null
        val now = SystemClock.elapsedRealtime()
        val prefs = context.getSharedPreferences("hud_gpu_reader", Context.MODE_PRIVATE)
        marks = prefs
        val blocked = off ?: checkLastRun(context, prefs).also { off = it }
        if (blocked) return null
        lastAsk = now
        if (reader == null) {
            if (now < retryAt) return null
            // On disk before the driver is touched: a crash in native code leaves it behind.
            prefs.edit().putLong(STARTED, System.currentTimeMillis()).commit()
            startedAt = now
            val opened = KgslBusy.open()
            if (opened == null) {
                retryAt = now + RETRY_MS
                return null
            }
            reader = opened
            load = MemstoreLoad(1_000L)
        }
        if (idleCheck == null) {
            val executor = worker ?: Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "hud-gpu-idle").apply { isDaemon = true }
            }.also { worker = it }
            idleCheck = executor.scheduleWithFixedDelay(::closeWhenIdle, 1, 1, TimeUnit.SECONDS)
        }
        val current = reader ?: return null
        val window = load ?: return null
        current.run(true)
        if (startedAt != 0L && now - startedAt > TRUST_MS) {
            startedAt = 0L
            prefs.edit().remove(STARTED).apply()
        }
        val value = window.percent(now, current.counts())
        if (window.failed()) {
            KgslBusy.status = "timestamps did not move; retry in 30 seconds"
            stop()
            retryAt = now + RETRY_MS
            return null
        }
        return value
    }

    /** Stop on HUD/metric hide; the watchdog also handles callers disappearing unexpectedly. */
    @JvmStatic @Synchronized fun stop() {
        reader?.close()
        reader = null
        // Closed without a crash.
        if (startedAt != 0L) marks?.edit()?.remove(STARTED)?.apply()
        startedAt = 0L
        load = null
        idleCheck?.cancel(false)
        idleCheck = null
        worker?.shutdown()
        worker = null
    }

    @Synchronized private fun closeWhenIdle() {
        if (SystemClock.elapsedRealtime() - lastAsk >= IDLE_CLOSE_MS) stop()
    }
}
