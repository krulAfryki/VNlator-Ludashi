package com.winlator.cmod.core

import java.io.File
import java.util.Locale

/**
 * Lists the fonts of the prefix's windows/Fonts folder in the registry. Wine's GDI reads the folder, DirectWrite only
 * this key: without it a DirectWrite program (NW.js and Electron games, Light.vn, Direct2D engines) sees neither our
 * Japanese fonts nor the ones the user or a game installed.
 */
object FontRegistry {
    private const val HEADER = "[Software\\\\Microsoft\\\\Windows NT\\\\CurrentVersion\\\\Fonts]"
    private val EXTENSIONS = setOf("ttf", "otf", "ttc")

    /** Adds the font files of [fontsDir] that no entry of [systemReg] names. Returns how many; 0 leaves the file untouched. */
    fun register(systemReg: File, fontsDir: File): Int {
        val fonts = fontsDir.listFiles { f -> f.isFile && f.length() > 0 && f.extension.lowercase(Locale.ROOT) in EXTENSIONS }
            ?.sortedBy { it.name }.orEmpty()
        if (fonts.isEmpty() || !systemReg.isFile) return 0
        val lines = systemReg.readText(Charsets.ISO_8859_1).split("\n").toMutableList()
        val header = lines.indexOfFirst { it.startsWith(HEADER, ignoreCase = true) }
        if (header < 0) return 0
        val names = HashSet<String>()
        val files = HashSet<String>()
        var insert = header + 1
        for (i in header + 1 until lines.size) {
            val line = lines[i].trimEnd('\r')
            if (line.startsWith("[")) break
            if (line.startsWith("#")) insert = i + 1
            val split = line.indexOf("\"=\"")
            if (!line.startsWith("\"") || split < 0) continue
            names.add(line.substring(1, split).lowercase(Locale.ROOT))
            files.add(line.substring(split + 3).trimEnd('"').lowercase(Locale.ROOT))
        }
        val added = ArrayList<String>()
        for (font in fonts) {
            val file = escape(font.name)
            if (!files.add(file.lowercase(Locale.ROOT))) continue
            val full = FontNames.fullName(font) ?: continue // not a font
            var name = "${escape(full)} (TrueType)"
            if (!names.add(name.lowercase(Locale.ROOT))) name = "${escape(full)} ($file) (TrueType)"
            added.add("\"$name\"=\"$file\"")
        }
        if (added.isEmpty()) return 0
        lines.addAll(insert, added)
        val pending = File(systemReg.parentFile, "${systemReg.name}.fonts")
        try {
            pending.writeText(lines.joinToString("\n"), Charsets.ISO_8859_1)
            if (!pending.renameTo(systemReg)) throw java.io.IOException("cannot replace ${systemReg.name}")
        } finally {
            pending.delete()
        }
        return added.size
    }

    private fun escape(text: String): String = buildString {
        for (c in text) when {
            c == '\\' || c == '"' -> append('\\').append(c)
            c.code > 0x7e || c.code < 0x20 -> append(String.format(Locale.ROOT, "\\x%04x", c.code))
            else -> append(c)
        }
    }
}
