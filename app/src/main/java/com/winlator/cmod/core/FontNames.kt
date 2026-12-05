package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile

/** Reads a font file's family name (OpenType/TrueType 'name' table, first font of a collection). */
object FontNames {
    @JvmStatic
    fun familyName(file: File): String? = try {
        RandomAccessFile(file, "r").use { read(it) }
    } catch (e: Exception) {
        null
    }

    private fun read(f: RandomAccessFile): String? {
        var offset = 0L
        f.seek(0)
        if (f.readInt() == 0x74746366) { // 'ttcf'
            f.seek(12)
            offset = f.readInt().toLong() and 0xffffffffL
        }
        f.seek(offset + 4)
        val tables = f.readUnsignedShort()
        var nameOffset = -1L
        for (i in 0 until minOf(tables, 256)) {
            f.seek(offset + 12 + i * 16L)
            val tag = f.readInt()
            f.skipBytes(4)
            val tableOffset = f.readInt().toLong() and 0xffffffffL
            if (tag == 0x6e616d65) { nameOffset = tableOffset; break } // 'name'
        }
        if (nameOffset < 0) return null
        f.seek(nameOffset + 2)
        val count = f.readUnsignedShort()
        val strings = nameOffset + f.readUnsignedShort()
        var best: String? = null
        var bestScore = -1
        for (i in 0 until minOf(count, 2048)) {
            f.seek(nameOffset + 6 + i * 12L)
            val platform = f.readUnsignedShort()
            val encoding = f.readUnsignedShort()
            val language = f.readUnsignedShort()
            val nameId = f.readUnsignedShort()
            val length = f.readUnsignedShort()
            val stringOffset = f.readUnsignedShort()
            if (nameId != 1 || length == 0 || length > 512) continue
            // Windows Unicode English first (the name GDI programs use), then any Windows Unicode, then Mac Roman.
            val score = when {
                platform == 3 && (encoding == 1 || encoding == 10) && language == 0x409 -> 3
                platform == 3 && (encoding == 1 || encoding == 10) -> 2
                platform == 1 && encoding == 0 -> 1
                else -> continue
            }
            if (score <= bestScore) continue
            val bytes = ByteArray(length)
            f.seek(strings + stringOffset)
            f.readFully(bytes)
            best = if (platform == 3) String(bytes, Charsets.UTF_16BE) else String(bytes, Charsets.ISO_8859_1)
            bestScore = score
        }
        return best?.trim()?.takeIf { it.isNotEmpty() && it.length < 32 }
    }
}
