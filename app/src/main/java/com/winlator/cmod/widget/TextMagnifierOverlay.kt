package com.winlator.cmod.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import com.winlator.cmod.core.TextMagnifierConfig
import com.winlator.cmod.core.TextMagnifierSignature

/**
 * Shows the game's text box enlarged while the box is on screen.
 *
 * The marked region is copied from the game surface ([PixelCopy] works the same for every renderer and display server)
 * a few times per second; while it matches the snapshot of the shown text box, the copy is drawn scaled up over the
 * bottom (or top) of the screen. When the player hides the box (or a CG/movie plays without it) the magnifier
 * disappears, so pictures are never covered or stretched.
 *
 * Touches on the enlarged strip are mapped back to the original region and handed to the views below (controls,
 * touchpad), so the game's own buttons inside the box keep working.
 */
@SuppressLint("ViewConstructor")
class TextMagnifierOverlay(context: Context, private val source: SurfaceView) : View(context) {
    private val thread = HandlerThread("vn-text-magnifier").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val lock = Any()

    @Volatile var config = TextMagnifierConfig()
        set(value) { field = value; synchronized(lock) { slots.clear() }; postInvalidate() }

    /** Hides the strip (setup screen open, activity paused). */
    @Volatile var suspended = false
        set(value) { field = value; postInvalidate() }

    /** Player override from the toggle action: null = automatic, true = always show, false = hide. */
    @Volatile private var override: Boolean? = null
    @Volatile private var running = false

    private class Slot {
        var front: Bitmap? = null
        var back: Bitmap? = null
        var present = false
        var streak = 0
    }
    private val slots = HashMap<Int, Slot>()
    @Volatile private var shownIndex = -1

    private val destination = RectF()
    private val sourceRect = RectF()
    private val toSource = Matrix()
    private var touchTarget: View? = null

    init {
        isClickable = false
        isFocusable = false
    }

    fun start() {
        if (running) return
        running = true
        worker.post { tick() }
    }

    fun stop() {
        running = false
        worker.removeCallbacksAndMessages(null)
        shownIndex = -1
        postInvalidate()
    }

    fun release() {
        stop()
        thread.quitSafely()
    }

    /** The toggle action (gesture / touch area): show or hide now, pressing again returns to automatic. */
    fun toggle() {
        override = if (override == null) shownIndex < 0 else null
        worker.post { updateShown() }
    }

    /** Region of the game view in view pixels. */
    private fun regionPixels(region: TextMagnifierConfig.Region): Rect {
        val w = source.width
        val h = source.height
        val r = region.rect
        return Rect((r.left * w).toInt().coerceIn(0, w - 1), (r.top * h).toInt().coerceIn(0, h - 1),
            (r.right * w).toInt().coerceIn(1, w), (r.bottom * h).toInt().coerceIn(1, h))
    }

    private fun tick() {
        if (!running) return
        val cfg = config
        if (!cfg.isUsable || suspended || source.width <= 0 || source.height <= 0 || !source.holder.surface.isValid) {
            if (shownIndex != -1) { shownIndex = -1; postInvalidate() }
            worker.postDelayed({ tick() }, 250)
            return
        }
        copyRegion(cfg, 0)
    }

