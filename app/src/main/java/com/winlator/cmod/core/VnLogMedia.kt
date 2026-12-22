package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/** Container and codec of a movie file, judged from its headers only. No Android code. */
object VnLogMedia {
    val EXTENSIONS = setOf("mpg", "mpeg", "m1v", "m2v", "wmv", "asf", "avi", "mp4", "m4v", "mov", "webm", "mkv", "ogv", "dat")
    private const val CHUNK = 256 * 1024

    fun sniff(file: File): String = try {
        RandomAccessFile(file, "r").use { f ->
            val head = ByteArray(minOf(f.length(), CHUNK.toLong()).toInt())
            f.readFully(head)
            var tail = ByteArray(0)
            if (f.length() > CHUNK) {
                tail = ByteArray(CHUNK)
                f.seek(f.length() - CHUNK)
                f.readFully(tail)
            }
            describe(head, tail)
        }
    } catch (e: java.io.IOException) {
        "unreadable"
    }

    private fun ByteArray.u(i: Int) = if (i < size) this[i].toInt() and 0xff else 0
    private fun ByteArray.le16(i: Int) = u(i) or (u(i + 1) shl 8)
    private fun ByteArray.le32(i: Int) = le16(i).toLong() or (le16(i + 2).toLong() shl 16)
    private fun ByteArray.fourcc(i: Int) = String(CharArray(4) { u(i + it).let { c -> if (c in 32..126) c.toChar() else '?' } })

    private fun ByteArray.find(pattern: ByteArray, from: Int = 0): Int {
        outer@ for (i in from..size - pattern.size) {
            for (j in pattern.indices) if (this[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }

    private fun ByteArray.find(text: String, from: Int = 0) = find(text.toByteArray(Charsets.ISO_8859_1), from)

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun describe(head: ByteArray, tail: ByteArray = ByteArray(0)): String {
        if (head.size < 12) return "too short"
        return when {
            head.le32(0) == 0xBA010000L -> "MPEG program stream (MPEG-${if (head.u(4) and 0xC0 == 0x40) 2 else 1})${mpegSize(head)}"
            head.le32(0) == 0xB3010000L -> "MPEG video stream${mpegSize(head)}"
            head.find(hex("3026B2758E66CF11")) == 0 -> "ASF/WMV${asfCodecs(head)}"
            head.fourcc(0) == "RIFF" && head.fourcc(8) == "AVI " -> "AVI${aviCodecs(head)}"
            head.fourcc(4) == "ftyp" || head.fourcc(4) == "moov" || head.fourcc(4) == "mdat" -> "MP4/MOV brand=${head.fourcc(8)}${mp4Codecs(head, tail)}"
            head.fourcc(0) == "OggS" -> "Ogg${listOf("theora", "vorbis", "OpusHead").filter { head.find(it) >= 0 }.joinToString("") { " $it" }}"
            head.le32(0) == 0xA3DF451AL -> "Matroska/WebM${listOf("V_VP8", "V_VP9", "V_AV1", "V_MPEG4", "A_VORBIS", "A_OPUS", "A_AAC").filter { head.find(it) >= 0 }.joinToString("") { " $it" }}"
            head.fourcc(0) == "RIFF" -> "RIFF ${head.fourcc(8)}"
            else -> "unknown header " + head.take(8).joinToString("") { "%02x".format(Locale.US, it) } + " (not a standard movie file or encrypted)"
        }
    }

    private fun mpegSize(head: ByteArray): String {
        val at = head.find(hex("000001B3"))
        if (at < 0 || at + 8 > head.size) return ""
        val width = (head.u(at + 4) shl 4) or (head.u(at + 5) shr 4)
        val height = ((head.u(at + 5) and 0x0f) shl 8) or head.u(at + 6)
        return " ${width}x$height"
    }

    private fun asfCodecs(head: ByteArray): String {
        val out = StringBuilder()
        // Stream properties objects: media type GUID, then type specific data 54 bytes into the object.
        var at = head.find(hex("9107DCB7B7A9CF118EE600C00C205365"))
        while (at >= 0) {
            val video = head.find(hex("C0EF19BC4D5BCF11A8FD00805F5C442B"), at) == at + 24
            val data = at + 78
            if (video) {
                // width, height, flags, format size, then a BITMAPINFOHEADER.
                out.append(" video=${head.fourcc(data + 11 + 16)} ${head.le32(data)}x${head.le32(data + 4)}")
            } else if (head.find(hex("409E69F84D5BCF11A8FD00805F5C442B"), at) == at + 24) {
                out.append(" audio=0x${head.le16(data).toString(16)}")
            }
            at = head.find(hex("9107DCB7B7A9CF118EE600C00C205365"), at + 16)
        }
        return out.toString()
    }

    private fun aviCodecs(head: ByteArray): String {
        val out = StringBuilder()
        val main = head.find("avih")
        var at = head.find("strh")
        while (at >= 0) {
            val type = head.fourcc(at + 8)
            val format = head.find("strf", at)
            if (type == "vids") {
                val compression = if (format >= 0) head.fourcc(format + 8 + 16) else "?"
                out.append(" video=${head.fourcc(at + 12)}/$compression")
                if (main >= 0) out.append(" ${head.le32(main + 8 + 32)}x${head.le32(main + 8 + 36)}")
            } else if (type == "auds" && format >= 0) out.append(" audio=0x${head.le16(format + 8).toString(16)}")
            at = head.find("strh", at + 4)
        }
        return out.toString()
    }

    private fun mp4Codecs(head: ByteArray, tail: ByteArray): String {
        val found = listOf("avc1", "hvc1", "hev1", "mp4v", "av01", "vp09", "wvc1", "mp4a", "ac-3", "alac")
            .filter { head.find(it, 16) >= 0 || tail.find(it) >= 0 }
        return if (found.isEmpty()) "" else " codecs=" + found.joinToString()
    }
}
