package com.winlator.cmod.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import com.winlator.cmod.widget.LogView
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Packs the recent logs into one zip and hands it to Android's share sheet. */
object LogShare {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** Text zips about 10:1; more than this is unreasonable to send. */
    private const val MAX_BYTES = 400L * 1024 * 1024
    private const val MAX_FILES = 40

    /** Logs of the last day, or the three newest when there are none; newest first. */
    @JvmStatic
    fun pick(files: List<File>, now: Long): List<File> {
        val sorted = files.filter { it.isFile && it.length() > 0 }.sortedByDescending { it.lastModified() }
        val recent = sorted.filter { now - it.lastModified() < DAY_MS }.ifEmpty { sorted.take(3) }
        var total = 0L
        val picked = ArrayList<File>()
        for (file in recent.take(MAX_FILES)) {
            if (picked.isNotEmpty() && total + file.length() > MAX_BYTES) break
            total += file.length()
            picked.add(file)
        }
        return picked
    }

    private fun candidates(context: Context): List<File> {
        val logs = LogView.getLogsRoot(context).walkTopDown().maxDepth(3).filter { it.extension.equals("txt", true) }.toList()
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return logs + listOf("vnprobe-log.txt", "vnprobe64-log.txt").map { File(downloads, it) }
    }

    /** Creates the zip (call off the main thread); null when there are no logs. */
    fun createZip(context: Context): File? {
        val root = LogView.getLogsRoot(context)
        val files = pick(candidates(context), System.currentTimeMillis())
        if (files.isEmpty()) return null
        val dir = File(context.cacheDir, "shared-logs")
        dir.deleteRecursively()
        if (!dir.mkdirs()) return null
        val zip = File(dir, "vnlator-logs.zip")
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            for (file in files) {
                val name = if (file.startsWith(root)) file.relativeTo(root).path else file.name
                out.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return zip
    }

    fun shareIntent(context: Context, zip: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".tileprovider", zip)
        val send = Intent(Intent.ACTION_SEND).setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        return Intent.createChooser(send, null)
    }
}
