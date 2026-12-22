package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.ln

/** What the headers of a Windows program say about it. No Android code. */
object VnLogPe {
    data class Section(val name: String, val virtualSize: Long, val rawSize: Long, val entropy: Double)

    data class Info(
        val format: String,
        val machine: Int = 0,
        val pe32Plus: Boolean = false,
        val subsystem: Int = 0,
        val largeAddressAware: Boolean = false,
        val dll: Boolean = false,
        val dotNet: Boolean = false,
        val entryRva: Long = 0,
        val sections: List<Section> = emptyList(),
        val imports: List<String> = emptyList(),
        val version: Map<String, String> = emptyMap(),
        val versionLanguage: Int = -1,
        val requestedLevel: String? = null
    ) {
        val machineName get() = when (machine) { 0x14c -> "i386"; 0x8664 -> "x86_64"; 0xaa64 -> "arm64"; else -> "0x" + machine.toString(16) }

        val oddSections get() = sections.filter { s -> COMMON.none { it.equals(s.name, true) } }.map { it.name }

        /** Unusual names or compressed code: a packer or copy protection. */
        val looksPacked get() = sections.any { s -> PACKERS.any { s.name.lowercase(Locale.ROOT).startsWith(it) } } ||
            (oddSections.isNotEmpty() && sections.any { it.entropy > 7.2 && it.name != ".rsrc" })

        fun describe(): List<String> {
            if (format != "PE") return listOf("format=$format")
            val out = ArrayList<String>()
            out.add("pe: $machineName ${if (pe32Plus) "PE32+" else "PE32"} subsystem=${if (subsystem == 2) "gui" else if (subsystem == 3) "console" else subsystem.toString()}" +
                " largeAddressAware=${if (largeAddressAware) "yes" else "no"}${if (dotNet) " .NET" else ""}${if (dll) " dll" else ""}" +
                " entryRva=0x${entryRva.toString(16)}${requestedLevel?.let { " manifestLevel=$it" } ?: ""}")
            out.add("sections: " + sections.joinToString { String.format(Locale.US, "%s(v=%d r=%d e=%.1f)", it.name, it.virtualSize, it.rawSize, it.entropy) })
            if (oddSections.isNotEmpty()) out.add("unusual section names: $oddSections${if (looksPacked) " (packer/protection likely)" else ""}")
            if (imports.isNotEmpty()) out.add("imports: " + imports.joinToString())
            if (version.isNotEmpty()) out.add("version resource (lang=0x${versionLanguage.coerceAtLeast(0).toString(16)}): " + version.entries.joinToString { "${it.key}=${it.value}" })
            return out
        }
    }

    private val COMMON = listOf(".text", ".data", ".rdata", ".rsrc", ".reloc", ".idata", ".edata", ".bss", ".pdata", ".tls", ".crt", ".xdata",
        ".gfids", ".didat", ".00cfg", ".eh_fram", "code", "data", "bss", ".code", "text", "idata", "rsrc", "reloc", ".ctors", ".dtors",
        ".stab", ".stabstr", ".textbss", ".sdata", ".itext", ".eh_frame", ".CRT", ".buildid")
    private val PACKERS = listOf("upx", ".upx", ".aspack", ".adata", ".themida", ".winlice", ".vmp", ".enigma", ".mpress", ".petite", "pec", ".nsp", ".boom", ".perplex", ".securom", ".cms_", ".bind")

    fun read(file: File): Info = try {
        RandomAccessFile(file, "r").use { parse(it) }
    } catch (e: Exception) {
        Info("unreadable: ${e.javaClass.simpleName}")
    }

