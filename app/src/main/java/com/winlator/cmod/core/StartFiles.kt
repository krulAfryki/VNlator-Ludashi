package com.winlator.cmod.core

import com.winlator.cmod.core.LastStart.Reason
import com.winlator.cmod.core.LastStart.Why
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * What the game's files say about a start that failed. Only facts that can be read off the folder; lists and reads files,
 * so call it off the main thread. No Android code.
 */
object StartFiles {
    private const val MIN_FREE = 300L shl 20
    private const val BIG_ARCHIVE = 50L shl 20
    private const val MAX_PATH = 260
    private const val MAX_DEPTH = 3
    private const val MAX_ENTRIES = 4000
    /** Data archives and programs that are never empty on purpose. */
    private val NEVER_EMPTY = setOf("xp3", "arc", "int", "gpk", "pak", "rio", "npk", "nsa", "ypf", "pfs", "dll", "exe")
    private val UNFINISHED = setOf("part", "crdownload", "!ut")
    private val PACKED = setOf("iso", "mdf", "rar", "7z", "zip")
    private val PATCH_WORDS = listOf("patch", "パッチ", "update", "アップデート")

    /**
     * [exe] is the program the game starts, or null when [wanted] (the path in the shortcut) leads nowhere. [folder] is the
     * game's folder, null for places like Download that hold more than one game; [windowsFolder] is its path for Windows.
     * [freeBytes] is the free space where the game saves.
     */
    fun check(exe: File?, wanted: String, folder: File?, windowsFolder: String?, freeBytes: Long): List<Reason> {
        val out = ArrayList<Reason>()
        if (freeBytes in 0 until MIN_FREE) out.add(Reason(Why.DISK_FULL, (freeBytes shr 20).toString()))
        if (exe == null) {
            // Only a plain program path: links and arguments are not judged.
            if (wanted.trim().trim('"').endsWith(".exe", true)) out.add(Reason(Why.EXE_GONE, wanted.trim().trim('"')))
            return out
        }
        val parent = exe.parentFile
        if (!exe.canRead() || parent != null && parent.list() == null) {
            out.add(Reason(Why.UNREADABLE, parent?.name.orEmpty()))
            return out
        }
        program(exe)?.let(out::add)
        if (GameScanner.isExcluded(exe.name) || exe.name.lowercase(Locale.ROOT) in INSTALLERS) out.add(Reason(Why.TOOL, exe.name))
        else StartHelp.installerBeside(exe)?.let { out.add(Reason(Why.INSTALLER, it)) }
        patchFolder(exe)?.let(out::add)
        if (folder != null) folder(folder, windowsFolder, out)
        return out
    }

    private val INSTALLERS = setOf("setup.exe", "install.exe", "setupex.exe", "inst.exe")

    private fun program(exe: File): Reason? {
        if (!exe.name.endsWith(".exe", true)) return null
        if (exe.length() == 0L) return Reason(Why.DAMAGED, exe.name)
        val parsed = ExeFile.read(exe)
        return when {
            // The headers cannot even be read, or it is no program at all.
            parsed == null || parsed.kind == ExeFile.Kind.OTHER -> Reason(Why.DAMAGED, exe.name)
            parsed.kind == ExeFile.Kind.WIN16 || parsed.kind == ExeFile.Kind.DOS -> Reason(Why.OLD_PROGRAM, exe.name)
            isCutOff(exe) -> Reason(Why.DAMAGED, exe.name)
            else -> null
        }
    }

