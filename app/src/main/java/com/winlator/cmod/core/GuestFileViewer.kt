package com.winlator.cmod.core

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.winlator.cmod.R
import com.winlator.cmod.ui.ThemedAlertHost
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.Executors

/**
 * Shows what a game asked to open ([GuestFiles]). Pages and pictures are shown over the game, so that the images and
 * links of an HTML manual work (another app only gets the one file). A PDF or a web address leaves the app, after a
 * question.
 */
object GuestFileViewer {
    private const val TAG = "GuestFileViewer"
    private const val SHARE_DIR = "guest-files"
    private val background = Executors.newSingleThreadExecutor()

    /** From the request thread. False: refused. */
    fun open(activity: AppCompatActivity, wineDir: File, windowsPath: String): Boolean {
        val drives = GuestFiles.drives(File(wineDir, "dosdevices"))
        val file = GuestFiles.resolve(windowsPath, drives) ?: run {
            Log.w(TAG, "Not opened: $windowsPath")
            return false
        }
        activity.runOnUiThread {
            // One thing at a time: a game calling this in a loop must not stack dialogs.
            if (activity.isFinishing || ThemedAlertHost.isShowing()) return@runOnUiThread
            if (GuestFiles.kind(file) == GuestFiles.Kind.PDF) {
                ThemedAlertHost.confirm(activity, activity.getString(R.string.guest_open_title),
                    activity.getString(R.string.guest_open_file_message, file.name),
                    activity.getString(R.string.guest_open), { share(activity, file) })
            } else {
                page(activity, file, drives.values)
            }
        }
        return true
    }

    /** A web address: asks, then opens the Android browser. From the request thread. */
    fun openWeb(activity: AppCompatActivity, url: String) {
        activity.runOnUiThread {
            if (activity.isFinishing || ThemedAlertHost.isShowing()) return@runOnUiThread
            askWeb(activity, url)
        }
    }

    private fun askWeb(activity: AppCompatActivity, url: String) {
        ThemedAlertHost.confirm(activity, activity.getString(R.string.guest_open_title),
            activity.getString(R.string.guest_open_web_message, url.take(200)),
            activity.getString(R.string.guest_open), {
                start(activity, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            })
    }

    private fun start(activity: AppCompatActivity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No app for it", e)
            ThemedAlertHost.info(activity, activity.getString(R.string.guest_open_title),
                activity.getString(R.string.guest_open_failed))
        }
    }

    /** Other apps only get a copy of this one file, never the drive it came from. */
    private fun share(activity: AppCompatActivity, file: File) {
        background.execute {
            val copy = try {
                val dir = File(activity.cacheDir, SHARE_DIR)
                dir.deleteRecursively()
                file.copyTo(File(dir, file.name), overwrite = true)
            } catch (e: Exception) {
                Log.w(TAG, "Could not copy ${file.name}", e)
                null
            }
            activity.runOnUiThread {
                if (copy == null) {
                    ThemedAlertHost.info(activity, activity.getString(R.string.guest_open_title),
                        activity.getString(R.string.guest_open_failed))
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(activity, activity.packageName + ".tileprovider", copy)
                start(activity, Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/pdf")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }

    /** Old Japanese manuals often name no charset; what is not UTF-8 is taken as Shift-JIS. */
    internal fun defaultCharset(data: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data))
        "UTF-8"
    } catch (e: CharacterCodingException) {
        "Shift_JIS"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun page(activity: AppCompatActivity, file: File, drives: Collection<File>) {
        val view = try {
            WebView(activity)
        } catch (e: RuntimeException) {
            // No WebView on the device, or it cannot run in this process.
            Log.w(TAG, "No WebView", e)
            ThemedAlertHost.info(activity, activity.getString(R.string.guest_open_title),
                activity.getString(R.string.guest_open_failed))
            return
        }
        view.settings.javaScriptEnabled = false
        view.settings.allowFileAccess = true
        view.settings.allowContentAccess = false
        view.settings.blockNetworkLoads = true
        view.settings.builtInZoomControls = true
        view.settings.displayZoomControls = false
        view.settings.useWideViewPort = true
        view.settings.loadWithOverviewMode = true
        if (file.extension.lowercase().startsWith("htm") && file.length() < 4L * 1024 * 1024)
            view.settings.defaultTextEncodingName = defaultCharset(file.readBytes())
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.scheme == "data") return null
                val path = url.path
                if (url.scheme == "file" && path != null && GuestFiles.isInside(File(path), drives)) return null
                return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }

            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.scheme == "file") return false
                // Links to the maker's site; mailto: and the like are ignored.
                if ((url.scheme == "http" || url.scheme == "https") && request.hasGesture()) askWeb(activity, url.toString())
                return true
            }
        }
        view.loadUrl(Uri.fromFile(file).toString())
        ThemedAlertHost.page(activity, file.name, view, activity.getString(R.string.guest_close))
    }
}
