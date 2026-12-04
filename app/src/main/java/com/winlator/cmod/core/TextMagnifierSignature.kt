package com.winlator.cmod.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Tells whether a text box is on screen by comparing a region with a snapshot taken while the box was shown.
 *
 * Two features, both cheap (the region is reduced to 64x16 pixels first):
 *  - colours of a 16x4 grid of cells; the median cell difference ignores the few cells the text itself changes;
 *  - the brightness profile from top to bottom of the region. A text box adds a fixed edge (frame, gradient,
 *    darkening) at the same rows whatever picture is behind it, so this still matches a see-through box over a
 *    changing CG, where the colours alone drift.
 */
object TextMagnifierSignature {
    private const val W = 64
    private const val H = 16
    private const val CELLS_X = 16
    private const val CELLS_Y = 4
    private const val CELL_VALUES = CELLS_X * CELLS_Y * 3
    const val SIZE = CELL_VALUES + H

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var small: Bitmap? = null
    private var half: Bitmap? = null
    private val pixels = IntArray(W * H)

    /** Signature of [bitmap]. */
    @Synchronized
    fun compute(bitmap: Bitmap): FloatArray {
        // Halve first so the final reduction averages instead of skipping pixels (thin glyphs would alias).
        val source = if (bitmap.width > W * 4 || bitmap.height > H * 4) {
            val hw = maxOf(W * 2, bitmap.width / 4)
            val hh = maxOf(H * 2, bitmap.height / 4)
            val target = half?.takeIf { it.width == hw && it.height == hh } ?: Bitmap.createBitmap(hw, hh, Bitmap.Config.ARGB_8888).also { half = it }
            Canvas(target).drawBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height), Rect(0, 0, hw, hh), paint)
            target
        } else bitmap
        val out = small ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { small = it }
        Canvas(out).drawBitmap(source, Rect(0, 0, source.width, source.height), Rect(0, 0, W, H), paint)
        out.getPixels(pixels, 0, W, 0, 0, W, H)

        val signature = FloatArray(SIZE)
        val cw = W / CELLS_X
        val ch = H / CELLS_Y
        for (cy in 0 until CELLS_Y) for (cx in 0 until CELLS_X) {
            var r = 0f; var g = 0f; var b = 0f
            for (y in cy * ch until (cy + 1) * ch) for (x in cx * cw until (cx + 1) * cw) {
                val p = pixels[y * W + x]
                r += (p shr 16) and 0xff; g += (p shr 8) and 0xff; b += p and 0xff
            }
            val n = (cw * ch).toFloat()
            val i = (cy * CELLS_X + cx) * 3
            signature[i] = r / n; signature[i + 1] = g / n; signature[i + 2] = b / n
        }
        for (y in 0 until H) {
            var lum = 0f
            for (x in 0 until W) {
                val p = pixels[y * W + x]
                lum += 0.299f * ((p shr 16) and 0xff) + 0.587f * ((p shr 8) and 0xff) + 0.114f * (p and 0xff)
            }
            signature[CELL_VALUES + y] = lum / W
        }
        return signature
    }

    /** Whether [current] looks like [reference] (text box shown). [sensitivity] 1 (strict) .. 10 (loose). */
    fun matches(current: FloatArray, reference: FloatArray, sensitivity: Int): Boolean {
        if (current.size != SIZE || reference.size != SIZE) return false
        val cellCount = CELLS_X * CELLS_Y
        val diffs = FloatArray(cellCount) { c ->
            val i = c * 3
            (abs(current[i] - reference[i]) + abs(current[i + 1] - reference[i + 1]) + abs(current[i + 2] - reference[i + 2])) / 3f
        }
        diffs.sort()
        val median = diffs[cellCount / 2]
        val colourLimit = 6f + sensitivity * 4f
        if (median <= colourLimit) return true

        // Edge profile: correlation of the row-to-row brightness changes.
        val n = H - 1
        val a = FloatArray(n) { current[CELL_VALUES + it + 1] - current[CELL_VALUES + it] }
        val b = FloatArray(n) { reference[CELL_VALUES + it + 1] - reference[CELL_VALUES + it] }
        if (b.maxOf { abs(it) } < 6f) return false // the box has no distinct edge to recognise
        val ma = a.average().toFloat(); val mb = b.average().toFloat()
        var num = 0f; var da = 0f; var db = 0f
        for (i in 0 until n) {
            num += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma) * (a[i] - ma); db += (b[i] - mb) * (b[i] - mb)
        }
        if (da <= 1e-3f || db <= 1e-3f) return false
        val correlation = num / sqrt(da * db)
        return correlation >= 0.9f - sensitivity * 0.02f && median <= colourLimit * 2.5f
    }
}
