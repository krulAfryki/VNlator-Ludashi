package com.winlator.cmod.ui

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity

/** Legacy Android 9+ immersive flags and insets behavior for full-screen Compose activities. */
open class ImmersiveActivity : AppCompatActivity() {
    private val restoreBars = Runnable { applyFullscreen() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        applyFullscreen()
    }
    @Suppress("DEPRECATION")
    private fun applyFullscreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN or WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        applyAppFullscreen(this)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
    override fun onResume() { super.onResume(); applyFullscreen(); window.decorView.post(restoreBars) }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { applyFullscreen(); window.decorView.removeCallbacks(restoreBars); window.decorView.post(restoreBars) }
    }
    override fun onDestroy() { window.decorView.removeCallbacks(restoreBars); super.onDestroy() }
}
