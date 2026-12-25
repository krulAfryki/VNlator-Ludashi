package com.winlator.cmod.core

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.io.File
import java.io.IOException

/**
 * Notices a game that hangs in an endless loop while its window is open, without any log switched on: one thread
 * computes all the time and never waits for anything (file, timer, message, another thread), and the picture stands
 * still. A game that loads slowly reads files, and one that waits for the reader asks Windows for messages; both
 * make the thread wait again and again. Reports once.
 */
class SpinWatch(private val host: DDrawWatch.Host, private val onHang: Runnable) {
    /** One thread: CPU time in clock ticks and how often it gave up the CPU by itself. */
    data class Use(val ticks: Long, val waits: Long)

    /** Decides from one sample every few seconds. No Android code. */
    class Judge {
        private var before = emptyMap<Int, Use>()
        private var beforeMs = 0L
        private val since = HashMap<Int, Long>()
        private var pictureSince = -1L

        /** The game is not on screen, or could not be measured. */
        fun interrupted() { before = emptyMap(); since.clear(); pictureSince = -1 }

        /** True when a thread has been spinning in front of a still picture for [HANG_MS]. */
        fun sample(nowMs: Long, threads: Map<Int, Use>, still: Boolean): Boolean {
            val span = nowMs - beforeMs
            val old = before
            before = threads
            val from = beforeMs
            beforeMs = nowMs
            if (!still || pictureSince < 0) pictureSince = nowMs
            if (old.isEmpty() || span <= 0) return false
            val spinning = threads.filter { (tid, use) ->
                val last = old[tid]
                last != null && use.waits - last.waits <= 1 && (use.ticks - last.ticks) * 1000.0 / TICKS >= span * 0.7
            }.keys
            since.keys.retainAll(spinning)
            for (tid in spinning) since.putIfAbsent(tid, from)
            return since.values.any { nowMs - maxOf(it, pictureSince) >= HANG_MS }
        }
    }

    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        Thread(::run, "VnSpinWatch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun stop() { running = false }

    private fun run() {
        val judge = Judge()
        val thread = HandlerThread("VnSpinPicture").apply { start() }
        val handler = Handler(thread.looper)
        val small = Bitmap.createBitmap(160, 96, Bitmap.Config.ARGB_8888)
        var last: IntArray? = null
        try {
            while (running) {
                Thread.sleep(INTERVAL_MS)
                if (!host.isWatchable()) { judge.interrupted(); last = null; continue }
                val threads = GuestScheduler.guestProcesses().keys.flatMap { read(File("/proc/$it/task")) }.toMap()
                val pixels = DDrawWatch.picture(host, small, handler)
                if (pixels == null || !host.isWatchable()) { judge.interrupted(); last = null; continue }
                val still = last?.let { same(it, pixels) } == true
                last = pixels
                if (judge.sample(SystemClock.elapsedRealtime(), threads, still)) {
                    ProcessHelper.emitDebugLine("[start] endless loop: a thread computes without a pause and the picture stands still")
                    onHang.run()
                    return
                }
            }
        } catch (e: InterruptedException) {
            // stopped
        } finally {
            thread.quitSafely()
        }
    }

    companion object {
        private const val INTERVAL_MS = 5_000L
        const val HANG_MS = 40_000L
        private const val TICKS = 100

        /** Still but for the pointer: less than one pixel in fifty differs. */
        fun same(a: IntArray, b: IntArray): Boolean = a.size == b.size && a.indices.count { a[it] != b[it] } * 50 < a.size

        /** The threads below a /proc/<pid>/task folder. */
        fun read(tasks: File): List<Pair<Int, Use>> = tasks.listFiles().orEmpty().mapNotNull { task ->
            try {
                val stat = VnLogProc.parseStat(File(task, "stat").readText(), "") ?: return@mapNotNull null
                val waits = File(task, "status").useLines { lines ->
                    lines.firstOrNull { it.startsWith("voluntary_ctxt_switches:") }?.substringAfter(':')?.trim()?.toLongOrNull()
                } ?: return@mapNotNull null
                stat.tid to Use(stat.ticks, waits)
            } catch (e: IOException) { null } // the thread ended
        }
    }
}
