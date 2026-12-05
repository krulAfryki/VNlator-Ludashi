package com.winlator.cmod.core

import android.os.Handler
import android.os.Looper

/**
 * Watches guest output for the gdi32 VN patch's `vnfont: missing L"<face>"` lines (printed once per face name that
 * no installed font, substitute or replacement provides) and reports the names in batches.
 */
object MissingFonts {
    private val LINE = Regex("""vnfont: missing L"((?:[^"\\]|\\.)*)"""")

    /** Decodes Wine's debugstr_w escapes (\\, \", \n, \t, \r and \xxxx). */
    @JvmStatic
    fun decode(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) { out.append(c); i++; continue }
            val n = text[i + 1]
            when {
                n == 'n' -> { out.append('\n'); i += 2 }
                n == 't' -> { out.append('\t'); i += 2 }
                n == 'r' -> { out.append('\r'); i += 2 }
                n.isLetterOrDigit() && i + 5 <= text.length && text.substring(i + 1, i + 5).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' } -> {
                    out.append(text.substring(i + 1, i + 5).toInt(16).toChar()); i += 5
                }
                else -> { out.append(n); i += 2 }
            }
        }
        return out.toString()
    }

    /** Fonts that are known to be missing on purpose or irrelevant to text (Wine probes some of them itself). */
    private val IGNORED = setOf("", "default", "system", "@system")

    class Detector(private val onMissing: (List<String>) -> Unit) : Callback<String> {
        private val reported = LinkedHashSet<String>()
        private val pending = ArrayList<String>()
        private val handler = Handler(Looper.getMainLooper())
        private val flush = Runnable {
            val names = synchronized(pending) { ArrayList(pending).also { pending.clear() } }
            if (names.isNotEmpty()) onMissing(names)
        }

        override fun call(line: String) {
            if (!line.contains("vnfont: missing")) return
            val name = LINE.find(line)?.groupValues?.get(1)?.let(::decode)?.trim() ?: return
            if (name.lowercase() in IGNORED) return
            synchronized(pending) {
                if (!reported.add(name.lowercase())) return
                pending.add(name)
            }
            // Games usually create all their fonts at start: report them together.
            handler.removeCallbacks(flush)
            handler.postDelayed(flush, 2000)
        }
    }
}
