package com.winlator.cmod.widget.hud

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** One thing the HUD shows. */
sealed class HudItem {
    enum class Tone(val color: Int) {
        NORMAL(0xFFFFFFFF.toInt()), QUIET(0xFFB4B8C0.toInt()), GOOD(0xFFB0FFB0.toInt()),
        WARNING(0xFFFAB219.toInt()), CRITICAL(0xFFFF7B72.toInt())
    }

    /** [width]: characters to keep free, so that the HUD does not jump when a number gets longer. */
    class Part(val text: String, val tone: Tone = Tone.NORMAL, val width: Int = 0)

    class Values(val label: String, val parts: List<Part>, val large: Boolean = false) : HudItem() {
        constructor(label: String, vararg parts: Part) : this(label, parts.toList())
    }

    /** [mhz] 0: unknown or not wanted. [game]: the busiest thread of the game runs here. */
    class Core(val percent: Int, val mhz: Int, val game: Boolean)
    class Cores(val cores: List<Core>, val clocks: Boolean) : HudItem()

    /** Milliseconds per frame, oldest first. */
    class Graph(val times: FloatArray) : HudItem()
}

/** Lays out and draws the HUD: a panel with a line per item, or a bar that wraps when the screen is not wide enough. */
class HudPanel(private val density: Float) {
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private fun paint(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size * density; typeface = mono; this.color = color
    }
    private val value = paint(12f, HudItem.Tone.NORMAL.color)
    private val large = paint(19f, HudItem.Tone.NORMAL.color)
    private val label = paint(12f, LABEL)
    private val small = paint(8f, HudItem.Tone.QUIET.color).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val pad = 8 * density
    private val row = 17 * density
    private val rowLarge = 23 * density
    private val space = value.measureText(" ")
    private val labelWidth = label.measureText("0000 ")
    private val gap = 14 * density

    private class Placed(val item: HudItem, val x: Float, val y: Float)
    private var placed = emptyList<Placed>()
    private var vertical = true
    private var held = 0f
    var width = 0f
        private set
    var height = 0f
        private set

    /** Forget how wide the panel was: other items are shown now. */
    fun resetWidth() { held = 0f }

    fun layout(items: List<HudItem>, vertical: Boolean, maxWidth: Float) {
        this.vertical = vertical
        val out = ArrayList<Placed>()
        if (vertical) {
            var y = pad * .75f
            var w = 0f
            for (item in items) {
                out.add(Placed(item, pad, y))
                y += heightOf(item)
                w = maxOf(w, widthOf(item))
            }
            held = maxOf(held, w + pad * 2)
            height = y + pad * .75f
        } else {
            var x = pad
            var y = pad * .5f
            var w = 0f
            for (item in items) {
                val itemWidth = widthOf(item)
                if (x > pad && x + itemWidth + pad > maxWidth) { x = pad; y += row }
                out.add(Placed(item, x, y))
                w = maxOf(w, x + itemWidth)
                x += itemWidth + gap
            }
            held = maxOf(held, w + pad)
            height = y + row + pad * .5f
        }
        width = held
        placed = out
    }

    private fun textOf(part: HudItem.Part, paint: Paint) = maxOf(paint.measureText(part.text), part.width * paint.measureText("0"))

    private fun isLarge(item: HudItem) = vertical && item is HudItem.Values && item.large

    private fun widthOf(item: HudItem): Float = when (item) {
        is HudItem.Values -> {
            val first = if (isLarge(item)) large else value
            (if (item.label.isEmpty()) 0f else if (vertical) labelWidth else label.measureText(item.label) + space * .7f) +
                item.parts.withIndex().sumOf { (i, p) -> textOf(p, if (i == 0) first else value).toDouble() }.toFloat() +
                space * maxOf(0, item.parts.size - 1)
        }
        is HudItem.Cores -> item.cores.size * if (vertical) CORE * density else CORE_SMALL * density
        is HudItem.Graph -> (if (vertical) 190 else 90) * density
    }

    private fun heightOf(item: HudItem): Float = when (item) {
        is HudItem.Values -> if (isLarge(item)) rowLarge else row
        is HudItem.Cores -> (if (item.clocks) 47 else 38) * density
        is HudItem.Graph -> 34 * density
    }

    fun draw(canvas: Canvas, background: Int) {
        fill.color = background
        rect.set(0f, 0f, width, height)
        canvas.drawRoundRect(rect, 6 * density, 6 * density, fill)
        for (p in placed) when (p.item) {
            is HudItem.Values -> values(canvas, p.item, p.x, p.y)
            is HudItem.Cores -> if (vertical) cores(canvas, p.item, p.x, p.y) else coreBars(canvas, p.item, p.x, p.y)
            is HudItem.Graph -> graph(canvas, p.item, p.x, p.y)
        }
    }

