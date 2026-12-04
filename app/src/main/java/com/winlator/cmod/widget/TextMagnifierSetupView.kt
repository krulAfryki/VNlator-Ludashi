package com.winlator.cmod.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.winlator.cmod.R
import com.winlator.cmod.core.TextMagnifierConfig
import com.winlator.cmod.core.TextMagnifierSignature
import kotlin.math.abs

/**
 * Full-screen editor for the text box magnifier: drag to mark a text box (up to [TextMagnifierConfig.MAX_REGIONS]),
 * drag inside a box to move it, drag its corner to resize it. Saving takes the snapshot of each box that automatic
 * showing compares against, so the text box must be visible on screen when saving.
 */
@SuppressLint("ViewConstructor")
class TextMagnifierSetupView(
    context: Context,
    private val source: SurfaceView,
    initial: TextMagnifierConfig,
    private val onDone: (TextMagnifierConfig?) -> Unit
) : FrameLayout(context) {
    private val config = TextMagnifierConfig.parse(initial.toJson())
    private val canvasView = RegionCanvas()
    private val hint: TextView
    private val modeButton: Button
    private val zoomButton: Button
    private val detectionButton: Button
    private var selected = config.regions.lastIndex

    init {
        isClickable = true
        addView(canvasView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xE6121216.toInt()) }
        }
        hint = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            text = context.getString(R.string.text_magnifier_setup_hint)
        }
        panel.addView(hint)
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        modeButton = button { config.mode = TextMagnifierConfig.Mode.values()[(config.mode.ordinal + 1) % 3]; refreshLabels() }
        zoomButton = button {
            val steps = floatArrayOf(1.5f, 2f, 2.5f, 3f, 4f)
            config.maxZoom = steps.firstOrNull { it > config.maxZoom + 0.01f } ?: steps[0]
            refreshLabels()
        }
        detectionButton = button { config.sensitivity = config.sensitivity % 10 + 1; refreshLabels() }
        val delete = button { if (selected in config.regions.indices) { config.regions.removeAt(selected); selected = config.regions.lastIndex; canvasView.invalidate() } }
        delete.text = context.getString(R.string.text_magnifier_delete_box)
        val cancel = button { onDone(null) }
        cancel.text = context.getString(R.string.cancel)
        val save = button { save() }
        save.text = context.getString(R.string.save)
        listOf(modeButton, zoomButton, detectionButton, delete, cancel, save).forEach {
            buttons.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        panel.addView(HorizontalScrollView(context).apply { addView(buttons) })
        addView(panel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(8) })
        refreshLabels()
    }

    private fun button(click: () -> Unit) = Button(context).apply {
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        minHeight = dp(40); minimumHeight = dp(40)
        setOnClickListener { click() }
    }

    private fun refreshLabels() {
        modeButton.text = context.getString(when (config.mode) {
            TextMagnifierConfig.Mode.AUTO -> R.string.text_magnifier_mode_auto
            TextMagnifierConfig.Mode.ALWAYS -> R.string.text_magnifier_mode_always
            TextMagnifierConfig.Mode.OFF -> R.string.text_magnifier_mode_off
        })
        zoomButton.text = context.getString(R.string.text_magnifier_zoom, config.maxZoom)
        detectionButton.text = context.getString(R.string.text_magnifier_detection, config.sensitivity)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    /** Takes the snapshot of each box, then hands the config back. */
    private fun save() {
        val regions = config.regions.toList()
        if (regions.isEmpty() || source.width <= 0 || !source.holder.surface.isValid) { onDone(config); return }
        hint.text = context.getString(R.string.text_magnifier_saving)
        val thread = HandlerThread("vn-text-magnifier-setup").apply { start() }
        val worker = Handler(thread.looper)
        val main = Handler(Looper.getMainLooper())
        fun next(index: Int) {
            if (index >= regions.size) {
                thread.quitSafely()
                main.post { onDone(config) }
                return
            }
            val r = regions[index].rect
            val rect = Rect((r.left * source.width).toInt(), (r.top * source.height).toInt(), (r.right * source.width).toInt(), (r.bottom * source.height).toInt())
            if (rect.width() < 8 || rect.height() < 8) { next(index + 1); return }
            val bitmap = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(source, rect, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS) regions[index].reference = TextMagnifierSignature.compute(bitmap)
                    bitmap.recycle()
                    next(index + 1)
                }, worker)
            } catch (e: IllegalArgumentException) {
                bitmap.recycle()
                next(index + 1)
            }
        }
        worker.post { next(0) }
    }

    private inner class RegionCanvas : View(context) {
        private val dim = Paint().apply { color = 0x66000000 }
        private val clear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); color = 0xFF4FC3F7.toInt() }
        private val outlineSelected = Paint(outline).apply { color = 0xFFFFD54F.toInt(); pathEffect = null }
        private val dashed = Paint(outline).apply { pathEffect = DashPathEffect(floatArrayOf(dp(8).toFloat(), dp(6).toFloat()), 0f) }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = dp(14).toFloat() }
        private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD54F.toInt() }
        private val handleRadius get() = dp(12).toFloat()

        private enum class Drag { NONE, DRAW, MOVE, RESIZE }
        private var drag = Drag.NONE
        private var startX = 0f
        private var startY = 0f
        private val startRect = RectF()

        init { setLayerType(LAYER_TYPE_HARDWARE, null) }

        private fun pixels(r: RectF) = RectF(r.left * width, r.top * height, r.right * width, r.bottom * height)

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
            config.regions.forEachIndexed { i, region ->
                val r = pixels(region.rect)
                canvas.drawRect(r, clear)
                canvas.drawRect(r, if (i == selected) outlineSelected else dashed)
                canvas.drawText("${i + 1}", r.left + dp(6), r.top + dp(18), label)
                if (i == selected) canvas.drawCircle(r.right, r.bottom, handleRadius, handle)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val x = event.x.coerceIn(0f, width.toFloat())
            val y = event.y.coerceIn(0f, height.toFloat())
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = x; startY = y
                    val current = config.regions.getOrNull(selected)?.let { pixels(it.rect) }
                    val hit = config.regions.indexOfLast { pixels(it.rect).contains(x, y) }
                    drag = when {
                        current != null && abs(x - current.right) < handleRadius * 2 && abs(y - current.bottom) < handleRadius * 2 -> Drag.RESIZE
                        hit >= 0 -> { selected = hit; Drag.MOVE }
                        config.regions.size < TextMagnifierConfig.MAX_REGIONS -> {
                            config.regions.add(TextMagnifierConfig.Region(RectF(x / width, y / height, x / width, y / height), null))
                            selected = config.regions.lastIndex
                            Drag.DRAW
                        }
                        else -> Drag.NONE
                    }
                    config.regions.getOrNull(selected)?.let { startRect.set(it.rect) }
                }
                MotionEvent.ACTION_MOVE -> {
                    val region = config.regions.getOrNull(selected) ?: return true
                    val fx = x / width; val fy = y / height
                    val dx = (x - startX) / width; val dy = (y - startY) / height
                    when (drag) {
                        Drag.DRAW -> region.rect.set(minOf(startX / width, fx), minOf(startY / height, fy), maxOf(startX / width, fx), maxOf(startY / height, fy))
                        Drag.MOVE -> {
                            val ox = dx.coerceIn(-startRect.left, 1f - startRect.right)
                            val oy = dy.coerceIn(-startRect.top, 1f - startRect.bottom)
                            region.rect.set(startRect.left + ox, startRect.top + oy, startRect.right + ox, startRect.bottom + oy)
                        }
                        Drag.RESIZE -> region.rect.set(startRect.left, startRect.top, maxOf(startRect.left + 0.03f, fx), maxOf(startRect.top + 0.03f, fy))
                        Drag.NONE -> {}
                    }
                    region.reference = null
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Drop boxes that are too small to be a text box (a stray tap).
                    if (drag == Drag.DRAW) config.regions.getOrNull(selected)?.let {
                        if (it.rect.width() < 0.03f || it.rect.height() < 0.03f) { config.regions.removeAt(selected); selected = config.regions.lastIndex }
                    }
                    drag = Drag.NONE
                    invalidate()
                }
            }
            return true
        }
    }
}
