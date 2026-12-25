package com.winlator.cmod.core

/** Parsing of Wine log lines and small text helpers used by the VN debug log. No Android code. */
object VnLogText {
    /** "[ts:][pid:tid:]class:channel:function message"; class/channel are null for other output. */
    data class Line(val time: Double?, val pid: String?, val level: String?, val channel: String?, val function: String?, val message: String)

    /**
     * Where the parts of "[ts:][pid:tid:]class:channel:function message" are in a line. Reused for line after line:
     * the log reader calls this millions of times, so it takes no regex and no allocation.
     */
    class Header {
        /** [NONE] for output that is not a Wine message; the positions below are then undefined. */
        var level = NONE
            private set
        /** End of the time stamp (it starts at 0), or 0. */
        var timeEnd = 0
            private set
        /** Start of the four digit process id, or -1. */
        var pidStart = -1
            private set
        var levelStart = 0
            private set
        var channelStart = 0
            private set
        var functionStart = 0
            private set
        var functionEnd = 0
            private set
        var message = 0
            private set

        fun scan(line: String): Boolean {
            level = NONE
            message = 0
            var i = 0
            timeEnd = 0
            var j = digits(line, 0)
            if (j > 0 && at(line, j, '.')) {
                val k = digits(line, j + 1)
                if (k > j + 1 && at(line, k, ':')) { timeEnd = k; i = k + 1 }
            }
            pidStart = -1
            if (id(line, i) && id(line, i + 5)) { pidStart = i; i += 10 }
            levelStart = i
            val found = when {
                line.startsWith("trace:", i) -> TRACE
                line.startsWith("warn:", i) -> WARN
                line.startsWith("fixme:", i) -> FIXME
                line.startsWith("err:", i) -> ERR
                else -> return false
            }
            channelStart = i + LEVELS[found]!!.length + 1
            j = channelStart
            while (j < line.length && line[j].let { it in 'a'..'z' || it in '0'..'9' || it == '_' }) j++
            if (j == channelStart || !at(line, j, ':')) return false
            functionStart = j + 1
            j = functionStart
            while (j < line.length && line[j].let { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }) j++
            if (j == functionStart) return false
            functionEnd = j
            message = if (at(line, j, ' ')) j + 1 else j
            level = found
            return true
        }

        fun channelIs(line: String, name: String) =
            functionStart - 1 - channelStart == name.length && line.startsWith(name, channelStart)

        fun functionIs(line: String, name: String) =
            functionEnd - functionStart == name.length && line.startsWith(name, functionStart)

        private fun at(line: String, i: Int, c: Char) = i < line.length && line[i] == c

        private fun digits(line: String, from: Int): Int {
            var i = from
            while (i < line.length && line[i] in '0'..'9') i++
            return i
        }

        private fun id(line: String, from: Int): Boolean {
            if (!at(line, from + 4, ':')) return false
            for (i in from until from + 4) if (line[i] !in '0'..'9' && line[i] !in 'a'..'f') return false
            return true
        }

        companion object {
            const val NONE = 0
            const val ERR = 1
            const val WARN = 2
            const val FIXME = 3
            const val TRACE = 4
            val LEVELS = arrayOf(null, "err", "warn", "fixme", "trace")
        }
    }

    fun parse(line: String): Line {
        val h = Header()
        if (!h.scan(line)) return Line(null, null, null, null, null, line)
        return Line(if (h.timeEnd > 0) line.substring(0, h.timeEnd).toDoubleOrNull() else null,
            if (h.pidStart >= 0) line.substring(h.pidStart, h.pidStart + 4) else null, Header.LEVELS[h.level],
            line.substring(h.channelStart, h.functionStart - 1), line.substring(h.functionStart, h.functionEnd),
            line.substring(h.message))
    }

    /** Same text with numbers and addresses replaced by '#'; quoted strings are kept. */
    fun template(text: String): String {
        val out = StringBuilder(minOf(text.length, 200))
        templateChars(text, 0) { out.append(it) }
        return out.toString()
    }

    /** Gives [emit] the characters of [template] of the text from [from] on, without building it. */
    inline fun templateChars(text: String, from: Int, emit: (Char) -> Unit) {
        var i = from
        var quoted = false
        val n = minOf(text.length, from + 400)
        while (i < n) {
            val c = text[i]
            if (c == '"' && (i == from || text[i - 1] != '\\')) { quoted = !quoted; emit(c); i++; continue }
            if (!quoted && isHex(c)) {
                var j = i
                var digits = false
                while (j < n && (isHex(text[j]) || text[j] == 'x')) { if (text[j] in '0'..'9') digits = true; j++ }
                val wordBefore = i > from && isWord(text[i - 1])
                val wordAfter = j < n && isWord(text[j])
                // "d3d9", "wmv3" are names; numbers start with a digit, addresses are long.
                val number = digits && !wordBefore && !wordAfter && (c in '0'..'9' || j - i >= 8)
                if (number) emit('#') else for (k in i until j) emit(text[k])
                i = j
                continue
            }
            emit(c)
            i++
        }
    }

    @PublishedApi internal fun isHex(c: Char) = c.code < 128 && HEX[c.code]

    /** A letter or "_"; the ASCII test first, as this runs for most log lines. */
    @PublishedApi internal fun isWord(c: Char) =
        if (c.code < 128) (c.code or 32) - 'a'.code in 0..25 || c == '_' else c.isLetter()

    private val HEX = BooleanArray(128) { it.toChar() in '0'..'9' || it.toChar() in 'a'..'f' || it.toChar() in 'A'..'F' }

    /** Turns the escapes of Wine's debugstr_w back into characters (Japanese text is \xxxx there). */
    fun decodeWide(text: String): String {
        if (text.indexOf('\\') < 0) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '\\' || i + 1 >= text.length) { out.append(c); i++; continue }
            val d = text[i + 1]
            val code = if (i + 4 < text.length) text.substring(i + 1, i + 5).let { s -> if (s.all(::isHex)) s.toInt(16) else -1 } else -1
            when {
                code >= 0 -> { out.append(code.toChar()); i += 5 }
                d == 'n' -> { out.append(' '); i += 2 }
                d == 'r' -> { i += 2 }
                d == 't' -> { out.append(' '); i += 2 }
                else -> { out.append(d); i += 2 }
            }
        }
        return out.toString()
    }

    /** The first L"..." of [text], decoded; null when there is none. */
    fun wideString(text: String, from: Int = 0): String? {
        val start = text.indexOf("L\"", from)
        if (start < 0) return null
        var i = start + 2
        while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
        return decodeWide(text.substring(start + 2, minOf(i, text.length)))
    }

    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val SECRET = Regex("""(?i)([A-Z0-9_]*(?:TOKEN|SECRET|PASSWORD|PASSWD|APIKEY|API_KEY|AUTH)[A-Z0-9_]*"?\s*[=:]\s*)("[^"]*"|[^\s,;]+)""")

    /** Removes e-mail addresses and the values of secret-looking settings. */
    fun redact(text: String): String = SECRET.replace(EMAIL.replace(text, "<email>")) { it.groupValues[1] + "<hidden>" }
}
