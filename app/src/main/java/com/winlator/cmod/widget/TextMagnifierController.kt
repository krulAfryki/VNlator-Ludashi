package com.winlator.cmod.widget

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.TextMagnifierConfig

/** Owns the text magnifier of the running game: the overlay, its setup screen and the saved per-game settings. */
class TextMagnifierController(
    private val activity: Activity,
    private val root: FrameLayout,
    private val source: SurfaceView,
    private val shortcut: Shortcut?
) {
    private val overlay = TextMagnifierOverlay(activity, source)
    private val main = Handler(Looper.getMainLooper())
    private var setup: TextMagnifierSetupView? = null
    private var paused = false
    private var slotsDirty = false

    init {
        overlay.config = TextMagnifierConfig.load(activity, shortcut)
        overlay.onSlotsLearned = { main.post { slotsDirty = true } }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay.start()
    }

    /** Keeps the overlay above views added later (HUD, controls re-added after a profile change). */
    fun bringToFront() {
        overlay.bringToFront()
        setup?.bringToFront()
    }

    fun openSetup() {
        if (setup != null) return
        overlay.suspended = true
        val current = overlay.config.also { it.slots = overlay.currentSlots() }
        val view = TextMagnifierSetupView(activity, current) { result ->
            closeSetup()
            if (result != null) {
                TextMagnifierConfig.save(activity, shortcut, result)
                overlay.config = result
                slotsDirty = false
                val message = if (result.isEnabled) R.string.text_magnifier_saved_toast else R.string.text_magnifier_off_toast
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
        setup = view
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun closeSetup() {
        setup?.let { root.removeView(it) }
        setup = null
        overlay.suspended = paused
    }

    /** Back button: closes the setup screen if it is open. */
    fun onBackPressed(): Boolean {
        if (setup == null) return false
        closeSetup()
        return true
    }

    /** The toggle action bound to a gesture, touch area or controller button. */
    fun toggle() {
        val on = overlay.toggle()
        Toast.makeText(activity, if (on) R.string.text_magnifier_on_toast else R.string.text_magnifier_paused_toast, Toast.LENGTH_SHORT).show()
    }

    /** Saves the learned dialogue positions with the game, so the next session recognises the text box at once. */
    private fun saveSlots() {
        if (!slotsDirty) return
        slotsDirty = false
        val config = overlay.config
        config.slots = overlay.currentSlots()
        TextMagnifierConfig.save(activity, shortcut, config)
    }

    fun onPause() {
        paused = true
        overlay.suspended = true
        overlay.stop()
        saveSlots()
    }

    fun onResume() {
        paused = false
        if (setup == null) overlay.suspended = false
        overlay.start()
    }

    fun release() {
        saveSlots()
        overlay.release()
        root.removeView(overlay)
        setup?.let { root.removeView(it) }
    }
}
