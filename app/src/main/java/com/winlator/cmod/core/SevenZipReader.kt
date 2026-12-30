package com.winlator.cmod.core

import java.io.File
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Reads an archive with the bundled 7-Zip (RAR, and the 7z methods the Java reader lacks). 7-Zip only lists and streams:
 * the files are created by the caller, so names are checked here and no link can appear on disk.
 */
internal class SevenZipReader(private val tool: (Array<String>) -> ProcessBuilder, private val archive: File) {
    class Item(val name: String, val isDirectory: Boolean, val size: Long, val isLink: Boolean, val isEncrypted: Boolean)

    /** 7-Zip's messages; [items] are in the order [stream] writes their data. */
    class Listing(val items: List<Item>, val exitCode: Int, val messages: String)

    class Result(val exitCode: Int, val messages: String)

    // "-p" is an empty password: without it 7-Zip stops to ask for one.
    private fun start(command: String, vararg switches: String): Process {
        val arguments = arrayOf(command, *switches, "-p", "-bd", "-y", "-sccUTF-8", "--", archive.absolutePath)
        return tool(arguments).start().also { it.outputStream.close() }
    }

    private fun drain(input: InputStream, into: StringBuilder) = thread(isDaemon = true) {
        runCatching {
            input.bufferedReader().forEachLine { synchronized(into) { if (into.length < MESSAGES) into.appendLine(it) } }
        }
    }

    fun list(): Listing {
        val process = start("l", "-slt")
        val messages = StringBuilder()
        val errors = drain(process.errorStream, messages)
        val lines = process.inputStream.bufferedReader().readLines()
        val exitCode = process.waitFor()
        errors.join()
        // Above the last rule are the properties of the archive (and, for name.7z.001, of the split around it).
        val start = lines.lastIndexOf("----------")
        lines.take(start.coerceAtLeast(0)).filter { it.startsWith("ERROR") }.forEach { messages.appendLine(it) }
        if (start < 0) {
            lines.forEach { messages.appendLine(it) }
            return Listing(emptyList(), exitCode, messages.toString())
        }
        val items = ArrayList<Item>()
        val fields = HashMap<String, String>()
        fun finish() {
            val name = fields["Path"] ?: return
            val attributes = fields["Attributes"].orEmpty()
            // 7z gives Windows attribute letters in any order ("HD", "RD"), then the Unix mode if there is one.
            val directory = fields["Folder"] == "+" || 'D' in attributes.substringBefore(' ')
            val link = LINKS.any { !fields[it].isNullOrEmpty() } || UNIX_LINK.containsMatchIn(attributes)
            val size = if (directory) 0L else fields["Size"]?.toLongOrNull() ?: -1L
            items.add(Item(name, directory, size, link, fields["Encrypted"] == "+"))
            fields.clear()
        }
        for (line in lines.drop(start + 1)) {
            val at = line.indexOf(" = ")
            if (at <= 0) continue
            val key = line.substring(0, at)
            if (key == "Path") finish()
            fields[key] = line.substring(at + 3)
        }
        finish()
        return Listing(items, exitCode, messages.toString())
    }

    /** Every file's data, one after the other. [read] must consume the stream; the process is stopped if it throws. */
    fun stream(read: (InputStream) -> Unit): Result {
        val process = start("x", "-so")
        val messages = StringBuilder()
        val errors = drain(process.errorStream, messages)
        var finished = false
        try {
            process.inputStream.use(read)
            val exitCode = process.waitFor()
            errors.join()
            finished = true
            return Result(exitCode, messages.toString())
        } finally {
            if (!finished) process.destroy()
        }
    }

    private companion object {
        const val MESSAGES = 16 * 1024
        val LINKS = listOf("Symbolic Link", "Hard Link", "Copy Link")
        val UNIX_LINK = Regex("""(^| )l[r-][w-][xsS-][r-][w-][xsS-][r-][w-][xtT-]""")
    }
}