    private fun values(canvas: Canvas, item: HudItem.Values, x0: Float, y: Float) {
        val big = isLarge(item)
        val base = y + (if (big) 18f else 13f) * density
        var x = x0
        if (item.label.isNotEmpty()) {
            canvas.drawText(item.label, x, base, label)
            x += if (vertical) labelWidth else label.measureText(item.label) + space * .7f
        }
        for ((i, part) in item.parts.withIndex()) {
            val paint = if (big && i == 0) large else value
            paint.color = part.tone.color
            canvas.drawText(part.text, x, base, paint)
            x += textOf(part, paint) + space
        }
    }

    private fun color(core: HudItem.Core) = if (core.percent >= 90) HudItem.Tone.CRITICAL.color else if (core.game) ACCENT else ACCENT_QUIET

    /** A bar per core with its load above, its number (and clock) below. */
    private fun cores(canvas: Canvas, item: HudItem.Cores, x0: Float, y: Float) {
        val top = y + 11 * density
        val tall = 15 * density
        for ((i, core) in item.cores.withIndex()) {
            val center = x0 + (i + .5f) * CORE * density
            val half = 7 * density
            fill.color = TRACK
            rect.set(center - half, top, center + half, top + tall)
            canvas.drawRoundRect(rect, 2 * density, 2 * density, fill)
            fill.color = color(core)
            rect.top = top + tall * (1 - core.percent / 100f)
            if (core.percent > 0) canvas.drawRoundRect(rect, 2 * density, 2 * density, fill)
            small.color = if (core.game) HudItem.Tone.NORMAL.color else HudItem.Tone.QUIET.color
            canvas.drawText("${core.percent}", center, top - 2.5f * density, small)
            canvas.drawText("c$i", center, top + tall + 9 * density, small)
            if (item.clocks) canvas.drawText(if (core.mhz > 0) "%.1f".format(java.util.Locale.ROOT, core.mhz / 1000f) else "-", center, top + tall + 18 * density, small)
        }
    }

    private fun coreBars(canvas: Canvas, item: HudItem.Cores, x0: Float, y: Float) {
        val top = y + 2.5f * density
        val tall = 12 * density
        for ((i, core) in item.cores.withIndex()) {
            val x = x0 + i * CORE_SMALL * density
            fill.color = TRACK
            rect.set(x, top, x + (CORE_SMALL - 2) * density, top + tall)
            canvas.drawRect(rect, fill)
            fill.color = color(core)
            rect.top = top + tall * (1 - core.percent / 100f)
            canvas.drawRect(rect, fill)
        }
    }

    /** Frame times as bars from the bottom, up to 50 ms; lines at 60 and 30 frames per second. */
    private fun graph(canvas: Canvas, item: HudItem.Graph, x0: Float, y: Float) {
        val w = widthOf(item)
        val top = y + (if (vertical) 4 else 2) * density
        val tall = (if (vertical) 27 else 13) * density
        val bottom = top + tall
        fill.color = TRACK
        rect.set(x0, top, x0 + w, bottom)
        canvas.drawRect(rect, fill)
        val step = w / GRAPH_FRAMES
        val times = item.times
        val shown = minOf(times.size, GRAPH_FRAMES)
        for (i in 0 until shown) {
            val ms = times[times.size - shown + i]
            val x = x0 + w - (shown - i) * step
            fill.color = if (ms > SLOW_MS) HudItem.Tone.WARNING.color else ACCENT
            rect.set(x, bottom - tall * minOf(1f, ms / GRAPH_MS), x + maxOf(1f, step - .6f * density), bottom)
            canvas.drawRect(rect, fill)
        }
        if (!vertical) return
        fill.color = GRID
        for ((fps, name) in listOf(60 to "60", 30 to "30")) {
            val line = bottom - tall * (1000f / fps) / GRAPH_MS
            canvas.drawRect(x0, line, x0 + w, line + maxOf(1f, .7f * density), fill)
            small.color = HudItem.Tone.QUIET.color
            canvas.drawText(name, x0 + 7 * density, line - 1.5f * density, small)
        }
    }

    companion object {
        const val GRAPH_FRAMES = 90
        private const val GRAPH_MS = 50f
        const val SLOW_MS = 41.7f   // slower than 24 frames per second
        private const val CORE = 24f
        private const val CORE_SMALL = 7f
        private const val LABEL = 0xFF9AA0AA.toInt()
        private const val TRACK = 0x33FFFFFF
        private const val GRID = 0x80FFFFFF.toInt()
        private const val ACCENT = 0xFF7DB4F2.toInt()
        private const val ACCENT_QUIET = 0xFF5C7FA8.toInt()
    }
}
