package com.winlator.cmod.core

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import com.winlator.cmod.widget.XServerRendererView
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Notices a DirectDraw game that does not work, without any log switched on: it looks at which programs have a
 * ddraw.dll loaded, at the picture (a small copy every few seconds) and at the CPU use. Only reports; the popup and
 * the choice of a wrapper are the activity's business ([DDrawAdvisor]). [wrapperActive]: a wrapper is already in use.
 */
class DDrawWatch(private val host: Host, private val wrapperActive: Boolean) {
    interface Host {
        /** False while the game is paused, in the background or covered by a menu or popup. */
        fun isWatchable(): Boolean
        fun rendererView(): XServerRendererView?
        /** Whether the game covers only a part of that view. */
        fun isLetterboxed(): Boolean
        /** When the user last touched the screen or pressed a key (SystemClock.elapsedRealtime), -1 if never. */
        fun lastInputTime(): Long
        fun onFailure(reason: Reason)
    }

    enum class Reason { BLACK, WHITE, HANG, ERRORS, MESSAGE }

    /** What the picture showed: [blank] is the colour that fills most of it, or null. */
    enum class Blank { BLACK, WHITE }

    /**
     * Decides from one sample every few seconds. [cpu] is in percent of one core. No Android code.
     *
     * A game that has not shown anything yet is judged by its picture alone. Afterwards an empty picture is normal
     * (a pause in the story on black), so the game must also have stopped doing anything, and have ignored a tap or
     * key press: a game that waits for the reader changes its picture when it gets one.
     */
    class Judge {
        private var pictureSeen = false
        private var lastBlank: Blank? = null
        private var blankSince = -1L
        private var idleSince = -1L
        private var errors = 0
        private var done = false

        @Synchronized fun error() { errors++ }

        /** The game is not on screen: what was measured so far no longer counts as continuous. */
        @Synchronized fun interrupted() { blankSince = -1; idleSince = -1 }

        /**
         * [otherGraphics]: the program also has Direct3D 8/9/10/11 loaded and may draw with that. [changed]: the
         * picture differs from the sample before. [inputMs]: when the user last gave input, -1 if never.
         */
        @Synchronized fun sample(nowMs: Long, picture: Blank?, cpu: Double, otherGraphics: Boolean,
                                 changed: Boolean = false, inputMs: Long = -1): Reason? {
            if (done) return null
            // Drawing on an empty picture (text on black) shows that the game's output works.
            if (picture == null || changed && picture == lastBlank) pictureSeen = true
            lastBlank = picture
            if (picture == null) blankSince = -1 else if (blankSince < 0 || changed) blankSince = nowMs
            if (cpu >= IDLE_PERCENT) idleSince = -1 else if (idleSince < 0) idleSince = nowMs
            val blank = if (blankSince < 0) -1 else nowMs - blankSince
            val idle = if (idleSince < 0) -1 else nowMs - idleSince
            val stuck = minOf(blank, idle)
            // Input that had time to show an effect and did not.
            val ignored = blankSince >= 0 && inputMs > blankSince && nowMs - inputMs >= ANSWER_MS
            val reason = when {
                blank < 0 -> null
                errors > 0 && blank >= 6_000 && (!pictureSeen || ignored) -> Reason.ERRORS
                pictureSeen || otherGraphics -> if (stuck >= 24_000 && ignored) Reason.HANG else null
                stuck >= 12_000 || blank >= 24_000 -> if (picture == Blank.WHITE) Reason.WHITE else Reason.BLACK
                else -> null
            }
            if (reason != null) done = true
            return reason
        }
    }

    private val judge = Judge()
    private val proc = VnLogProc()
    @Volatile private var running = false

    /** True once a program of this session had DirectDraw loaded. */
    @Volatile var loaded = false
        private set

