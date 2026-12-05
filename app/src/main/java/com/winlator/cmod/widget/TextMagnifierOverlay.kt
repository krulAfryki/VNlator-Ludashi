package com.winlator.cmod.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import com.winlator.cmod.core.TextDetector
import com.winlator.cmod.core.TextMagnifierConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the game's text larger without stretching anything else.
 *
 * A few times per second the game surface is copied at reduced size ([PixelCopy] works the same for every renderer
 * and display server). When the picture changed, [TextDetector] looks for text lines anywhere on screen (or in the
 * search areas), and [TextDetector.Tracker] keeps only dialogue: text that appears or changes while the area around it
 * stays still. Each such block is copied again at full resolution and split into a patch that hides the original text
 * and a layer with just the glyphs (and their outline), which is drawn enlarged from the same top-left corner. The box
 * and the CG around and behind the text stay untouched.
 *
 * The overlay never takes touches: the game's buttons and click-to-advance work as without it.
 */
@SuppressLint("ViewConstructor")
class TextMagnifierOverlay(context: Context, private val source: SurfaceView) : View(context) {
    private val thread = HandlerThread("vn-text-magnifier").apply { start() }
    private val worker = Handler(thread.looper)
    private val lock = Any()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    @Volatile var config = TextMagnifierConfig()
        set(value) {
            field = value
            worker.post {
                tracker.reset()
                tracker.setSlots(value.slots)
                built.clear()
                previous = null
                publish(emptyList())
            }
        }

    /** Hides the overlay (setup screen open, activity paused). */
    @Volatile var suspended = false
        set(value) { field = value; postInvalidate() }

    /** Called on the worker thread when new dialogue positions were learned (to save them with the game). */
    @Volatile var onSlotsLearned: ((FloatArray) -> Unit)? = null

    /** Player override from the toggle action: null = settings, true = on, false = off. */
    @Volatile private var override: Boolean? = null
    @Volatile private var running = false

    // Worker thread state.
    private val tracker = TextDetector.Tracker()
    private var detectBitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private var previous: IntArray? = null
    private var built = HashMap<String, Shown>()
    private var lastChange = 0L

    /** A block ready to draw. Coordinates of [crop] and [placed] are in surface pixels until [onDraw] maps them. */
    private class Shown(
        val key: String,
        val patch: Bitmap,
        val text: Bitmap,
        val crop: Rect,
        val detectRect: Rect,
        val rendered: TextDetector.Rendered
    )

    // Guarded by lock.
    private var front: List<Shown> = emptyList()
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var laidOut: List<TextDetector.Placed> = emptyList()
    private var layoutKey = ""

    private val src = Rect()
    private val dst = RectF()
    private val location = IntArray(2)
    private val sourceLocation = IntArray(2)

    init {
        isClickable = false
        isFocusable = false
    }

    val isActive: Boolean get() = override ?: config.isEnabled

    fun start() {
        if (running) return
        running = true
        worker.post { tick() }
    }

    fun stop() {
        running = false
        worker.removeCallbacksAndMessages(null)
        worker.post { publish(emptyList()) }
    }

    fun release() {
        stop()
        thread.quitSafely()
    }

    /** The toggle action (gesture / touch area / controller button). Returns whether it is now on. */
    fun toggle(): Boolean {
        override = !isActive
        worker.post { if (!isActive) publish(emptyList()) }
        return isActive
    }

    fun currentSlots(): FloatArray = tracker.slots()

    private fun schedule(delay: Long) {
        if (running) worker.postDelayed({ tick() }, delay)
    }