    /** A program whose parts reach past the end of the file: an incomplete copy or download. */
    fun isCutOff(exe: File): Boolean = try {
        RandomAccessFile(exe, "r").use { f ->
            fun at(pos: Long, len: Int): ByteBuffer {
                val b = ByteArray(len)
                f.seek(pos)
                f.readFully(b)
                return ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            }
            val header = at(0x3c, 4).int.toLong() and 0xffffffffL
            val coff = at(header + 4, 20)
            val count = minOf(coff.getShort(2).toInt() and 0xffff, 96)
            val table = at(header + 24 + (coff.getShort(16).toInt() and 0xffff), count * 40)
            // The last part may be rounded up past the end by a page.
            (0 until count).any {
                val size = table.getInt(it * 40 + 16).toLong() and 0xffffffffL
                val start = table.getInt(it * 40 + 20).toLong() and 0xffffffffL
                size > 0 && start + size > f.length() + 4096
            }
        }
    } catch (e: java.io.IOException) {
        true
    } catch (e: IllegalArgumentException) {
        false
    }

    /** The program lies in a folder named like a patch, inside a folder that has programs of its own. */
    private fun patchFolder(exe: File): Reason? {
        val folder = exe.parentFile ?: return null
        val name = folder.name.lowercase(Locale.ROOT)
        if (PATCH_WORDS.none { it in name }) return null
        val above = folder.parentFile?.listFiles() ?: return null
        val game = above.filter { it.isFile && it.name.endsWith(".exe", true) && !GameScanner.isExcluded(it.name) }
            .maxByOrNull { it.length() } ?: return null
        return Reason(Why.PATCH_FOLDER, folder.name, game.name)
    }

    private fun folder(root: File, windowsFolder: String?, out: MutableList<Reason>) {
        var entries = 0
        var total = 0L
        var longest = 0
        var packed: File? = null
        var unfinished: String? = null
        var empty: String? = null
        var wrongName: String? = null
        val queue = ArrayDeque<Triple<File, Int, String>>()
        queue.add(Triple(root, 0, ""))
        while (queue.isNotEmpty() && entries <= MAX_ENTRIES) {
            val (dir, depth, prefix) = queue.removeFirst()
            for (child in dir.listFiles().orEmpty()) {
                if (++entries > MAX_ENTRIES) break
                val path = prefix + child.name
                longest = maxOf(longest, path.length)
                if (wrongName == null && isWrongName(child.name)) wrongName = child.name
                if (child.isDirectory) {
                    if (depth < MAX_DEPTH) queue.add(Triple(child, depth + 1, "$path/"))
                    continue
                }
                val extension = child.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val length = child.length()
                total += length
                if (extension in UNFINISHED) unfinished = unfinished ?: child.name
                if (length == 0L && extension in NEVER_EMPTY) empty = empty ?: child.name
                if (extension in PACKED && length > (packed?.length() ?: 0)) packed = child
            }
        }
        unfinished?.let { out.add(Reason(Why.UNFINISHED, it)) }
        empty?.let { out.add(Reason(Why.EMPTY_FILES, it)) }
        // Most of the folder is still inside one archive. Only said when the whole folder was seen.
        packed?.let { if (entries <= MAX_ENTRIES && it.length() >= BIG_ARCHIVE && it.length() > total - it.length())
            out.add(Reason(Why.NOT_UNPACKED, it.name)) }
        wrongName?.let { out.add(Reason(Why.NAMES, it.take(60))) }
        if (windowsFolder != null) (windowsFolder.length + 1 + longest).let { if (it >= MAX_PATH) out.add(Reason(Why.LONG_PATH, it.toString())) }
    }

    /**
     * A file name that lost its Japanese characters while unpacking: replacement characters, or Shift-JIS bytes that were
     * read as a Western code page.
     */
    fun isWrongName(name: String): Boolean {
        if ('\uFFFD' in name) return true
        if (name.all { it.code < 128 }) return false
        return GameMessage.readable(name) != null || fromDos(name)
    }

    /** The same for the DOS code page that zip programs assume. */
    private fun fromDos(name: String): Boolean = try {
        val bytes = Charset.forName("IBM437").newEncoder().encode(CharBuffer.wrap(name))
        val said = Charset.forName("windows-31j").newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(bytes)
        said.count { it in '\u3041'..'\u30FE' } >= 2
    } catch (e: java.nio.charset.CharacterCodingException) {
        false
    } catch (e: IllegalArgumentException) {
        false // the code page is not there
    }
}
