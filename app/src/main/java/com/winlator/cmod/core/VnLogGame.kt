package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Locale

/** Facts from the game folder: listing, DLLs that replace Wine's, movies, engine logs. No Android code. */
object VnLogGame {
    private const val MAX_LISTED = 250
    private const val MAX_MOVIES = 20
    private const val MAX_LOGS = 5
    private const val LOG_TAIL = 24 * 1024
    private const val LOG_LINES = 200

    /** Names and sizes, two levels deep, capped. */
    fun listing(dir: File): List<String> {
        val out = ArrayList<String>()
        var total = 0
        fun add(f: File, prefix: String) {
            total++
            if (out.size < MAX_LISTED) out.add(if (f.isDirectory) "$prefix${f.name}/" else "$prefix${f.name} ${f.length()}")
        }
        val top = dir.listFiles()?.sortedWith(compareBy({ it.isDirectory }, { it.name.lowercase(Locale.ROOT) })) ?: return out
        for (child in top) add(child, "")
        for (child in top) {
            if (!child.isDirectory) continue
            val names = child.listFiles()?.sortedBy { it.name.lowercase(Locale.ROOT) } ?: continue
            // A folder of thousands of voice files says nothing: show the first few.
            for (f in names.take(12)) add(f, child.name + "/")
            if (names.size > 12) add(File(child, "... ${names.size - 12} more"), child.name + "/")
        }
        if (total > out.size) out.add("... listing capped, $total entries seen")
        return out
    }

    /** DLLs next to the game (or in plugin folders); [builtins] are the DLL names Wine ships. */
    fun dlls(dir: File, builtins: Set<String>): List<String> {
        val out = ArrayList<String>()
        fun scan(folder: File, prefix: String) {
            for (f in folder.listFiles()?.sortedBy { it.name.lowercase(Locale.ROOT) }.orEmpty()) {
                if (out.size >= 40 || !f.isFile || !f.name.endsWith(".dll", true)) continue
                val info = VnLogPe.read(f)
                val shadows = f.name.lowercase(Locale.ROOT) in builtins
                val vendor = info.version["CompanyName"] ?: info.version["ProductName"] ?: "no version info"
                out.add("$prefix${f.name} ${f.length()} $vendor" + (info.version["FileVersion"]?.let { " $it" } ?: "") +
                    (if (shadows) " (replaces a Wine DLL: proxy or patch)" else "") + (if (info.looksPacked) " (packed)" else ""))
            }
        }
        scan(dir, "")
        for (sub in listOf("plugin", "plugins", "dll", "system")) scan(File(dir, sub), "$sub/")
        return out
    }

    /** Movie files with their codec. */
    fun movies(dir: File): List<String> {
        val out = ArrayList<String>()
        dir.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase(Locale.ROOT) in VnLogMedia.EXTENSIONS && it.length() > 4096 }
            .take(200).forEach {
                if (out.size >= MAX_MOVIES) return@forEach
                val kind = VnLogMedia.sniff(it)
                // .dat is used for much else than movies.
                if (it.extension.equals("dat", true) && !kind.startsWith("MPEG")) return@forEach
                out.add("${it.relativeTo(dir).path} ${it.length()} $kind")
            }
        return out
    }

    /** Log files the engine wrote since [since] (milliseconds). */
    fun engineLogs(dir: File, since: Long): List<File> =
        dir.walkTopDown().maxDepth(3).filter {
            it.isFile && it.lastModified() >= since - 2000 && it.length() > 0 && isEngineLog(it.name)
        }.take(MAX_LOGS).toList()

    fun isEngineLog(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return n.endsWith(".log") || n == "error.txt" || n == "errorlog.txt" || n == "krkr.console.log" || n == "stderr.txt"
    }

    /** The last lines of an engine log, as UTF-8, UTF-16 or Shift-JIS; redacted. */
    fun tail(file: File): List<String> {
        val data = RandomAccessFile(file, "r").use { f ->
            val from = maxOf(0L, f.length() - LOG_TAIL)
            val bom = ByteArray(2)
            val utf16 = f.length() >= 2 && run { f.readFully(bom); bom[0] == 0xff.toByte() && bom[1] == 0xfe.toByte() }
            f.seek(if (utf16) from and 1L.inv() else from)
            val bytes = ByteArray((f.length() - f.filePointer).toInt())
            f.readFully(bytes)
            decode(bytes, utf16)
        }
        return data.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }.takeLast(LOG_LINES)
            .map { VnLogText.redact(it.take(400)) }
    }

    private fun decode(bytes: ByteArray, utf16: Boolean): String {
        if (utf16) return String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
        val utf8 = String(bytes, Charsets.UTF_8)
        // A cut multibyte character at the start of the tail gives a few bad ones.
        return if (utf8.count { it == '\uFFFD' } <= 3) utf8
        else try { String(bytes, Charset.forName("windows-31j")) } catch (e: IllegalArgumentException) { utf8 }
    }

    /** True when the mount that holds [path] does not allow running code. [mounts] is /proc/mounts. */
    fun isNoexec(path: String, mounts: String): Boolean {
        var best = ""
        var options = ""
        for (line in mounts.lineSequence()) {
            val f = line.split(' ')
            if (f.size < 4) continue
            val point = f[1]
            if ((path == point || path.startsWith(point.trimEnd('/') + "/")) && point.length >= best.length) {
                best = point
                options = f[3]
            }
        }
        return options.split(',').contains("noexec")
    }

    /** DllOverrides keys of a Wine user.reg. */
    fun dllOverrides(userReg: String): List<String> {
        val out = ArrayList<String>()
        var section = ""
        for (line in userReg.lineSequence()) {
            if (line.startsWith("[")) {
                section = if (line.contains("DllOverrides]")) line.substringAfter('[').substringBefore(']').replace("\\\\", "\\") else ""
            } else if (section.isNotEmpty() && line.startsWith("\"") && out.size < 60) {
                val app = if (section.contains("AppDefaults\\")) section.substringAfter("AppDefaults\\").substringBefore('\\') + ": " else ""
                out.add(app + line.replace("\"", ""))
            }
        }
        return out
    }
}
