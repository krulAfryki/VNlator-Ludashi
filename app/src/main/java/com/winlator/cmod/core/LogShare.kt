package com.winlator.cmod.core

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import com.winlator.cmod.widget.LogView
import com.winlator.cmod.xenvironment.ImageFs
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs the logs of one game into a zip for Android's share sheet: the sessions of its last days
 * (logs, summaries, Winlator logs), its shortcut and container settings and recent app crashes.
 */
object LogShare {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val DAYS = 7
    /** The log writer caps a session at about 18 MB; older, larger logs are cut. */
    private const val MAX_FILE = 24L shl 20
    /** How much of older sessions goes in. The newest session is always complete. */
    private const val MAX_TOTAL = 64L shl 20
    private const val MIN_CUT = 256L shl 10
    private const val NAME_BYTES = 120
    private val STAMP = Regex("""(_winlator)?_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})(\.summary|\.tail\d+)?\.txt$""")

    /** A file to put in the zip: [tail] keeps only that many bytes from the end. */
    data class Entry(val file: File, val tail: Long = MAX_FILE)

    /** The files written by one run of a game. */
    data class Session(val start: Long, val files: List<File>)

    /** The logs in one folder; [sessions] are newest first. */
    data class Game(val folder: File, val sessions: List<Session>) {
        val last: Long get() = sessions.first().start
        val bytes: Long get() = sessions.sumOf { s -> s.files.sumOf { it.length() } }
    }

    data class Plan(val entries: List<Entry>, val notes: List<String>)

    /** One row of the picker. */
    sealed class Target {
        abstract val last: Long
        abstract val bytes: Long

        /** [name] is the shortcut's name when there is one, else the folder's; empty for loose logs. */
        data class OfGame(val name: String, val game: Game, val desktop: File?) : Target() {
            override val last get() = game.last
            override val bytes get() = game.bytes
        }
        data class Probe(override val last: Long, override val bytes: Long) : Target()
        data class Crashes(override val last: Long, override val bytes: Long) : Target()
    }

    /** A shortcut file and the names its log folder may come from; the first one is shown. */
    data class Known(val names: List<String>, val desktop: File?, val lastRun: Long)

    /** The folders among all log [files], the one played last first. */
    @JvmStatic
    fun games(files: List<File>): List<Game> = files.filter { it.isFile && it.length() > 0 }
        .groupBy { it.parentFile!! }
        .mapNotNull { (folder, inside) -> sessions(inside).takeIf { it.isNotEmpty() }?.let { Game(folder, it) } }
        .sortedByDescending { it.last }

