package com.winlator.cmod.reading

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.winlator.cmod.winhandler.MouseEventFlags
import com.winlator.cmod.xserver.Pointer
import com.winlator.cmod.xserver.XKeycode
import com.winlator.cmod.xserver.XServer

/** Carries out [ReadingAction]s in the game. Main thread only. */
class ReadingInput(private val target: Target) {
    /** Where the keys and buttons go. */
    interface Target {
        fun key(key: XKeycode, down: Boolean)
        fun button(button: Pointer.Button, down: Boolean)
    }

    constructor(xServer: XServer) : this(XServerTarget(xServer))

    private val handler = Handler(Looper.getMainLooper())
    /** Actions held down right now, by what holds them. */
    private val held = HashMap<Any, ReadingAction>()
    var ctrlLocked = false
        private set
    var onCtrlChanged: ((Boolean) -> Unit)? = null

    var config = ReadingConfig(false, false, emptyMap())
        set(value) {
            if (value != field) releaseAll()
            field = value
        }

    /** One press and release; [ReadingAction.CTRL_HOLD] and [ReadingAction.CTRL_TOGGLE] switch Ctrl on or off. */
    fun perform(action: ReadingAction) {
        when (action) {
            ReadingAction.NONE -> Unit
            ReadingAction.CTRL_HOLD, ReadingAction.CTRL_TOGGLE -> setCtrlLocked(!ctrlLocked)
            ReadingAction.WHEEL_UP, ReadingAction.WHEEL_DOWN -> { press(action); release(action) }
            else -> {
                press(action)
                // Long enough for engines that read the input once per frame.
                handler.postDelayed({ release(action) }, TAP_HOLD_MS)
            }
        }
    }

    fun setCtrlLocked(locked: Boolean) {
        if (locked == ctrlLocked) return
        ctrlLocked = locked
        if (locked) press(ReadingAction.CTRL_TOGGLE) else release(ReadingAction.CTRL_TOGGLE)
        onCtrlChanged?.invoke(locked)
    }

    /** [owner] starts holding [action]; a tap action fires once. */
    fun start(owner: Any, action: ReadingAction) {
        if (action != ReadingAction.CTRL_HOLD) return perform(action)
        if (held.put(owner, action) == null) press(action)
    }

    fun stop(owner: Any) {
        val action = held.remove(owner) ?: return
        if (!ctrlLocked && action !in held.values) release(action)
    }

    fun releaseAll() {
        for (owner in held.keys.toList()) stop(owner)
        setCtrlLocked(false)
    }

    /** True when the volume key belongs to the game; "no action" leaves it to Android. */
    fun onVolumeKey(event: KeyEvent): Boolean {
        val slot = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> ReadingSlot.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> ReadingSlot.VOLUME_DOWN
            else -> return false
        }
        val action = config.action(slot)
        if (!config.gestures || action == ReadingAction.NONE) return false
        if (event.action == KeyEvent.ACTION_UP) stop(slot)
        else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) start(slot, action)
        return true
    }

    private fun press(action: ReadingAction) = send(action, true)
    private fun release(action: ReadingAction) = send(action, false)

    private fun send(action: ReadingAction, down: Boolean) {
        val key: XKeycode? = action.key
        if (key != null) return target.key(key, down)
        target.button(
            when (action) {
                ReadingAction.LEFT_CLICK -> Pointer.Button.BUTTON_LEFT
                ReadingAction.RIGHT_CLICK -> Pointer.Button.BUTTON_RIGHT
                ReadingAction.MIDDLE_CLICK -> Pointer.Button.BUTTON_MIDDLE
                ReadingAction.WHEEL_UP -> Pointer.Button.BUTTON_SCROLL_UP
                ReadingAction.WHEEL_DOWN -> Pointer.Button.BUTTON_SCROLL_DOWN
                else -> return
            },
            down,
        )
    }

    private companion object {
        const val TAP_HOLD_MS = 90L
    }
}

private class XServerTarget(private val xServer: XServer) : ReadingInput.Target {
    override fun key(key: XKeycode, down: Boolean) {
        if (down) xServer.injectKeyPress(key) else xServer.injectKeyRelease(key)
    }

    override fun button(button: Pointer.Button, down: Boolean) {
        if (xServer.isRelativeMouseMovement) {
            val wheel = when {
                !down -> 0
                button == Pointer.Button.BUTTON_SCROLL_UP -> 120
                button == Pointer.Button.BUTTON_SCROLL_DOWN -> -120
                else -> 0
            }
            xServer.winHandler.mouseEvent(MouseEventFlags.getFlagFor(button, down), 0, 0, wheel)
        }
        else if (down) xServer.injectPointerButtonPress(button)
        else xServer.injectPointerButtonRelease(button)
    }
}