    /** Copies regions one after another (PixelCopy is asynchronous), then schedules the next round. */
    private fun copyRegion(cfg: TextMagnifierConfig, index: Int) {
        if (!running) return
        if (index >= cfg.regions.size) {
            updateShown()
            worker.postDelayed({ tick() }, if (shownIndex >= 0) 50L else 120L)
            return
        }
        val region = cfg.regions[index]
        val rect = regionPixels(region)
        if (rect.width() < 8 || rect.height() < 8) { copyRegion(cfg, index + 1); return }
        val slot = synchronized(lock) { slots.getOrPut(index) { Slot() } }
        val target = slot.back?.takeIf { it.width == rect.width() && it.height == rect.height() && !it.isRecycled }
            ?: Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888).also { slot.back = it }
        try {
            PixelCopy.request(source, rect, target, { result ->
                if (result == PixelCopy.SUCCESS && config === cfg) analyze(cfg, index, slot, target)
                copyRegion(cfg, index + 1)
            }, worker)
        } catch (e: IllegalArgumentException) {
            // Surface went away between the check and the request.
            copyRegion(cfg, index + 1)
        }
    }

    private fun analyze(cfg: TextMagnifierConfig, index: Int, slot: Slot, copied: Bitmap) {
        val region = cfg.regions.getOrNull(index) ?: return
        val looksShown = when {
            cfg.mode == TextMagnifierConfig.Mode.ALWAYS -> true
            region.reference == null -> true
            else -> TextMagnifierSignature.matches(TextMagnifierSignature.compute(copied), region.reference!!, cfg.sensitivity)
        }
        // Two frames in a row before changing state, so a flash or a fade does not make it flicker.
        if (looksShown == slot.present) slot.streak = 0
        else if (++slot.streak >= 2) { slot.present = looksShown; slot.streak = 0 }
        synchronized(lock) {
            slot.back = slot.front
            slot.front = copied
        }
    }

    private fun updateShown() {
        val cfg = config
        val automatic = if (!cfg.isUsable) -1 else (0 until cfg.regions.size).firstOrNull { synchronized(lock) { slots[it]?.present } == true } ?: -1
        val shown = when (override) {
            true -> if (automatic >= 0) automatic else if (cfg.regions.isNotEmpty()) 0 else -1
            false -> -1
            null -> automatic
        }
        shownIndex = if (suspended) -1 else shown
        postInvalidate()
    }

    /** Where the enlarged strip goes: as wide as allowed, growing away from the screen edge the box sits at. */
    private fun layoutStrip(region: TextMagnifierConfig.Region): Boolean {
        val r = regionPixels(region)
        sourceRect.set(r)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return false
        val margin = w * 0.01f
        val scale = minOf(config.maxZoom, (w - 2 * margin) / sourceRect.width(), h * 0.75f / sourceRect.height()).coerceAtLeast(1f)
        val dw = sourceRect.width() * scale
        val dh = sourceRect.height() * scale
        val left = (w - dw) / 2f
        val top = when {
            sourceRect.centerY() > h * 0.6f -> sourceRect.bottom - dh
            sourceRect.centerY() < h * 0.4f -> sourceRect.top
            else -> sourceRect.centerY() - dh / 2f
        }.coerceIn(0f, maxOf(0f, h - dh))
        destination.set(left, top, left + dw, top + dh)
        toSource.setRectToRect(destination, sourceRect, Matrix.ScaleToFit.FILL)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val index = shownIndex
        if (index < 0 || suspended) return
        val region = config.regions.getOrNull(index) ?: return
        if (!layoutStrip(region)) return
        synchronized(lock) {
            val bitmap = slots[index]?.front?.takeIf { !it.isRecycled } ?: return
            canvas.drawBitmap(bitmap, null, destination, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            touchTarget = null
            val index = shownIndex
            val region = config.regions.getOrNull(index)
            if (index < 0 || suspended || region == null || !layoutStrip(region) || !destination.contains(event.x, event.y)) return false
        }
        val parent = parent as? ViewGroup ?: return false
        val mapped = MotionEvent.obtain(event)
        mapped.transform(toSource)
        try {
            val current = touchTarget
            if (current != null) {
                current.dispatchTouchEvent(mapped)
            } else if (action == MotionEvent.ACTION_DOWN) {
                // Offer the touch to the views under the overlay, topmost first (controls, then touchpad).
                for (i in parent.indexOfChild(this) - 1 downTo 0) {
                    val child = parent.getChildAt(i)
                    if (child.visibility != VISIBLE || child === source) continue
                    if (child.dispatchTouchEvent(mapped)) { touchTarget = child; break }
                }
            }
        } finally {
            mapped.recycle()
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchTarget = null
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        main.removeCallbacksAndMessages(null)
    }
}