    private fun tick() {
        if (!running) return
        if (!isActive || suspended || source.width <= 0 || source.height <= 0 || !source.holder.surface.isValid) {
            publish(emptyList())
            previous = null
            schedule(300)
            return
        }
        val frame = source.holder.surfaceFrame
        val sw = frame.width()
        val sh = frame.height()
        if (sw <= 0 || sh <= 0) { schedule(300); return }
        val dw = min(sw, DETECT_WIDTH)
        val dh = max(1, (sh.toLong() * dw / sw).toInt())
        val bitmap = detectBitmap?.takeIf { it.width == dw && it.height == dh }
            ?: Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888).also { detectBitmap = it }
        try {
            PixelCopy.request(source, bitmap, { result ->
                if (result == PixelCopy.SUCCESS && running) onFrame(bitmap, sw, sh) else schedule(250)
            }, worker)
        } catch (e: IllegalArgumentException) {
            // The surface went away between the check and the request.
            schedule(300)
        }
    }

    private fun onFrame(bitmap: Bitmap, sw: Int, sh: Int) {
        val dw = bitmap.width
        val dh = bitmap.height
        if (pixels.size != dw * dh) pixels = IntArray(dw * dh)
        bitmap.getPixels(pixels, 0, dw, 0, 0, dw, dh)
        val now = System.currentTimeMillis()
        val old = previous
        if (old != null && old.size == pixels.size) {
            val changed = changedFraction(old, pixels, dw, Rect(0, 0, dw, dh))
            if (changed == 0f) {
                // Nothing moved: what is shown is still right. Poll slower the longer the screen stays still.
                schedule(if (now - lastChange > 2000) 250 else 120)
                return
            }
            // Blocks whose area changed a lot (scene change, box hidden) go away now, not after the next detection.
            val current = synchronized(lock) { front }
            val kept = if (changed > 0.5f) emptyList() else current.filter { changedFraction(old, pixels, dw, it.detectRect) < 0.35f }
            if (kept.size != current.size) publish(kept)
        }
        lastChange = now
        previous = pixels.copyOf()

        val cfg = config
        val found = TextDetector.detect(pixels, dw, dh, cfg.toParams())
        val confirmAll = cfg.mode == TextMagnifierConfig.Mode.ALWAYS
        val blocks = tracker.update(pixels, dw, dh, found, confirmAll)
        if (tracker.takeSlotsChanged()) onSlotsLearned?.invoke(tracker.slots())
        if (blocks.isEmpty()) {
            publish(emptyList())
            schedule(120)
            return
        }
        buildBlocks(blocks, 0, ArrayList(), sw, sh, dw, dh, cfg)
    }

    /** Copies and splits the blocks one after another (PixelCopy is asynchronous), then shows them. */
    private fun buildBlocks(blocks: List<TextDetector.Block>, index: Int, out: ArrayList<Shown>, sw: Int, sh: Int, dw: Int, dh: Int, cfg: TextMagnifierConfig) {
        if (!running) return
        if (index >= blocks.size) {
            built = HashMap(out.associateBy { it.key })
            publish(out, sw, sh)
            schedule(120)
            return
        }
        val block = blocks[index]
        val key = blockKey(block)
        val reuse = built[key]
        if (reuse != null) {
            out.add(reuse)
            buildBlocks(blocks, index + 1, out, sw, sh, dw, dh, cfg)
            return
        }
        val scale = sw.toFloat() / dw
        val pad = (block.lines[0].height() * 0.5f).roundToInt()
        val crop = Rect(
            ((block.left - pad) * scale).toInt().coerceIn(0, sw - 1),
            ((block.top - pad) * scale).toInt().coerceIn(0, sh - 1),
            ((block.right + pad) * scale).roundToInt().coerceIn(1, sw),
            ((block.bottom + pad) * scale).roundToInt().coerceIn(1, sh)
        )
        if (crop.width() < 8 || crop.height() < 8) { buildBlocks(blocks, index + 1, out, sw, sh, dw, dh, cfg); return }
        val target = Bitmap.createBitmap(crop.width(), crop.height(), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(source, crop, target, { result ->
                if (result == PixelCopy.SUCCESS && running) {
                    split(block, key, target, crop, scale, cfg)?.let { out.add(it) }
                }
                buildBlocks(blocks, index + 1, out, sw, sh, dw, dh, cfg)
            }, worker)
        } catch (e: IllegalArgumentException) {
            buildBlocks(blocks, index + 1, out, sw, sh, dw, dh, cfg)
        }
    }

    private fun split(block: TextDetector.Block, key: String, copy: Bitmap, crop: Rect, scale: Float, cfg: TextMagnifierConfig): Shown? {
        val cw = copy.width
        val ch = copy.height
        val cropPixels = IntArray(cw * ch)
        copy.getPixels(cropPixels, 0, cw, 0, 0, cw, ch)
        val rects = IntArray(block.lines.size * 4)
        block.lines.forEachIndexed { i, line ->
            val linePad = (line.height() * 0.15f).roundToInt()
            rects[i * 4] = ((line.left - linePad) * scale).roundToInt() - crop.left
            rects[i * 4 + 1] = ((line.top - linePad) * scale).roundToInt() - crop.top
            rects[i * 4 + 2] = ((line.right + linePad) * scale).roundToInt() - crop.left
            rects[i * 4 + 3] = ((line.bottom + linePad) * scale).roundToInt() - crop.top
        }
        val rendered = TextDetector.build(cropPixels, cw, ch, rects, block.light, scale, cfg.toParams())
        val patch = Bitmap.createBitmap(rendered.patch, cw, ch, Bitmap.Config.ARGB_8888)
        val text = Bitmap.createBitmap(rendered.text, cw, ch, Bitmap.Config.ARGB_8888)
        val detectRect = Rect(block.left, block.top, block.right, block.bottom)
        return Shown(key, patch, text, crop, detectRect, rendered)
    }

    /** Identifies a block by its lines' positions and ink, so an unchanged block is not copied and split again. */
    private fun blockKey(block: TextDetector.Block): String = buildString {
        block.lines.forEach { line ->
            append(line.left).append(',').append(line.top).append(',').append(line.right).append(',').append(line.bottom).append(':')
            append(line.signature.contentHashCode()).append(';')
        }
    }

    /** Share of sampled pixels in [area] (detection coordinates) whose brightness changed noticeably. */
    private fun changedFraction(a: IntArray, b: IntArray, w: Int, area: Rect): Float {
        var total = 0
        var changed = 0
        val step = 3
        var y = max(0, area.top)
        val bottom = min(area.bottom, a.size / w)
        while (y < bottom) {
            var x = max(0, area.left)
            val right = min(area.right, w)
            while (x < right) {
                val i = y * w + x
                total++
                if (abs(lum(a[i]) - lum(b[i])) > 12) changed++
                x += step
            }
            y += step
        }
        return if (total == 0) 0f else changed.toFloat() / total
    }

    private fun lum(c: Int) = (((c shr 16) and 0xff) * 77 + ((c shr 8) and 0xff) * 150 + (c and 0xff) * 29) shr 8

    private fun publish(list: List<Shown>, sw: Int = surfaceWidth, sh: Int = surfaceHeight) {
        synchronized(lock) {
            if (list.isEmpty() && front.isEmpty()) return
            front = list
            surfaceWidth = sw
            surfaceHeight = sh
            layoutKey = ""
        }
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (suspended || !isActive) return
        synchronized(lock) {
            if (front.isEmpty() || surfaceWidth <= 0 || surfaceHeight <= 0) return
            // Where the game surface sits inside this view, and its scale.
            getLocationInWindow(location)
            source.getLocationInWindow(sourceLocation)
            val toScreen = source.width.toFloat() / surfaceWidth
            val offsetX = (sourceLocation[0] - location[0]).toFloat()
            val offsetY = (sourceLocation[1] - location[1]).toFloat()
            val key = "${front.hashCode()}/$offsetX/$offsetY/$toScreen/$width/$height/${config.maxZoom}"
            if (key != layoutKey) {
                laidOut = front.map { shown ->
                    TextDetector.Placed().apply {
                        rendered = shown.rendered
                        originX = offsetX + shown.crop.left * toScreen
                        originY = offsetY + shown.crop.top * toScreen
                        this.toScreen = toScreen
                    }
                }
                TextDetector.layoutAll(laidOut, width.toFloat(), height.toFloat(), config.maxZoom)
                layoutKey = key
            }
            front.forEachIndexed { i, shown ->
                val placed = laidOut.getOrNull(i) ?: return@forEachIndexed
                if (placed.placements.isEmpty()) return@forEachIndexed
                dst.set(placed.originX, placed.originY, placed.originX + shown.crop.width() * toScreen, placed.originY + shown.crop.height() * toScreen)
                canvas.drawBitmap(shown.patch, null, dst, paint)
            }
            front.forEachIndexed { i, shown ->
                val placed = laidOut.getOrNull(i) ?: return@forEachIndexed
                for (p in placed.placements) {
                    src.set(p.srcLeft, p.srcTop, p.srcRight, p.srcBottom)
                    dst.set(p.dstLeft, p.dstTop, p.dstRight, p.dstBottom)
                    canvas.drawBitmap(shown.text, src, dst, paint)
                }
            }
        }
    }

    companion object {
        /** Width of the reduced copy used for finding text (smaller misses lines of small text). */
        private const val DETECT_WIDTH = 960
    }
}