    private fun RandomAccessFile.bytes(at: Long, count: Int): ByteBuffer {
        val n = minOf(count.toLong(), length() - at).coerceAtLeast(0).toInt()
        val data = ByteArray(n)
        seek(at)
        readFully(data)
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xffff
    private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and 0xffffffffL

    private fun parse(f: RandomAccessFile): Info {
        val mz = f.bytes(0, 0x40)
        if (mz.limit() < 0x40 || mz.u16(0) != 0x5a4d) return Info("not a Windows program")
        val pe = mz.u32(0x3c)
        if (pe == 0L || pe + 24 > f.length()) return Info("DOS program (no PE header)")
        val head = f.bytes(pe, 24 + 240 + 96 * 40)
        if (head.u16(0) == 0x454e) return Info("16-bit Windows (NE)")
        if (head.u32(0) != 0x4550L) return Info("DOS program (no PE header)")
        val machine = head.u16(4)
        val count = minOf(head.u16(6), 96)
        val optSize = head.u16(20)
        val characteristics = head.u16(22)
        val opt = 24
        val plus = head.u16(opt) == 0x20b
        val dirs = opt + if (plus) 112 else 96
        val dirCount = head.u32(opt + if (plus) 108 else 92).toInt()
        fun dir(i: Int) = if (i < dirCount && dirs + i * 8 + 8 <= head.limit()) head.u32(dirs + i * 8) to head.u32(dirs + i * 8 + 4) else 0L to 0L

        class Raw(val name: String, val va: Long, val vsize: Long, val raw: Long, val rawSize: Long)
        val table = f.bytes(pe + 24 + optSize, count * 40)
        val raws = (0 until table.limit() / 40).map { i ->
            val o = i * 40
            var len = 0
            while (len < 8 && table.get(o + len) != 0.toByte()) len++
            val name = String(ByteArray(len) { table.get(o + it) }, Charsets.ISO_8859_1)
            Raw(name, table.u32(o + 12), table.u32(o + 8), table.u32(o + 20), table.u32(o + 16))
        }
        fun offset(rva: Long): Long {
            val s = raws.firstOrNull { rva >= it.va && rva < it.va + maxOf(it.vsize, it.rawSize) } ?: return -1
            val at = s.raw + (rva - s.va)
            return if (at < f.length()) at else -1
        }
        val sections = raws.map { Section(it.name, it.vsize, it.rawSize, entropy(f.bytes(it.raw, minOf(it.rawSize, 65536L).toInt()))) }

        val imports = ArrayList<String>()
        var descriptor = offset(dir(1).first)
        while (descriptor >= 0 && imports.size < 80) {
            val d = f.bytes(descriptor, 20)
            if (d.limit() < 20 || d.u32(12) == 0L) break
            val at = offset(d.u32(12))
            if (at < 0) break
            val name = f.bytes(at, 96)
            var len = 0
            while (len < name.limit() && name.get(len) != 0.toByte()) len++
            imports.add(String(ByteArray(len) { name.get(it) }, Charsets.ISO_8859_1))
            descriptor += 20
        }

        var version: Map<String, String> = emptyMap()
        var language = -1
        var level: String? = null
        val resources = dir(2).first
        if (resources != 0L) {
            val base = offset(resources)
            if (base >= 0) {
                fun entries(at: Long): List<Pair<Long, Long>> {
                    val h = f.bytes(at, 16)
                    if (h.limit() < 16) return emptyList()
                    val n = minOf(h.u16(12) + h.u16(14), 256)
                    val e = f.bytes(at + 16, n * 8)
                    return (0 until e.limit() / 8).map { e.u32(it * 8) to e.u32(it * 8 + 4) }
                }
                /** The first resource of a type: its bytes and language. */
                fun first(type: Long): Pair<ByteBuffer, Int>? {
                    var next = entries(base).firstOrNull { it.first == type }?.second ?: return null
                    var lang = 0
                    var depth = 0
                    while (next and 0x80000000L != 0L && depth++ < 3) {
                        val e = entries(base + (next and 0x7fffffffL)).firstOrNull() ?: return null
                        lang = e.first.toInt()
                        next = e.second
                    }
                    val d = f.bytes(base + next, 16)
                    if (d.limit() < 8) return null
                    val at = offset(d.u32(0))
                    if (at < 0) return null
                    return f.bytes(at, minOf(d.u32(4), 16384L).toInt()) to lang
                }
                first(16)?.let { (data, lang) -> version = versionStrings(data); language = lang }
                first(24)?.let { (data, _) ->
                    val xml = String(ByteArray(data.limit()) { data.get(it) }, Charsets.UTF_8)
                    level = Regex("""requestedExecutionLevel[^>]*level\s*=\s*["'](\w+)""").find(xml)?.groupValues?.get(1)
                }
            }
        }
        return Info("PE", machine, plus, head.u16(opt + 68), characteristics and 0x20 != 0, characteristics and 0x2000 != 0,
            dir(14).first != 0L, head.u32(opt + 16), sections, imports, version, language, level)
    }

    /** String table values of a VS_VERSIONINFO block, read by looking for the key names. */
    private fun versionStrings(data: ByteBuffer): Map<String, String> {
        val text = String(CharArray(data.limit() / 2) { data.getChar(it * 2) })
        val out = LinkedHashMap<String, String>()
        for (key in listOf("CompanyName", "ProductName", "FileDescription", "FileVersion", "OriginalFilename", "InternalName")) {
            var at = text.indexOf(key + "\u0000")
            if (at < 0) continue
            at += key.length
            while (at < text.length && text[at] == '\u0000') at++
            val end = text.indexOf('\u0000', at).let { if (it < 0) text.length else it }
            val value = text.substring(at, end).trim()
            if (value.isNotEmpty() && value.length < 120) out[key] = value
        }
        return out
    }

    fun entropy(data: ByteBuffer): Double {
        val n = data.limit()
        if (n == 0) return 0.0
        val counts = IntArray(256)
        for (i in 0 until n) counts[data.get(i).toInt() and 0xff]++
        var e = 0.0
        for (c in counts) if (c > 0) { val p = c.toDouble() / n; e -= p * ln(p) }
        return e / ln(2.0)
    }
}
