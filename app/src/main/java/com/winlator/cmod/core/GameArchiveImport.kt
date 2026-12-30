package com.winlator.cmod.core

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.charset.Charset
import java.nio.file.StandardOpenOption
import java.util.Locale

/**
 * Unpacks a game archive next to itself with the file names decoded in the right code page. Japanese zips carry
 * Shift-JIS names without saying so; unpacked as UTF-8 or raw bytes, Wine cannot open them.
 */
object GameArchiveImport {
    private const val TEMP_PREFIX = ".vnextract-"
    private const val SPACE_MARGIN = 32L * 1024 * 1024
    private const val BUFFER = 256 * 1024

    enum class NameCharset(vararg val names: String) {
        JAPANESE("windows-31j", "MS932", "Shift_JIS"),
        UTF8("UTF-8"),
        CHINESE("GBK"),
        KOREAN("windows-949", "x-windows-949", "MS949", "EUC-KR");

        val encoding: String get() = names.firstOrNull { runCatching { Charset.isSupported(it) }.getOrDefault(false) } ?: "UTF-8"
    }

    enum class Problem { UNSAFE_PATH, NO_SPACE, ENCRYPTED, UNSUPPORTED, EMPTY, CANCELLED, RENAME }

    class ArchiveProblem(val problem: Problem, val detail: String = "") : IOException("$problem $detail")

    data class Preview(val names: List<String>, val entries: Int, val bytes: Long)

    private class Entry(val name: String, val isDirectory: Boolean, val size: Long)

    /** "game.zip.001" / "game.7z.001": the first part of an archive split into plain slices. */
    private fun isSplit(file: File) = file.name.endsWith(".001") &&
        file.name.dropLast(4).let { it.endsWith(".zip", true) || it.endsWith(".7z", true) }

    private fun baseName(file: File) = if (isSplit(file)) file.name.dropLast(4) else file.name

    fun isZip(file: File) = baseName(file).endsWith(".zip", true)
    fun isSupported(file: File) = isZip(file) || baseName(file).endsWith(".7z", true)

    private fun channel(archive: File): SeekableByteChannel {
        if (!isSplit(archive)) return FileChannel.open(archive.toPath(), StandardOpenOption.READ)
        val parts = generateSequence(1) { it + 1 }
            .map { File(archive.path.dropLast(3) + "%03d".format(Locale.ROOT, it)) }
            .takeWhile { it.isFile }.toList()
        return MultiReadOnlySeekableByteChannel.forFiles(*parts.toTypedArray())
    }

    private fun openZip(archive: File, charset: NameCharset): ZipFile {
        val channel = channel(archive)
        return try {
            ZipFile(channel, archive.name, charset.encoding, true)
        } catch (e: Throwable) {
            channel.close()
            throw e
        }
    }

    private fun openSevenZ(archive: File): SevenZFile {
        val channel = channel(archive)
        return try {
            SevenZFile(channel)
        } catch (e: Throwable) {
            channel.close()
            throw e
        }
    }

