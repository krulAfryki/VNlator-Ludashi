package com.winlator.cmod.suite

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.PixelCopy
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.core.GuestScheduler
import com.winlator.cmod.core.PictureMapping
import com.winlator.cmod.core.ProcessHelper
import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.widget.hud.FrameSource
import com.winlator.cmod.xserver.Pointer
import com.winlator.cmod.xserver.XKeycode
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The game inside [XServerDisplayActivity], as the suite's session sees and drives it. */
class RunningGameImpl(
    override val activity: XServerDisplayActivity,
    private val host: HostGameImpl
) : RunningGame {
    override val game: HostGame get() = host
    override val windowSeen: Boolean get() = activity.isSuiteGameWindowSeen
    override val watchable: Boolean get() = activity.isSuiteWatchable
    @Volatile override var exitCode: Int? = null

    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val heldKeys = LinkedHashSet<XKeycode>()
    private val heldButtons = LinkedHashSet<Pointer.Button>()
    private var pixelThread: HandlerThread? = null
    private var pixelHandler: Handler? = null
    private var released = false

    /** After the activity reset its debug callbacks, which would drop the suite's. */
    fun listen() {
        ProcessHelper.addDebugCallback { line -> for (listener in listeners) listener(line) }
    }

    /** The activity's shortcut object, once it has one. */
    fun bind(shortcut: com.winlator.cmod.container.Shortcut) { host.shortcut = shortcut }

    private fun mapping(): PictureMapping? {
        val server = activity.xServer ?: return null
        return PictureMapping.of(activity.xServerView, server.screenInfo.width.toInt(), server.screenInfo.height.toInt())
    }

    @Synchronized
    private fun pixels(): Handler? {
        if (released) return null
        pixelHandler?.let { return it }
        val thread = HandlerThread("VnTestPicture").apply { start() }
        pixelThread = thread
        return Handler(thread.looper).also { pixelHandler = it }
    }

    override fun picture(width: Int): Bitmap? {
        val view = activity.xServerView ?: return null
        val rect = mapping()?.pictureRect() ?: return null
        val area = android.graphics.Rect(rect[0], rect[1], rect[2], rect[3])
        if (area.isEmpty) return null
        val handler = pixels() ?: return null
        val w = minOf(width, area.width()).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, maxOf(1, w * area.height() / area.width()), Bitmap.Config.ARGB_8888)
        val ready = CountDownLatch(1)
        var ok = false
        try {
            PixelCopy.request(view, area, bitmap, { result -> ok = result == PixelCopy.SUCCESS; ready.countDown() }, handler)
        } catch (e: IllegalArgumentException) {
            return null // the surface went away
        }
        return if (ready.await(2, TimeUnit.SECONDS) && ok) bitmap else null
    }

    override fun movePointer(x: Float, y: Float): Boolean {
        val (px, py) = mapping()?.toGuest(x, y) ?: return false
        activity.xServer.injectPointerMove(px, py)
        return true
    }

    override fun pointer(): Pair<Float, Float>? {
        val mapping = mapping() ?: return null
        val view = activity.xServerView
        // X++ keeps the pointer itself (the game may warp it); the Java X server is the pointer.
        val position = if (view is NativeX11View) view.pointerPosition ?: return null
            else intArrayOf(activity.xServer.pointer.x.toInt(), activity.xServer.pointer.y.toInt())
        return mapping.fromGuest(position[0], position[1])
    }

    private fun viewOrigin(): IntArray? {
        val view = activity.xServerView ?: return null
        return IntArray(2).also { view.getLocationOnScreen(it) }
    }

    override fun toScreen(x: Float, y: Float): Pair<Float, Float>? {
        val (vx, vy) = mapping()?.toView(x, y) ?: return null
        val origin = viewOrigin() ?: return null
        return vx + origin[0] to vy + origin[1]
    }

    override fun fromScreen(rawX: Float, rawY: Float): Pair<Float, Float>? {
        val mapping = mapping() ?: return null
        val origin = viewOrigin() ?: return null
        return mapping.fromView(rawX - origin[0], rawY - origin[1])
    }

    @Synchronized
    override fun button(button: HostButton, down: Boolean) {
        val server = activity.xServer ?: return
        val code = when (button) {
            HostButton.LEFT -> Pointer.Button.BUTTON_LEFT
            HostButton.RIGHT -> Pointer.Button.BUTTON_RIGHT
            HostButton.MIDDLE -> Pointer.Button.BUTTON_MIDDLE
        }
        if (down) { heldButtons.add(code); server.injectPointerButtonPress(code) }
        else { heldButtons.remove(code); server.injectPointerButtonRelease(code) }
    }

    @Synchronized
    override fun key(key: HostKey, down: Boolean) {
        val server = activity.xServer ?: return
        val code = code(key)
        if (down) { heldKeys.add(code); server.injectKeyPress(code) }
        else { heldKeys.remove(code); server.injectKeyRelease(code) }
    }

    override fun programs(): List<HostProcess> =
        GuestScheduler.guestProcesses().map { HostProcess(it.key, "${it.value}.exe") }

    override fun allPrograms(): List<HostProcess> = GuestScheduler.allPrograms().map { HostProcess(it.key, it.value) }

    override fun runHelper(exe: File, args: List<String>) {
        val container = activity.container ?: return
        val handler = activity.winHandler ?: return
        val name = exe.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(container.rootDir, ".wine/drive_c/$HELPERS/$name")
        try {
            target.parentFile?.mkdirs()
            exe.copyTo(target, overwrite = true)
            // The suite's files are read only; the copy must be replaceable next time.
            target.setWritable(true)
        } catch (e: IOException) {
            log("[testlab] cannot copy ${exe.name} into the container: ${e.message}")
            return
        }
        handler.exec("C:\\$HELPERS\\$name", args.joinToString(" ") { if (' ' in it) "\"$it\"" else it })
    }

    override fun onLog(listener: (String) -> Unit) { listeners.add(listener) }

    override fun log(line: String) = ProcessHelper.emitDebugLine(line)

    override fun fps(): Float {
        val view = activity.xServerView as? NativeX11View ?: return -1f
        val sources = FrameSource.parse(view.frameSources)
        return if (sources.isEmpty()) -1f else FrameSource.fps(sources).toFloat()
    }

    override fun end() {
        activity.runOnUiThread { activity.suiteEnd() }
    }

    /** Lets go of everything still pressed and stops the picture thread. */
    @Synchronized
    fun release() {
        released = true
        listeners.clear()
        try {
            activity.xServer?.let { server ->
                for (code in heldKeys.toList()) server.injectKeyRelease(code)
                for (button in heldButtons.toList()) server.injectPointerButtonRelease(button)
            }
        } catch (e: RuntimeException) {
            Log.w("TestLab", "release", e)
        }
        heldKeys.clear()
        heldButtons.clear()
        pixelThread?.quitSafely()
        pixelThread = null
        pixelHandler = null
    }

    private fun code(key: HostKey) = when (key) {
        HostKey.ENTER -> XKeycode.KEY_ENTER
        HostKey.SPACE -> XKeycode.KEY_SPACE
        HostKey.ESCAPE -> XKeycode.KEY_ESC
        HostKey.CTRL -> XKeycode.KEY_CTRL_L
        HostKey.ALT -> XKeycode.KEY_ALT_L
        HostKey.SHIFT -> XKeycode.KEY_SHIFT_L
        HostKey.TAB -> XKeycode.KEY_TAB
        HostKey.UP -> XKeycode.KEY_UP
        HostKey.DOWN -> XKeycode.KEY_DOWN
        HostKey.LEFT -> XKeycode.KEY_LEFT
        HostKey.RIGHT -> XKeycode.KEY_RIGHT
        HostKey.PAGE_UP -> XKeycode.KEY_PRIOR
        HostKey.PAGE_DOWN -> XKeycode.KEY_NEXT
        HostKey.Y -> XKeycode.KEY_Y
        HostKey.N -> XKeycode.KEY_N
        HostKey.F4 -> XKeycode.KEY_F4
    }

    private companion object {
        /** Folder in the container's drive C for the suite's programs; [GuestScheduler] leaves them alone. */
        const val HELPERS = "vnsuite"
    }
}
