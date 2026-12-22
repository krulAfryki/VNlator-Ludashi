package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The few facts about a Windows program that decide how it is started, read from its headers only. */
class ExeFile private constructor(
    val kind: Kind,
    val sections: List<Section> = emptyList(),
    /** Index of the section that holds the entry point, -1 if none does. */
    val entrySection: Int = -1,
    val dotNet: Boolean = false,
) {
    enum class Kind { PE32, PE64, WIN16, DOS, OTHER }

    data class Section(val name: String, val address: Long, val size: Long)

    /** Packers and copy protections change code while it runs, which WoWBox64 handles worse than FEXCore. */
    val packed: Boolean
        get() {
            if (kind != Kind.PE32 && kind != Kind.PE64) return false
            if (sections.any { s -> PACKER_SECTIONS.any { s.name.lowercase().startsWith(it) } }) return true
            // Code starts in an oddly named section behind the usual ones.
            val entry = sections.getOrNull(entrySection) ?: return false
            return entrySection >= 2 && entrySection >= sections.size - 2 && entry.name.lowercase() !in USUAL_CODE
        }

    companion object {
        private val PACKER_SECTIONS = listOf(".aspack", ".adata", "aspack", ".themida", ".winlice", ".enigma", ".vmp",
            ".securom", ".cms_t", ".cms_d", ".sforce", "stxt371", "stxt774", ".petite", "pec1", "pec2", ".mpress",
            ".nsp0", "pebundle", ".arma")
        private val USUAL_CODE = setOf("", ".text", "code", ".code", ".itext", "init", ".init", "upx0", "upx1", "upx2",
            ".textbss", ".orpc", "text", "page", ".rsrc")

        @JvmStatic
        fun read(file: File?): ExeFile? {
            if (file == null || !file.isFile) return null
            return try { RandomAccessFile(file, "r").use(::parse) } catch (e: Exception) { null }
        }

        private fun parse(f: RandomAccessFile): ExeFile {
            fun at(pos: Long, len: Int): ByteBuffer {
                val b = ByteArray(len)
                f.seek(pos)
                f.readFully(b)
                return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            }
            if (f.length() < 0x40 || at(0, 2).short.toInt() != 0x5a4d) return ExeFile(Kind.OTHER)
            val header = at(0x3c, 4).int.toLong() and 0xffffffffL
            if (header < 0x40 || header + 24 > f.length()) return ExeFile(Kind.DOS)
            val magic = at(header, 4).int
            if (magic and 0xffff == 0x454e) return ExeFile(Kind.WIN16) // "NE"
            if (magic != 0x4550) return ExeFile(Kind.DOS)
            val coff = at(header + 4, 20)
            val count = minOf(coff.getShort(2).toInt() and 0xffff, 96)
            val optionalSize = coff.getShort(16).toInt() and 0xffff
            val optional = at(header + 24, minOf(optionalSize, 240))
            val wide = optional.getShort(0).toInt() and 0xffff == 0x20b
            val entry = optional.getInt(16).toLong() and 0xffffffffL
            val clr = (if (wide) 112 else 96) + 14 * 8 // IMAGE_DIRECTORY_ENTRY_COM_DESCRIPTOR
            val dotNet = clr + 8 <= optional.capacity() && optional.getInt(clr) != 0
            val table = at(header + 24 + optionalSize, count * 40)
            val sections = (0 until count).map { i ->
                val name = ByteArray(8) { table.get(i * 40 + it) }.takeWhile { it != 0.toByte() }.toByteArray()
                Section(String(name, Charsets.ISO_8859_1).trim(), table.getInt(i * 40 + 12).toLong() and 0xffffffffL,
                    maxOf(table.getInt(i * 40 + 8).toLong() and 0xffffffffL, table.getInt(i * 40 + 16).toLong() and 0xffffffffL))
            }
            return ExeFile(if (wide) Kind.PE64 else Kind.PE32, sections,
                sections.indexOfFirst { entry in it.address until it.address + it.size }, dotNet)
        }
    }
}
