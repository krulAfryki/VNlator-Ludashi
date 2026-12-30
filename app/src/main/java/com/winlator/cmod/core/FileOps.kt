package com.winlator.cmod.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files

/**
 * Copy, move and delete for the file manager. Links are never followed: a Wine prefix links z: to the whole file system
 * and d: to the user's storage. A paste never touches what it replaces before the new copy is complete. No Android code.
 */
object FileOps {
    enum class Problem { SAME, INTO_ITSELF, OVER_SOURCE }

    private const val PENDING = ".vnpaste-"
    private const val OLD = ".vnreplaced-"

    private fun isLink(file: File) = Files.isSymbolicLink(file.toPath())

    private fun canonical(file: File) = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

    /** Shared storage ignores case, so does this. */
    private fun inside(child: String, parent: String) = child.startsWith(parent.trimEnd('/') + "/", true)

    /** Why [source] cannot be pasted as [dest], or null. */
    @JvmStatic
    fun problem(source: File, dest: File): Problem? {
        val from = canonical(source)
        val to = canonical(dest)
        return when {
            from.equals(to, true) -> Problem.SAME
            inside(to, from) -> Problem.INTO_ITSELF
            inside(from, to) -> Problem.OVER_SOURCE // replacing a folder that holds the source would delete it
            else -> null
        }
    }

    /** Deletes [file] and everything in it; a link is removed, not what it points to. False when something stayed. */
    @JvmStatic
    fun delete(file: File): Boolean {
        var all = true
        if (!isLink(file) && file.isDirectory) for (child in file.listFiles().orEmpty()) all = delete(child) && all
        return file.delete() && all
    }

    /** Bytes of the files below [file], links not counted. */
    @JvmStatic
    fun size(file: File): Long = when {
        isLink(file) -> 0
        file.isDirectory -> file.listFiles().orEmpty().sumOf { size(it) }
        else -> file.length()
    }

    private fun copy(source: File, dest: File, cancelled: () -> Boolean, progress: (Long) -> Unit, buffer: ByteArray) {
        if (cancelled()) return
        if (isLink(source)) {
            // Shared storage has no links; a link that cannot be made is left out.
            runCatching { Files.createSymbolicLink(dest.toPath(), Files.readSymbolicLink(source.toPath())) }
        } else if (source.isDirectory) {
            if (!dest.isDirectory && !dest.mkdirs()) throw IOException("Failed to create dir: ${dest.name}")
            val children = source.list() ?: throw IOException("Cannot read ${source.name}")
            for (name in children) copy(File(source, name), File(dest, name), cancelled, progress, buffer)
        } else {
            var written = 0L
            FileInputStream(source).use { input ->
                FileOutputStream(dest).use { out ->
                    while (!cancelled()) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        out.write(buffer, 0, length)
                        written += length
                        progress(length.toLong())
                    }
                    out.fd.sync()
                }
            }
            if (!cancelled() && written != source.length()) throw IOException("Incomplete copy of ${source.name}")
        }
    }

    private fun unused(parent: File?, prefix: String, name: String): File {
        var file = File(parent, prefix + name)
        var number = 2
        while (file.exists()) file = File(parent, "$prefix${number++}-$name")
        return file
    }

    /** Puts [from] at [dest]; an existing [dest] is deleted only after that worked. */
    private fun swapIn(from: File, dest: File): Boolean {
        if (!dest.exists() && !isLink(dest)) return from.renameTo(dest)
        val old = unused(dest.parentFile, OLD, dest.name)
        if (!dest.renameTo(old)) return false
        if (!from.renameTo(dest)) {
            old.renameTo(dest)
            return false
        }
        delete(old)
        return true
    }

    /**
     * Copies or moves [source] to [dest], replacing what is there. Returns false when cancelled. On cancel or error
     * the source and the old [dest] are as before.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun paste(source: File, dest: File, move: Boolean, cancelled: () -> Boolean, progress: (Long) -> Unit): Boolean {
        problem(source, dest)?.let { throw IOException(it.name) }
        if (move && swapIn(source, dest)) return true
        val pending = unused(dest.parentFile, PENDING, dest.name)
        var finished = false
        try {
            copy(source, pending, cancelled, progress, ByteArray(256 * 1024))
            if (cancelled()) return false
            if (!swapIn(pending, dest)) throw IOException("Cannot replace ${dest.name}")
            finished = true
        } finally {
            if (!finished) delete(pending)
        }
        if (move) delete(source)
        return true
    }
}
