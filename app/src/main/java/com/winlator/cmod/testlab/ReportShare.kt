package com.winlator.cmod.testlab

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.winlator.cmod.R
import com.winlator.cmod.ui.ThemedAlertHost
import java.io.File
import java.io.IOException

/** Sharing the pack of a run through Android and keeping a copy in Download. */
object ReportShare {
    /** Where to write the zip so that it can be shared. */
    fun zipFile(context: Context, report: TestReport): File =
        File(File(context.cacheDir, "shared-logs"), ReportZip.fileName(report))

    /** Opens Android's share sheet for [zip] (copied next to the shared logs when it lies elsewhere). */
    fun share(context: Context, zip: File) {
        var file = zip
        val shared = File(context.cacheDir, "shared-logs")
        if (file.parentFile != shared) file = zip.copyTo(File(shared, zip.name), overwrite = true)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".tileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The copy in Download, or null when it could not be written. */
    fun saveToDownloads(context: Context, zip: File): File? = try {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        dir.mkdirs()
        zip.copyTo(File(dir, zip.name), overwrite = true)
    } catch (e: IOException) {
        null
    }
}

/** "Upload results": says what is sent, then opens GitHub's page in the browser, file by file. */
object ReportUpload {
    fun show(activity: AppCompatActivity, report: TestReport) {
        val parts = Upload.parts(report)
        if (parts.isEmpty()) {
            ThemedAlertHost.info(activity, activity.getString(R.string.tlc_upload_title), activity.getString(R.string.tlc_upload_nothing))
            return
        }
        show(activity, parts, 0)
    }

    private fun show(activity: AppCompatActivity, parts: List<Upload.Part>, index: Int) {
        var message = activity.getString(R.string.tlc_upload_text)
        if (parts.size > 1) message += "\n\n" + activity.getString(R.string.tlc_upload_part, index + 1, parts.size)
        ThemedAlertHost.confirm(activity, activity.getString(R.string.tlc_upload_title), message,
            activity.getString(R.string.tlc_upload_open), {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(parts[index].url)))
                    // Stays on the screen until the user comes back from the browser.
                    if (index + 1 < parts.size) show(activity, parts, index + 1)
                } catch (e: android.content.ActivityNotFoundException) {
                    ThemedAlertHost.info(activity, activity.getString(R.string.tlc_upload_title), activity.getString(R.string.tlc_upload_no_browser))
                }
            })
    }
}