    fun start() {
        if (running) return
        running = true
        Thread(::run, "VnDDrawWatch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun stop() { running = false }

    /** Reads Wine's output; called for every line. */
    fun onLine(line: String) {
        if (line.contains("err:ddraw:")) judge.error()
        else if (line.contains(":msgbox:")) {
            if (isAboutDirectDraw(VnLogText.wideString(line) ?: return)) report(Reason.MESSAGE)
        }
    }

    private fun report(reason: Reason) {
        ProcessHelper.emitDebugLine("[ddraw] possible DirectDraw failure: $reason")
        host.onFailure(reason)
    }

    private fun run() {
        val begin = SystemClock.elapsedRealtime()
        val thread = HandlerThread("VnDDrawPicture").apply { start() }
        val handler = Handler(thread.looper)
        val small = Bitmap.createBitmap(COLUMNS * 4, ROWS * 4, Bitmap.Config.ARGB_8888)
        var before = emptyMap<Int, Long>()
        var beforeTime = 0L
        var lastPixels: IntArray? = null
        try {
            while (running && SystemClock.elapsedRealtime() - begin < WATCH_MS) {
                // Quick until DirectDraw is there: a game that fails may be gone after a moment. After the first
                // minute the game most likely draws with something else, and reading memory maps every second is waste.
                Thread.sleep(if (loaded || SystemClock.elapsedRealtime() - begin > QUICK_MS) INTERVAL_MS else 1000L)
                if (!host.isWatchable()) { judge.interrupted(); before = emptyMap(); lastPixels = null; continue }
                var other = false
                val users = GuestScheduler.guestProcesses().keys.filter { pid ->
                    val dlls = loadedGraphics(File("/proc/$pid/maps"))
                    if ("ddraw" in dlls && dlls.size > 1) other = true
                    "ddraw" in dlls
                }
                if (users.isEmpty()) { judge.interrupted(); before = emptyMap(); continue }
                loaded = true
                val now = SystemClock.elapsedRealtime()
                val ticks = users.flatMap { proc.threads(it) }.associate { it.tid to it.ticks }
                val used = ticks.entries.sumOf { (tid, t) -> maxOf(0, t - (before[tid] ?: t)) }
                // Without an earlier sample the game counts as busy.
                val cpu = if (before.isEmpty()) 100.0 else used * 1000.0 / (now - beforeTime) * 100 / TICKS
                before = ticks
                beforeTime = now
                val pixels = picture(host, small, handler)
                // Asked again: a picture taken while the game was being covered or closed says nothing.
                if (pixels == null || !host.isWatchable()) { judge.interrupted(); lastPixels = null; continue }
                val changed = lastPixels?.let { !it.contentEquals(pixels) } == true
                lastPixels = pixels
                // A wrapper draws with Direct3D itself, so other graphics DLLs say nothing then.
                judge.sample(now, blankPicture(pixels, small.width, small.height), cpu, other && !wrapperActive,
                    changed, host.lastInputTime())?.let(::report)
            }
        } catch (e: InterruptedException) {
            // stopped
        } finally {
            thread.quitSafely()
        }
    }

    companion object {
        private const val COLUMNS = 40
        private const val ROWS = 24
        private const val INTERVAL_MS = 3000L
        private const val QUICK_MS = 60_000L
        private const val WATCH_MS = 15 * 60_000L
        /** Clock ticks per second of /proc/<pid>/stat: 100 on every Android device. */
        private const val TICKS = 100
        const val IDLE_PERCENT = 2.0
        /** Time a game gets to react to input before it counts as ignored. */
        const val ANSWER_MS = 3_000L

        // Compared as plain endings: a regex over every line of every map, every second, cost 40 times as much.
        private val GRAPHICS = listOf("ddraw", "d3d8", "d3d9", "d3d10core", "d3d11").map { it to "/$it.dll" }

        /** A small copy of the game's picture, or null. */
        fun picture(host: Host, into: Bitmap, handler: Handler): IntArray? {
            val view = host.rendererView() ?: return null
            if (view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) return null
            val shown = Screenshot.gameArea(view, host.isLetterboxed())
            // PixelCopy takes the source rectangle in the surface's buffer, which X++ makes smaller than the view.
            val frame = view.holder.surfaceFrame
            val area = PictureMapping.viewToBuffer(intArrayOf(shown.left, shown.top, shown.right, shown.bottom), view.width, view.height,
                frame.width().takeIf { it > 0 } ?: view.width, frame.height().takeIf { it > 0 } ?: view.height)
                .let { Rect(it[0], it[1], it[2], it[3]) }
            val ready = CountDownLatch(1)
            var ok = false
            try {
                PixelCopy.request(view, area, into, { result -> ok = result == PixelCopy.SUCCESS; ready.countDown() }, handler)
            } catch (e: IllegalArgumentException) { return null }
            if (!ready.await(2, TimeUnit.SECONDS) || !ok) return null
            return IntArray(into.width * into.height).also { into.getPixels(it, 0, into.width, 0, 0, into.width, into.height) }
        }

        /** Which graphics DLLs a process has loaded, from its memory map. */
        fun loadedGraphics(maps: File): Set<String> = try {
            maps.useLines { lines ->
                lines.mapNotNull { line -> GRAPHICS.firstOrNull { line.endsWith(it.second, ignoreCase = true) }?.first }.toSet()
            }
        } catch (e: java.io.IOException) { emptySet() }

        private val DDRAW_WORDS = listOf("directdraw", "direct draw", "ddraw", "ダイレクトドロー")

        fun isAboutDirectDraw(message: String): Boolean = message.lowercase(Locale.ROOT).let { m -> DDRAW_WORDS.any { it in m } }

        /**
         * The colour (black or white) of the largest one-coloured rectangle when that covers at least half of the
         * picture: a full-screen game, or the inside of a game window with its title bar, menu and desktop around it.
         */
        fun blankPicture(pixels: IntArray, width: Int, height: Int): Blank? =
            Blank.entries.firstOrNull { largestRectangle(pixels, width, height, it) * 2 >= width * height }

        private fun matches(pixel: Int, blank: Blank): Boolean {
            val r = pixel shr 16 and 255; val g = pixel shr 8 and 255; val b = pixel and 255
            return if (blank == Blank.BLACK) maxOf(r, g, b) <= 6 else minOf(r, g, b) >= 249
        }

        private fun largestRectangle(pixels: IntArray, width: Int, height: Int, blank: Blank): Int {
            val heights = IntArray(width + 1)
            val stack = IntArray(width + 1)
            var best = 0
            for (y in 0 until height) {
                for (x in 0 until width) heights[x] = if (matches(pixels[y * width + x], blank)) heights[x] + 1 else 0
                var top = 0
                for (x in 0..width) { // heights[width] is always 0 and empties the stack
                    while (top > 0 && heights[stack[top - 1]] >= heights[x]) {
                        val h = heights[stack[--top]]
                        best = maxOf(best, h * (x - if (top > 0) stack[top - 1] + 1 else 0))
                    }
                    stack[top++] = x
                }
            }
            return best
        }
    }
}