    /**
     * The code page to offer first: UTF-8 when the unmarked names of a zip are all valid UTF-8 (zips made on
     * phones, Macs and Linux), which Shift-JIS names practically never are. Japanese otherwise.
     */
    fun likelyCharset(archive: File): NameCharset = runCatching {
        if (!isZip(archive)) return@runCatching NameCharset.JAPANESE
        openZip(archive, NameCharset.UTF8).use { zip ->
            var nonAscii = false
            for (e in zip.entriesInPhysicalOrder) {
                val raw = e.rawName
                if (e.generalPurposeBit.usesUTF8ForNames() || raw.all { it >= 0 }) continue
                nonAscii = true
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)) // throws on anything else
            }
            if (nonAscii) NameCharset.UTF8 else NameCharset.JAPANESE
        }
    }.getOrDefault(NameCharset.JAPANESE)

    fun preview(archive: File, charset: NameCharset, limit: Int = 12): Preview {
        val names = ArrayList<String>()
        var count = 0
        var bytes = 0L
        fun add(entry: Entry) {
            count++
            bytes += entry.size.coerceAtLeast(0)
            if (names.size < limit) names.add(entry.name)
        }
        if (isZip(archive)) {
            openZip(archive, charset).use { zip ->
                for (e in zip.entriesInPhysicalOrder) add(Entry(e.name, e.isDirectory, e.size))
            }
        } else {
            openSevenZ(archive).use { seven -> for (e in seven.entries) add(Entry(e.name, e.isDirectory, e.size)) }
        }
        return Preview(names, count, bytes)
    }

    /** The '/' separated segments of an entry name; empty for entries to skip. Rejects paths leaving the folder. */
    fun safeSegments(name: String): List<String> {
        val path = name.replace('\\', '/')
        if (path.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(path)) throw ArchiveProblem(Problem.UNSAFE_PATH, name)
        val segments = path.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.any { it == ".." }) throw ArchiveProblem(Problem.UNSAFE_PATH, name)
        if (segments.firstOrNull() == "__MACOSX" || segments.lastOrNull() == ".DS_Store") return emptyList()
        // Characters Android shared storage refuses.
        return segments.map { it.replace(Regex("""[:*?"<>|\u0000-\u001f]"""), "_") }
    }

    /** The single folder every entry lives in, or null. */
    private fun commonTopFolder(entries: List<Pair<List<String>, Boolean>>): String? {
        val top = entries.firstOrNull()?.first?.first() ?: return null
        return top.takeIf { entries.all { (segments, isDirectory) -> segments.first() == top && (segments.size > 1 || isDirectory) } }
    }

    private fun freeName(parent: File, name: String): File {
        var target = File(parent, name)
        var number = 2
        while (target.exists()) target = File(parent, "$name (${number++})")
        return target
    }

    /**
     * Unpacks [archive] into a new folder of [parent] and returns it. The folder gets its final name only when
     * everything was written; on failure or cancel nothing is left behind.
     */
    @Throws(IOException::class)
    fun extract(
        archive: File, charset: NameCharset, parent: File = archive.parentFile!!,
        cancelled: () -> Boolean = { false },
        freeSpace: (File) -> Long = { it.usableSpace },
        progress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ): File {
        val zip = if (isZip(archive)) openZip(archive, charset) else null
        val seven = if (zip == null) openSevenZ(archive) else null
        try {
            val entries = ArrayList<Entry>()
            val zipEntries = zip?.entriesInPhysicalOrder?.toList().orEmpty()
            for (e in zipEntries) {
                if (e.generalPurposeBit.usesEncryption()) throw ArchiveProblem(Problem.ENCRYPTED, e.name)
                if (!zip!!.canReadEntryData(e)) throw ArchiveProblem(Problem.UNSUPPORTED, e.name)
                entries.add(Entry(e.name, e.isDirectory, e.size))
            }
            seven?.entries?.forEach { entries.add(Entry(it.name, it.isDirectory, it.size)) }

            // Every name is checked before the first byte is written.
            val segments = entries.map { safeSegments(it.name) }
            val kept = segments.indices.filter { segments[it].isNotEmpty() }
            if (kept.none { !entries[it].isDirectory }) throw ArchiveProblem(Problem.EMPTY)
            val total = kept.sumOf { entries[it].size.coerceAtLeast(0) }
            if (total + SPACE_MARGIN > freeSpace(parent)) throw ArchiveProblem(Problem.NO_SPACE)

            val topFolder = commonTopFolder(kept.map { segments[it] to entries[it].isDirectory })
            val name = ShortcutCreator.sanitizeName(topFolder ?: baseName(archive).substringBeforeLast('.'))
            // Left over from extractions that were killed; they are hidden and can take gigabytes.
            parent.listFiles().orEmpty().filter { it.name.startsWith(TEMP_PREFIX) }.forEach { FileOps.delete(it) }
            val temp = File(parent, TEMP_PREFIX + name)
            if (!temp.mkdirs()) throw IOException("Cannot create ${temp.path}")
            var finished = false
            try {
                val root = temp.canonicalPath + File.separator
                val buffer = ByteArray(BUFFER)
                var done = 0L
                fun target(index: Int): File? {
                    val relative = if (topFolder != null) segments[index].drop(1) else segments[index]
                    if (relative.isEmpty()) return null
                    val file = File(temp, relative.joinToString("/"))
                    if (!file.canonicalPath.startsWith(root)) throw ArchiveProblem(Problem.UNSAFE_PATH, entries[index].name)
                    return file
                }
                fun write(file: File, read: (ByteArray) -> Int) {
                    file.parentFile?.mkdirs()
                    FileOutputStream(file).use { out ->
                        while (true) {
                            if (cancelled()) throw ArchiveProblem(Problem.CANCELLED)
                            val length = read(buffer)
                            if (length < 0) break
                            out.write(buffer, 0, length)
                            done += length
                            progress(done, total)
                        }
                    }
                }
                if (zip != null) {
                    for (index in kept) {
                        if (cancelled()) throw ArchiveProblem(Problem.CANCELLED)
                        val file = target(index) ?: continue
                        if (entries[index].isDirectory) file.mkdirs()
                        else zip.getInputStream(zipEntries[index]).use { input: InputStream -> write(file) { input.read(it) } }
                    }
                } else {
                    // 7z data is one stream: entries have to be read in order.
                    var index = 0
                    while (seven!!.nextEntry != null) {
                        if (cancelled()) throw ArchiveProblem(Problem.CANCELLED)
                        val current = index++
                        if (segments[current].isEmpty()) continue
                        val file = target(current) ?: continue
                        if (entries[current].isDirectory) file.mkdirs()
                        else write(file) { if (entries[current].size == 0L) -1 else seven.read(it) }
                    }
                }
                val result = freeName(parent, name)
                if (!temp.renameTo(result)) throw ArchiveProblem(Problem.RENAME, result.name)
                finished = true
                return result
            } finally {
                if (!finished) temp.deleteRecursively()
            }
        } catch (e: OutOfMemoryError) {
            // A dictionary of hundreds of MB, as "ultra" settings use, does not fit in the app.
            throw ArchiveProblem(Problem.UNSUPPORTED, "not enough memory")
        } catch (e: ArchiveProblem) {
            throw e
        } catch (e: IOException) {
            val message = e.message.orEmpty()
            // BCJ2 (7-Zip "ultra") and PPMd.
            if (seven != null && (message.startsWith("Multi input/output") || message.startsWith("Unsupported compression")))
                throw ArchiveProblem(Problem.UNSUPPORTED, if (message.startsWith("Multi")) "BCJ2" else "PPMd")
            throw e
        } finally {
            zip?.close()
            seven?.close()
        }
    }
}
