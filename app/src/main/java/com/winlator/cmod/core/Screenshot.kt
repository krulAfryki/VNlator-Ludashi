package com.winlator.cmod.core

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.widget.Toast
import com.winlator.cmod.R
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.widget.XServerRendererView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves the game picture (without sidebar and touch controls) to Pictures/VNlator/<game>. */
object Screenshot {
    /** The part of a [width] x [height] view the game covers, or everything when that is not known. */
    @JvmStatic
    fun gameArea(width: Int, height: Int, x: Int, y: Int, w: Int, h: Int): Rect {
        val area = Rect(x, y, x + w, y + h)
        return if (w > 0 && h > 0 && area.intersect(0, 0, width, height)) area else Rect(0, 0, width, height)
    }

    fun gameArea(view: XServerRendererView, letterboxed: Boolean): Rect = view.viewTransformation.let {
        if (letterboxed) gameArea(view.width, view.height, it.viewOffsetX, it.viewOffsetY, it.viewWidth, it.viewHeight)
        else Rect(0, 0, view.width, view.height)
    }

    @JvmStatic
    fun take(activity: Activity, view: XServerRendererView?, game: String?, letterboxed: Boolean) {
        if (view == null || view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) return
        val area = gameArea(view, letterboxed)
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val thread = HandlerThread("VnScreenshot").apply { start() }
        fun done(message: String) = activity.runOnUiThread { WinToast.show(activity, message, Toast.LENGTH_LONG) }
        try {
            PixelCopy.request(view, picture, { result ->
                try {
                    if (result != PixelCopy.SUCCESS) throw java.io.IOException("PixelCopy $result")
                    done(activity.getString(R.string.vn_screenshot_saved, save(activity, picture, area, game)))
                } catch (e: java.io.IOException) {
                    done(activity.getString(R.string.vn_screenshot_failed, e.message))
                } finally {
                    picture.recycle()
                    thread.quitSafely()
                }
            }, Handler(thread.looper))
        } catch (e: IllegalArgumentException) { // the surface went away in between
            thread.quitSafely()
            done(activity.getString(R.string.vn_screenshot_failed, e.message))
        }
    }

    private fun save(activity: Activity, picture: Bitmap, area: Rect, game: String?): String {
        val folder = ShortcutCreator.sanitizeName(game?.takeIf { it.isNotBlank() } ?: "Game")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "VNlator/$folder")
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException(dir.path)
        val file = File(dir, SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".png")
        val cropped = Bitmap.createBitmap(picture, area.left, area.top, area.width(), area.height())
        val opaque = cropped.copy(Bitmap.Config.ARGB_8888, true).apply { setHasAlpha(false) }
        val written = file.outputStream().use { opaque.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!written) {
            file.delete()
            throw java.io.IOException(file.path)
        }
        MediaScannerConnection.scanFile(activity.applicationContext, arrayOf(file.path), arrayOf("image/png"), null)
        return "Pictures/VNlator/$folder"
    }
}
