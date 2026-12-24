package com.winlator.cmod.core

import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.widget.XServerRendererView
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Where the game's picture lies, between three coordinate systems that are easily confused:
 *  - guest: pixels of the X screen;
 *  - buffer: pixels of the renderer's surface, which is what PixelCopy's source rectangle means. X++ composites
 *    at the game's scale ([NativeX11View.getBufferSize]), so for a 1280x720 screen on a 2400x1080 view it is
 *    1600x720, not the view's size;
 *  - view: pixels of the renderer view, what touches and the screen use. The display scales the buffer to it.
 * Fractions (0..1) are of the shown part of the guest screen: the whole screen, or the "fit game window" crop.
 *
 * The layout is the one of native_renderer.cpp's UpdateTransform (and ViewTransformation for the other renderers).
 */
class PictureMapping(
    private val viewWidth: Int, private val viewHeight: Int,
    private val bufferWidth: Int, private val bufferHeight: Int,
    screenWidth: Int, screenHeight: Int,
    /** x, y, w, h of the crop the renderer shows, or null. */
    crop: IntArray?,
    private val stretched: Boolean,
    private val integer: Boolean
) {
    private val shownX = crop?.get(0) ?: 0
    private val shownY = crop?.get(1) ?: 0
    private val shownWidth = crop?.get(2) ?: screenWidth
    private val shownHeight = crop?.get(3) ?: screenHeight

    data class Area(val left: Float, val top: Float, val width: Float, val height: Float)

    /** The shown part inside an output of [outWidth] x [outHeight] pixels (buffer or view). */
    private fun area(outWidth: Int, outHeight: Int): Area {
        val factor = minOf(outWidth / shownWidth, outHeight / shownHeight)
        if (integer && factor >= 1) return Area(((outWidth - shownWidth * factor) / 2).toFloat(),
            ((outHeight - shownHeight * factor) / 2).toFloat(), (shownWidth * factor).toFloat(), (shownHeight * factor).toFloat())
        if (stretched && !integer) return Area(0f, 0f, outWidth.toFloat(), outHeight.toFloat())
        val aspect = minOf(outWidth.toFloat() / shownWidth, outHeight.toFloat() / shownHeight)
        return Area((outWidth - shownWidth * aspect) * .5f, (outHeight - shownHeight * aspect) * .5f,
            shownWidth * aspect, shownHeight * aspect)
    }

    /** The picture in buffer pixels (left, top, right, bottom): the source rectangle for PixelCopy. */
    fun pictureRect(): IntArray {
        val a = area(bufferWidth, bufferHeight)
        return intArrayOf(a.left.roundToInt().coerceAtLeast(0), a.top.roundToInt().coerceAtLeast(0),
            (a.left + a.width).roundToInt().coerceAtMost(bufferWidth), (a.top + a.height).roundToInt().coerceAtMost(bufferHeight))
    }

    /** The guest pixel at a fraction of the picture. */
    fun toGuest(x: Float, y: Float): Pair<Int, Int> =
        shownX + floor(x * shownWidth).toInt().coerceIn(0, shownWidth - 1) to
            shownY + floor(y * shownHeight).toInt().coerceIn(0, shownHeight - 1)

    /** The fraction of a guest pixel's centre, so that [toGuest] gives the same pixel back. */
    fun fromGuest(x: Int, y: Int): Pair<Float, Float> =
        (x - shownX + .5f) / shownWidth to (y - shownY + .5f) / shownHeight

    /** The view pixel at a fraction of the picture, as the display shows the buffer. */
    fun toView(x: Float, y: Float): Pair<Float, Float> {
        val a = area(bufferWidth, bufferHeight)
        return (a.left + x * a.width) * viewWidth / bufferWidth to (a.top + y * a.height) * viewHeight / bufferHeight
    }

    /** The fraction at a view pixel, or null outside the picture (on a black bar). */
    fun fromView(x: Float, y: Float): Pair<Float, Float>? {
        val a = area(bufferWidth, bufferHeight)
        val fx = (x * bufferWidth / viewWidth - a.left) / a.width
        val fy = (y * bufferHeight / viewHeight - a.top) / a.height
        return if (fx in 0f..1f && fy in 0f..1f) fx to fy else null
    }

    companion object {
        /** The mapping of what [view] shows now; null while it has no surface. */
        @JvmStatic
        fun of(view: XServerRendererView?, screenWidth: Int, screenHeight: Int): PictureMapping? {
            if (view == null || view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) return null
            // The surface's frame is its buffer size: the fixed one, or the view's.
            val frame = view.holder.surfaceFrame
            return PictureMapping(view.width, view.height, frame.width().takeIf { it > 0 } ?: view.width,
                frame.height().takeIf { it > 0 } ?: view.height, screenWidth, screenHeight, view.fitRect,
                view.isFullscreen, view.isIntegerScaling)
        }

        /** A rectangle of view pixels as the PixelCopy source rectangle of a buffer of another size. */
        fun viewToBuffer(rect: IntArray, viewWidth: Int, viewHeight: Int, bufferWidth: Int, bufferHeight: Int): IntArray =
            intArrayOf((rect[0].toLong() * bufferWidth / viewWidth).toInt(), (rect[1].toLong() * bufferHeight / viewHeight).toInt(),
                ((rect[2].toLong() * bufferWidth + viewWidth - 1) / viewWidth).toInt(),
                ((rect[3].toLong() * bufferHeight + viewHeight - 1) / viewHeight).toInt())
    }
}
