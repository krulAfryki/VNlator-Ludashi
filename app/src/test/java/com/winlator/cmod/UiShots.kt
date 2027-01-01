package com.winlator.cmod

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File

/**
 * Saves a drawn Android/Compose view as PNG when screenshots are requested:
 * `-Dvn.shots=<dir>` or `VN_SHOTS=<dir>` (tools/agent/ui-shots.sh sets both via the env).
 * Without that variable the helper is a no-op, so normal unit tests stay headless.
 */
object UiShots {
    private fun dir(): File? {
        val path = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return null
        return File(path).apply { mkdirs() }
    }

    fun save(bitmap: Bitmap, name: String): File? {
        val dir = dir() ?: return null
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    /** Draws [view] (an activity decor view, a dialog root, a Compose host view…) as [name].png. */
    fun capture(view: View, name: String): File? {
        if (dir() == null) return null
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return save(bitmap, name)
    }

    fun capture(activity: Activity, name: String): File? =
        capture(activity.window.decorView, name)
}
