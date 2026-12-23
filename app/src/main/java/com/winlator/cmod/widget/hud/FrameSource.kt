package com.winlator.cmod.widget.hud

/**
 * A window that draws, as the X server counts it (cpp/ludashix11/include/frame_meter.h).
 * [ages]: how long ago each of its last frames was drawn, in microseconds, the newest first.
 */
class FrameSource(
    val window: Long, val pid: Int, val kind: Kind, val width: Int, val height: Int,
    /** False for the hidden windows Wine draws in before it copies the picture to the visible one. */
    val visible: Boolean,
    val engine: String, val ages: IntArray,
) {
    enum class Kind { PRESENT, COPY, EXTERNAL, SOFTWARE }

    val area get() = width.toLong() * height
    val idleMs get() = (ages.firstOrNull() ?: Int.MAX_VALUE) / 1000

    /** The last frames without a pause between them: a still picture between two animations is not a slow frame. */
    private val run: Int by lazy {
        val gaps = IntArray(maxOf(0, ages.size - 1)) { ages[it + 1] - ages[it] }
        val usual = gaps.take(60).sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
        val pause = maxOf(PAUSE_US, usual * 4)
        1 + (gaps.indexOfFirst { it > pause }.takeIf { it >= 0 } ?: gaps.size)
    }

    /** Frames per second: the pace of the frames being drawn now, or simply those of the last second when there are few. */
    val fps: Double by lazy {
        val recent = ages.count { it < WINDOW_US }
        val n = minOf(run, recent)
        if (n < 4) return@lazy recent.toDouble()
        val gap = (ages[n - 1] - ages[0]).toDouble() / (n - 1)
        if (gap > 0 && ages[0] <= maxOf(100_000.0, gap * 3)) 1e6 / gap else recent.toDouble()
    }

    /** Milliseconds between the frames of the current animation, oldest first; at most [count]. */
    fun frameTimes(count: Int, withinUs: Int = 2_000_000): FloatArray {
        val n = minOf(run, ages.count { it < withinUs }, count + 1)
        if (n < 2 || ages[0] > PAUSE_US) return FloatArray(0)
        return FloatArray(n - 1) { i -> (ages[n - 1 - i] - ages[n - 2 - i]) / 1000f }
    }

    companion object {
        private const val WINDOW_US = 1_000_000
        private const val PAUSE_US = 250_000

        /** The first line is the number of pictures shown on the panel; a line per window follows. */
        @JvmStatic fun parse(lines: Array<String>?): List<FrameSource> = lines.orEmpty().drop(1).mapNotNull(::parse)

        fun parse(line: String): FrameSource? {
            val (head, engine, ages) = line.split('|').takeIf { it.size == 3 } ?: return null
            val f = head.split(' ')
            if (f.size < 6) return null
            return try {
                FrameSource(f[0].toLong(), f[1].toInt(), Kind.valueOf(f[2].uppercase()), f[3].toInt(), f[4].toInt(), f[5] == "1",
                    engine, ages.split(' ').filter { it.isNotEmpty() }.map { it.toInt() }.toIntArray())
            } catch (e: IllegalArgumentException) { null }
        }

        /** Windows worth showing, the fastest first: no taskbar, tooltip or other small helper window. */
        @JvmStatic fun relevant(sources: List<FrameSource>): List<FrameSource> {
            val largest = sources.maxOfOrNull { it.area } ?: return emptyList()
            return sources.filter { it.area * 16 >= largest }.sortedWith(compareByDescending<FrameSource> { it.fps }.thenByDescending { it.area })
        }

        /** The rate of the game: of its fastest window. A movie in its own window counts as such. */
        @JvmStatic fun fps(sources: List<FrameSource>): Double = relevant(sources).firstOrNull()?.fps ?: 0.0
    }
}
