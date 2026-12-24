package com.winlator.cmod.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import com.winlator.cmod.widget.LogView
import com.winlator.cmod.xenvironment.ImageFs
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs the newest game session into one small zip and hands it to Android's share sheet: the game
 * log and its summary, the Winlator log, the end of the previous run, the settings of the game and
 * the VNprobe logs.
 */
object LogShare {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    /** The log writer caps a session at about 18 MB; older, larger logs are cut. */
    private const val MAX_FILE = 24L shl 20
    private const val PREVIOUS_TAIL = 512L shl 10
    private val STAMP = Regex("""(_winlator)?_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}(\.summary|\.tail\d)?\.txt$""")

    /** A file to put in the zip: [tail] keeps only that many bytes from the end. */
    data class Entry(val file: File, val tail: Long = MAX_FILE, val previous: Boolean = false)

    /**
     * From all log [files]: the newest session of the newest game (log, Winlator log, summary and
     * tail parts), the end of the session before it, and anything else of that folder is left out.
     */
    @JvmStatic
    fun pick(files: List<File>): List<Entry> {
        val logs = files.filter { it.isFile && it.length() > 0 }
        val newest = logs.filter { isGameLog(it) }.maxByOrNull { it.lastModified() } ?: return emptyList()
        val folder = logs.filter { it.parentFile == newest.parentFile }
        val mine = folder.filter { key(it) == key(newest) }
        val out = ArrayList<Entry>()
        val start = stamp(newest)
        for (file in mine) if (stamp(file) == start) out.add(Entry(file))
        folder.filter { it.name.contains("_winlator_") }.maxByOrNull { it.lastModified() }?.let { out.add(Entry(it)) }
        mine.filter { isGameLog(it) && it != newest }.maxByOrNull { it.lastModified() }
            ?.let { out.add(Entry(it, PREVIOUS_TAIL, previous = true)) }
        return out
    }

    private fun isGameLog(f: File) = STAMP.find(f.name).let { it != null && it.groupValues[1].isEmpty() && it.groupValues[2].isEmpty() }
    private fun key(f: File) = STAMP.replace(f.name, "")
    private fun stamp(f: File) = Regex("""\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}""").find(f.name)?.value

    /** Creates the zip (call off the main thread); null when there is nothing to send. */
    fun createZip(context: Context): File? {
        val root = LogView.getLogsRoot(context)
        val entries = pick(root.walkTopDown().maxDepth(3).filter { it.extension.equals("txt", true) && it.parentFile?.name != "app-crashes" }.toList())
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val probes = listOf("vnprobe-log.txt", "vnprobe64-log.txt").map { File(downloads, it) }
            .filter { it.isFile && it.length() > 0 && (entries.isEmpty() || System.currentTimeMillis() - it.lastModified() < DAY_MS) }
        val crashes = CrashReports.folder(context).listFiles().orEmpty()
            .filter { it.isFile && it.length() > 0 && System.currentTimeMillis() - it.lastModified() < 3 * DAY_MS }
        if (entries.isEmpty() && probes.isEmpty() && crashes.isEmpty()) return null
        val dir = File(context.cacheDir, "shared-logs")
        dir.deleteRecursively()
        if (!dir.mkdirs()) return null
        val zip = File(dir, "vnlator-logs.zip")
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            for (entry in entries + (probes + crashes).map { Entry(it) }) {
                val name = if (entry.file.startsWith(root)) entry.file.relativeTo(root).path else entry.file.name
                add(out, if (entry.previous) "previous-run/$name" else name, entry.file, entry.tail)
            }
            for ((name, text) in settings(context)) {
                out.putNextEntry(ZipEntry(name))
                out.write(VnLogText.redact(text).toByteArray())
                out.closeEntry()
            }
        }
        return zip
    }

    private fun add(out: ZipOutputStream, name: String, file: File, tail: Long) {
        out.putNextEntry(ZipEntry(name))
        RandomAccessFile(file, "r").use { input ->
            input.seek(maxOf(0L, input.length() - tail))
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        }
        out.closeEntry()
    }

    /** The .container and .desktop of the game started last (settings only, no game data). */
    private fun settings(context: Context): List<Pair<String, String>> {
        val home = File(ImageFs.find(context).rootDir, "home")
        val containers = home.listFiles().orEmpty().filter { it.name.startsWith("${ImageFs.USER}-") && File(it, ".container").isFile }
        val latest = containers.mapNotNull { dir -> VnDebugInfo.newestShortcut(dir)?.let { dir to it } }
            .maxByOrNull { it.second.lastModified() }
        val dir = latest?.first ?: containers.maxByOrNull { File(it, ".container").lastModified() } ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        out.add("settings/container.json" to File(dir, ".container").readText())
        latest?.let { out.add("settings/shortcut.desktop" to it.second.readText()) }
        return out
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
