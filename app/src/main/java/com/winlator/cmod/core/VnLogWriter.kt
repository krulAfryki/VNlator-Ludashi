package com.winlator.cmod.core

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Size-capped log file that keeps the start and the end of a session. The first [headLimit] bytes
 * go into the file itself; later lines rotate through two tail files next to it, which [close]
 * appends to the file (they stay on disk if the app dies). No Android code.
 */
class VnLogWriter(private val file: File, private val headLimit: Long = 10L shl 20, private val tailLimit: Long = 4L shl 20) {
    private var main: OutputStream? = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private var headBytes = 0L
    private var tail: OutputStream? = null
    private var tailBytes = 0L
    private var tailIndex = 0
    private val partLines = longArrayOf(0, 0)
    private var droppedLines = 0L
    private var closed = false

    private fun part(i: Int) = File(file.path.removeSuffix(".txt") + ".tail${i + 1}.txt")

    @Synchronized
    fun write(line: String) {
        if (closed) return
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (tail == null && headBytes + bytes.size <= headLimit) {
            main!!.write(bytes)
            headBytes += bytes.size
            return
        }
        if (tail == null) {
            main!!.write("[vnlog] size limit reached: the rest is kept as a rolling tail\n".toByteArray())
            main!!.flush()
            tail = BufferedOutputStream(FileOutputStream(part(0)), 64 * 1024)
        } else if (tailBytes + bytes.size > tailLimit) {
            tail!!.close()
            tailIndex = 1 - tailIndex
            droppedLines += partLines[tailIndex]
            partLines[tailIndex] = 0
            tailBytes = 0
            tail = BufferedOutputStream(FileOutputStream(part(tailIndex)), 64 * 1024)
        }
        tail!!.write(bytes)
        tailBytes += bytes.size
        partLines[tailIndex]++
    }

    @Synchronized
    fun flush() {
        if (closed) return
        main?.flush()
        tail?.flush()
    }

    /** Appends the tail and [footer] to the file and removes the parts. */
    @Synchronized
    fun close(footer: List<String> = emptyList()) {
        if (closed) return
        closed = true
        val out = main ?: return
        tail?.let {
            it.close()
            out.write("[vnlog] $droppedLines lines dropped here; the last part of the session follows\n".toByteArray())
            for (i in intArrayOf(1 - tailIndex, tailIndex)) {
                val p = part(i)
                if (p.isFile) {
                    p.inputStream().use { input -> input.copyTo(out) }
                    p.delete()
                }
            }
        }
        for (line in footer) out.write((line + "\n").toByteArray(Charsets.UTF_8))
        out.close()
        main = null
    }
}