    /** Files that started within a few seconds of each other are one run. */
    fun sessions(files: List<File>): List<Session> {
        val format = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)
        val dated = files.mapNotNull { f -> STAMP.find(f.name)?.let { format.parse(it.groupValues[2])!!.time to f } }
            .sortedByDescending { it.first }
        val out = ArrayList<Pair<Long, ArrayList<File>>>()
        for ((time, file) in dated) {
            if (out.isEmpty() || out.last().first - time > 5000) out.add(time to ArrayList())
            out.last().second.add(file)
        }
        return out.map { Session(it.first, it.second) }
    }

    /** What of [sessions] (newest first) goes into the zip, and a note for everything that does not. */
    fun plan(sessions: List<Session>, budget: Long = MAX_TOTAL): Plan {
        val entries = ArrayList<Entry>()
        val notes = ArrayList<String>()
        val since = (sessions.firstOrNull()?.start ?: 0) - DAYS * DAY_MS
        var used = 0L
        var old = 0
        sessions.forEachIndexed { index, session ->
            if (session.start < since) { old++; return@forEachIndexed }
            // Summaries first: they are small and say the most.
            for (file in session.files.sortedWith(compareBy({ !it.name.endsWith(".summary.txt") }, { it.name }))) {
                val length = file.length()
                var size = minOf(length, MAX_FILE)
                if (index > 0 && used + size > budget) size = if (budget - used >= MIN_CUT) budget - used else 0
                if (size == 0L) { notes.add("left out: ${file.name} ($length bytes)"); continue }
                if (size < length) notes.add("cut to the last $size of $length bytes: ${file.name}")
                entries.add(Entry(file, size))
                used += size
            }
        }
        if (old > 0) notes.add("$old older session(s), more than $DAYS days before the newest one, are not included")
        return Plan(entries, notes)
    }

    /** The names a shortcut file may log under, the shown one first. */
    fun known(fileName: String, text: String, desktop: File? = null): Known {
        val values = HashMap<String, String>()
        for (line in text.lineSequence()) {
            val at = line.indexOf('=')
            if (at > 0) values.putIfAbsent(line.substring(0, at).trim(), line.substring(at + 1).trim())
        }
        val base = fileName.removeSuffix(".desktop")
        val shown = ShortcutNames.resolve(base, values["Name"],
            "gogGameId" in values || "ludashiStore" in values, values["storeDisplayName"])
        return Known(listOfNotNull(shown, base, values["Name"]).distinct(), desktop, values["lastRunAt"]?.toLongOrNull() ?: 0)
    }

    /** The shortcut that wrote [folder]: by its shown name first, then the one started last. */
    fun match(folder: String, shortcuts: List<Known>): Known? {
        val byName = compareBy<Known>({ LogView.folderFor(it.names.first()) == folder }, { it.lastRun })
        return shortcuts.filter { k -> k.names.any { LogView.folderFor(it) == folder } }.maxWithOrNull(byName)
    }

    /** Letters of every language stay; Android's file names take 255 bytes. */
    fun zipName(game: String): String {
        val safe = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < game.length) {
            val c = game.codePointAt(i)
            i += Character.charCount(c)
            val kept = if (Character.isLetterOrDigit(c) || c == '-'.code || c == '.'.code) c else '_'.code
            val part = String(Character.toChars(kept))
            bytes += part.toByteArray().size
            if (bytes > NAME_BYTES) break
            if (kept != '_'.code || !safe.endsWith("_")) safe.append(part)
        }
        val name = safe.toString().trim('_', '.')
        return if (name.isEmpty()) "vnlator-logs.zip" else "vnlator-logs-$name.zip"
    }

    private fun logFiles(folder: File) = folder.listFiles().orEmpty().filter { it.extension.equals("txt", true) }

    private fun allFiles(root: File): List<File> = logFiles(root) +
        root.listFiles().orEmpty().filter { it.isDirectory && it.name != "app-crashes" }.flatMap { logFiles(it) }

    private fun probes(): List<File> {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return listOf("vnprobe-log.txt", "vnprobe64-log.txt").map { File(downloads, it) }
            .filter { it.isFile && it.length() > 0 }
    }

    private fun crashes(context: Context): List<File> =
        CrashReports.folder(context).listFiles().orEmpty().filter { it.isFile && it.length() > 0 }

    private fun recent(files: List<File>) = files.filter { System.currentTimeMillis() - it.lastModified() < 3 * DAY_MS }

    private fun containers(context: Context): List<File> =
        File(ImageFs.find(context).rootDir, "home").listFiles().orEmpty()
            .filter { it.name.startsWith("${ImageFs.USER}-") && File(it, ".container").isFile }

    private fun shortcuts(context: Context): List<Known> = containers(context).flatMap { dir ->
        File(dir, ".wine/drive_c/users/xuser/Desktop").listFiles().orEmpty()
            .filter { it.name.endsWith(".desktop") }
            .map { known(it.name, FileUtils.readString(it).orEmpty(), it) }
    }

    /** Everything that can be shared (call off the main thread). */
    fun targets(context: Context): List<Target> {
        val root = LogView.getLogsRoot(context)
        val shortcuts = shortcuts(context)
        val out = ArrayList<Target>()
        for (game in games(allFiles(root))) {
            val folder = if (game.folder == root) "" else game.folder.name
            val found = if (folder.isEmpty()) null else match(folder, shortcuts)
            out.add(Target.OfGame(found?.names?.first() ?: folder.replace('_', ' '), game, found?.desktop))
        }
        val crashes = if (out.isEmpty()) crashes(context) else emptyList()
        val probes = probes()
        if (probes.isNotEmpty()) out.add(Target.Probe(probes.maxOf { it.lastModified() }, probes.sumOf { it.length() }))
        if (crashes.isNotEmpty()) out.add(Target.Crashes(crashes.maxOf { it.lastModified() }, crashes.sumOf { it.length() }))
        return out
    }

    /** Cheap enough for the main thread: lists one folder. */
    @JvmStatic
    fun hasLogs(context: Context, name: String): Boolean =
        logFiles(File(LogView.getLogsRoot(context), LogView.folderFor(name))).any { it.length() > 0 && STAMP.containsMatchIn(it.name) }

    /** The logs of the shortcut [name], or null when it has none. */
    fun target(context: Context, name: String, desktop: File?): Target? {
        val folder = File(LogView.getLogsRoot(context), LogView.folderFor(name))
        val game = games(logFiles(folder)).firstOrNull() ?: return null
        return Target.OfGame(name, game, desktop)
    }

    /** Creates the zip (call off the main thread); null when there is nothing to send. */
    fun createZip(context: Context, target: Target): File? {
        val root = LogView.getLogsRoot(context)
        val game = (target as? Target.OfGame)?.game
        val plan = game?.let { plan(it.sessions) } ?: Plan(emptyList(), emptyList())
        val extra = when (target) {
            is Target.OfGame -> recent(crashes(context))
            is Target.Probe -> probes() + recent(crashes(context))
            is Target.Crashes -> crashes(context)
        }
        val entries = plan.entries + extra.map { Entry(it) }
        if (entries.isEmpty()) return null
        val dir = File(context.cacheDir, "shared-logs")
        dir.deleteRecursively()
        if (!dir.mkdirs()) return null
        val zip = File(dir, zipName(when (target) {
            is Target.OfGame -> target.name
            is Target.Probe -> "VN Probe"
            is Target.Crashes -> "app crashes"
        }))
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            for (entry in entries) {
                val name = if (entry.file.startsWith(root)) entry.file.relativeTo(root).path else entry.file.name
                add(out, name, entry.file, entry.tail)
            }
            if (plan.notes.isNotEmpty()) text(out, "left-out.txt", plan.notes.joinToString("\n", postfix = "\n"))
            if (target is Target.OfGame) for ((name, content) in settings(target.desktop)) text(out, name, VnLogText.redact(content))
        }
        return zip
    }

    private fun text(out: ZipOutputStream, name: String, content: String) {
        out.putNextEntry(ZipEntry(name))
        out.write(content.toByteArray())
        out.closeEntry()
    }

    private fun add(out: ZipOutputStream, name: String, file: File, tail: Long) {
        out.putNextEntry(ZipEntry(name))
        RandomAccessFile(file, "r").use { input ->
            input.seek(maxOf(0L, input.length() - tail))
            val buffer = ByteArray(64 * 1024)
            // A log still being written must not grow past its share.
            var left = tail
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                left -= n
            }
        }
        out.closeEntry()
    }

    /** The .desktop of the game and the .container it is in (settings only, no game data). */
    private fun settings(desktop: File?): List<Pair<String, String>> {
        if (desktop == null || !desktop.isFile) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        // <container>/.wine/drive_c/users/xuser/Desktop/<game>.desktop
        val container = generateSequence(desktop.parentFile) { it.parentFile }.map { File(it, ".container") }.firstOrNull { it.isFile }
        try {
            container?.let { out.add("settings/container.json" to it.readText()) }
            out.add("settings/shortcut.desktop" to desktop.readText())
        } catch (e: IOException) {
            out.add("settings/unreadable.txt" to "${e.message}\n")
        }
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
