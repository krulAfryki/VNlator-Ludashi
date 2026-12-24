package com.winlator.cmod.testlab

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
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
