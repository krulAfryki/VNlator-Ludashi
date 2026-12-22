package com.winlator.cmod.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Detects Japanese Windows programs from the languages of their PE resources (dialogs, string tables, menus,
 * version info). Such programs (most VNs, also with English patches: the patch rarely touches the resources) are
 * written for code page 932: with a Western ANSI code page their Shift-JIS dialog text shows as "????" and their
 * font names (ＭＳ ゴシック) are not found, e.g. Kanon's RealLive "Font setup" box on every start.
 */
object JapaneseGame {
    const val LOCALE = "ja_JP.UTF-8"
    private const val LANG_JAPANESE = 0x11
    private val TEXT_TYPES = setOf(4, 5, 6, 16) // RT_MENU, RT_DIALOG, RT_STRING, RT_VERSION

    /** True when most language-specific text resources of [exe] are Japanese. */
    @JvmStatic
    fun isJapanese(exe: File?): Boolean {
        if (exe == null || !exe.isFile || !exe.name.endsWith(".exe", true)) return false
        return try {
            val langs = resourceLanguages(exe)
            val specific = langs.filter { (it and 0x3ff) != 0 }
            specific.isNotEmpty() && specific.count { (it and 0x3ff) == LANG_JAPANESE } * 2 > specific.size
        } catch (e: Exception) {
            false
        }
    }

    /**
     * For programs whose resources name no language (installers, engines without dialogs): Japanese when files next to
     * it have kana in their names. A Steam copy is left alone, its English text may be Unicode-only code that breaks
     * under the Japanese code page.
     */
    @JvmStatic
    fun isJapaneseFolder(exe: File?): Boolean {
        val names = exe?.parentFile?.list() ?: return false
        if (names.any { it.startsWith("steam_api", true) }) return false
        val neutral = try { resourceLanguages(exe).none { (it and 0x3ff) != 0 } } catch (e: Exception) { false }
        return neutral && hasKana(names.asList())
    }

    /** Engines that fail at start under another code page, whatever language the exe's resources have. */
    private val JAPANESE_ENGINES = setOf("fvp", "cmvs")

    @JvmStatic
    fun isJapaneseEngine(exe: File?): Boolean =
        exe != null && VnEngine.gameDirOf(exe)?.let { VnEngine.forFolder(it) }?.id in JAPANESE_ENGINES

    internal fun hasKana(names: List<String>): Boolean =
        names.take(5000).any { name -> name.any { it in '\u3041'..'\u3096' || it in '\u30a1'..'\u30fa' || it in '\uff66'..'\uff9d' } }

    /** Language ids of the text resources of [exe]. */
    fun resourceLanguages(exe: File): List<Int> = RandomAccessFile(exe, "r").use { f ->
        fun read(pos: Long, len: Int): ByteBuffer {
            val b = ByteArray(len)
            f.seek(pos)
            f.readFully(b)
            return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        }
        if (f.length() < 0x40 || read(0, 2).short.toInt() != 0x5a4d) return emptyList()
        val pe = read(0x3c, 4).int.toLong()
        if (pe <= 0 || pe + 24 > f.length() || read(pe, 4).int != 0x4550) return emptyList()
        val coff = read(pe + 4, 20)
        val sections = coff.getShort(2).toInt() and 0xffff
        val optSize = coff.getShort(16).toInt() and 0xffff
        val opt = pe + 24
        val magic = read(opt, 2).short.toInt() and 0xffff
        val dirOffset = opt + if (magic == 0x20b) 112 else 96
        if (dirOffset + 24 > opt + optSize) return emptyList()
        val rsrcRva = read(dirOffset + 16, 4).int.toLong() and 0xffffffffL
        if (rsrcRva == 0L) return emptyList()
        // Map the resource RVA to a file offset through the section table.
        var base = -1L
        val table = opt + optSize
        for (i in 0 until minOf(sections, 96)) {
            val s = read(table + i * 40L, 40)
            val va = s.getInt(12).toLong() and 0xffffffffL
            val size = maxOf(s.getInt(8).toLong() and 0xffffffffL, s.getInt(16).toLong() and 0xffffffffL)
            val raw = s.getInt(20).toLong() and 0xffffffffL
            if (rsrcRva in va until va + size) { base = raw + (rsrcRva - va); break }
        }
        if (base < 0) return emptyList()

        fun entries(dir: Long): List<Pair<Int, Long>> {
            if (dir + 16 > f.length()) return emptyList()
            val h = read(dir, 16)
            val count = (h.getShort(12).toInt() and 0xffff) + (h.getShort(14).toInt() and 0xffff)
            if (count == 0 || count > 4096) return emptyList()
            val e = read(dir + 16, count * 8)
            return (0 until count).map { i -> e.getInt(i * 8) to (e.getInt(i * 8 + 4).toLong() and 0xffffffffL) }
        }
        val langs = ArrayList<Int>()
        for ((type, typeOff) in entries(base)) {
            if (type < 0 || type !in TEXT_TYPES || (typeOff and 0x80000000L) == 0L) continue
            for ((_, nameOff) in entries(base + (typeOff and 0x7fffffffL)).take(512)) {
                if ((nameOff and 0x80000000L) == 0L) continue
                for ((lang, _) in entries(base + (nameOff and 0x7fffffffL))) langs.add(lang and 0xffff)
            }
        }
        langs
    }
}
