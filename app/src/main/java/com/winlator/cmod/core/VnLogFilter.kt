package com.winlator.cmod.core

import com.winlator.cmod.core.VnLogText.Header

/**
 * Keeps a full-debug log readable: repeats of the same message (numbers ignored) are counted
 * instead of written, and each Wine function has a line budget that refills over time.
 * Lines that usually name the problem are never limited much. No Android code.
 *
 * A game can print millions of lines in a few minutes and waits while its output is read, so
 * deciding takes no regex and no allocation, and [drop] throws away what nobody needs before the
 * log callbacks see it.
 */
class VnLogFilter(private val clock: () -> Long = System::currentTimeMillis) {
    private class Dropped(var count: Int = 0)
    private class Seen(var count: Int = 0, var dropped: Dropped? = null)
    private class Budget(var tokens: Double, var last: Long, var dropped: Dropped? = null)

    // Both are keyed by a 64 bit hash of the text, so a repeat needs no string.
    private val seen = LongMap<Seen>()
    private val budgets = LongMap<Budget>()
    private val dropped = HashMap<String, Dropped>()
    private val header = Header()
    private var passed: String? = null
    var written = 0L
        private set
    var suppressed = 0L
        private set

    /**
     * True when [line] is not written and no log callback needs it: it is counted here and must not be handed on.
     * A line that is not dropped goes through [accept] as usual.
     */
    @Synchronized
    fun drop(line: String): Boolean {
        // Errors are few, and the summary counts each of them.
        if (!header.scan(line) || header.level == Header.ERR) return false
        val words = words(line)
        if (needed(line, words)) return false
        if (decide(line, words)) {
            written++
            passed = line
            return false
        }
        suppressed++
        return true
    }

    @Synchronized
    fun accept(line: String): Boolean {
        if (line === passed) { // already decided and counted by drop()
            passed = null
            return true
        }
        header.scan(line)
        val keep = decide(line, words(line))
        if (keep) written++ else suppressed++
        return keep
    }

    /**
     * Whether a log callback does something with this Wine line, whether it is written or not: the detectors of the
     * app, [VnLogSummary] (which counts) and the test suite's listener (message boxes, dialogs, DLLs, movies).
     * Add here what a new consumer reads.
     */
    private fun needed(line: String, words: Int): Boolean {
        if (words and NEEDED != 0) return true
        val from = header.message
        fun has(text: String) = line.indexOf(text, from) >= 0
        return when (line[header.channelStart]) {
            'm' -> when {
                header.channelIs(line, "msgbox") -> true
                header.channelIs(line, "module") -> has("Failed to load module ") || has("Library ")
                else -> media(line)
            }
            'd' -> header.channelIs(line, "dialog") || header.channelIs(line, "debugstr")
            'l' -> header.channelIs(line, "loaddll")
            's' -> header.channelIs(line, "seh") && header.functionIs(line, "dispatch_exception") && line.startsWith("code=", from)
            'f' -> header.channelIs(line, "file") && (has("not found") || has("Unable to create file"))
            'o', 'c' -> (header.channelIs(line, "ole") || header.channelIs(line, "combase")) && has("class {")
            'x' -> header.channelIs(line, "x11drv") && header.functionIs(line, "X11DRV_WindowPosChanged")
            else -> media(line)
        }
    }

    /** Lines of the media parts that name a file, say that something failed, or start, stop or draw a movie. */
    private fun media(line: String): Boolean {
        if (MEDIA.none { header.channelIs(line, it) }) return false
        val from = header.message
        fun has(text: String) = line.indexOf(text, from) >= 0
        if (has("L\"")) return true
        if ((header.level == Header.WARN || header.level == Header.FIXME) && FAILURES.any { has(it) }) return true
        val start = header.functionStart
        val length = header.functionEnd - start
        if (MOVIE_ENDS.any { it.length <= length && line.startsWith(it, header.functionEnd - it.length) }) return true
        return MOVIE_CALLS.any { line.indexOf(it, start).let { at -> at >= 0 && at + it.length <= header.functionEnd } }
    }

    /**
     * One pass over the message (the whole line without a header) for the words that matter. No channel or function
     * is named like one, except "src_getrange_cb". Only where the first two characters of a word stand is it compared.
     */
    private fun words(line: String): Int {
        var found = if (header.level != Header.NONE && header.functionIs(line, "src_getrange_cb")) NEVER else 0
        var i = header.message
        if (i >= line.length) return found
        var next = line[i].code and 127
        while (++i < line.length) {
            val first = next
            next = line[i].code and 127
            if (PAIRS[first * 128 + next]) found = found or wordAt(line, i - 1)
        }
        return found
    }

    private fun wordAt(line: String, i: Int): Int = when (line[i]) {
        'i' -> always(line, i, "import_dll")
        'n' -> always(line, i, "noexec")
        'U' -> always(line, i, "Unhandled")
        's' -> always(line, i, "setjmp") or if (line.startsWith("src_getrange_cb", i)) NEVER else 0
        'v' -> always(line, i, "virtual_setup_exception") or
            if (line.startsWith("vnscreen: ", i) || line.startsWith("vnfont: ", i)) NEEDED or OURS else 0
        'W' -> if (line.startsWith("Wine Mono", i) || line.startsWith("Wine Gecko", i)) NEEDED else 0
        'w' -> need(line, i, "wine: ")
        'I' -> need(line, i, "Importing dlls")
        'V' -> need(line, i, "VK_ERROR")
        'S' -> need(line, i, "Starting debugger")
        'O' -> need(line, i, "OUTPUTTING STACK TRACE")
        else -> 0
    }

    private fun need(line: String, i: Int, word: String) = if (line.startsWith(word, i)) NEEDED else 0

    private fun always(line: String, i: Int, word: String) = if (line.startsWith(word, i)) NEEDED or ALWAYS else 0

    /** [header] has scanned [line]. */
    private fun decide(line: String, words: Int): Boolean {
        if (words and OURS != 0 || line.startsWith("[") && OWN.any { line.startsWith(it) }) return true
        if (words and NEVER != 0) return false
        val wine = header.level != Header.NONE
        if (header.level == Header.TRACE && NOISE.any { header.functionIs(line, it) }) return false
        var function = SEED
        if (wine) for (i in header.levelStart until header.functionEnd) function = mix(function, line[i])
        var key = mix(function, '|')
        VnLogText.templateChars(line, header.message) { key = mix(key, it) }
        if (words and ALWAYS != 0 || wine && header.channelIs(line, "msgbox")) return count(line, key, 50)
        val limit = if (header.level == Header.TRACE && input(line)) INPUT_LIMIT else when (header.level) {
            Header.ERR -> 20
            Header.WARN, Header.FIXME -> 5
            Header.TRACE -> 8
            else -> 30
        }
        if (!count(line, key, limit)) return false
        if (!wine) return true
        val now = clock()
        val budget = budgets[function] ?: Budget(BURST, now).also { budgets.put(function, it) }
        budget.tokens = minOf(BURST, budget.tokens + (now - budget.last).coerceAtLeast(0) * PER_MS)
        budget.last = now
        if (budget.tokens < 1) {
            val entry = budget.dropped
                ?: dropped.getOrPut(line.substring(header.levelStart, header.functionEnd)) { Dropped() }.also { budget.dropped = it }
            entry.count++
            return false
        }
        budget.tokens -= 1
        return true
    }

    /**
     * Mouse input on its way to the game (only traced when the user adds the channels event or message): each click counts,
     * so these repeats are kept; the line budget of the function still bounds them.
     */
    private fun input(line: String): Boolean = when (line[header.channelStart]) {
        'x' -> header.channelIs(line, "x11drv") && header.functionIs(line, "window_set_user_time")
        'e' -> header.channelIs(line, "event") && INPUT_EVENTS.any { line.indexOf(it, header.message) >= 0 }
        'm' -> header.channelIs(line, "message") && INPUT_MESSAGES.any { line.indexOf(it, header.message) >= 0 }
        else -> false
    }

    private fun count(line: String, key: Long, limit: Int): Boolean {
        if (seen.size > MAX_KEYS) seen.clear()
        val entry = seen[key] ?: Seen().also { seen.put(key, it) }
        if (++entry.count <= limit) return true
        // The text is built once, when a message is first suppressed.
        val counter = entry.dropped ?: dropped.getOrPut(label(line)) { Dropped() }.also { entry.dropped = it }
        counter.count++
        return false
    }

    private fun label(line: String): String {
        val function = if (header.level == Header.NONE) "" else line.substring(header.levelStart, header.functionEnd)
        return "$function|${VnLogText.template(line.substring(header.message))}"
    }

    /** The most often suppressed messages, for the summary. */
    @Synchronized
    fun top(max: Int): List<Pair<String, Int>> =
        dropped.entries.sortedByDescending { it.value.count }.take(max).map { it.key.replace("|", " ").take(160) to it.value.count }

    /** A map from long to object that does not box its keys. */
    private class LongMap<V : Any> {
        private var keys = LongArray(1024)
        private var values = arrayOfNulls<Any>(1024)
        var size = 0
            private set

        private fun slot(key: Long): Int {
            val mask = keys.size - 1
            var i = (key xor (key ushr 32)).toInt() and mask
            while (values[i] != null && keys[i] != key) i = (i + 1) and mask
            return i
        }

        @Suppress("UNCHECKED_CAST")
        operator fun get(key: Long): V? = values[slot(key)] as V?

        /** [key] must not be in the map yet. */
        fun put(key: Long, value: V) {
            if (size * 2 >= keys.size) grow()
            val i = slot(key)
            keys[i] = key
            values[i] = value
            size++
        }

        private fun grow() {
            val oldKeys = keys
            val oldValues = values
            keys = LongArray(oldKeys.size * 2)
            values = arrayOfNulls(oldKeys.size * 2)
            for (i in oldKeys.indices) if (oldValues[i] != null) {
                val to = slot(oldKeys[i])
                keys[to] = oldKeys[i]
                values[to] = oldValues[i]
            }
        }

        fun clear() {
            values.fill(null)
            size = 0
        }
    }

    private companion object {
        const val BURST = 3000.0
        const val PER_MS = 0.1 // 100 lines per second and function
        const val MAX_KEYS = 60_000
        const val INPUT_LIMIT = 5000
        val INPUT_EVENTS = arrayOf("ButtonPress", "ButtonRelease", "MotionNotify", "EnterNotify")
        val INPUT_MESSAGES = arrayOf("WM_LBUTTON", "WM_RBUTTON", "WM_MOUSEMOVE")
        /** FNV-1a. */
        const val SEED = -3750763034362895579L
        fun mix(hash: Long, c: Char) = (hash xor c.code.toLong()) * 1099511628211L

        /** Bits of [words]; [ALWAYS] words usually name the problem. */
        const val NEEDED = 1
        const val ALWAYS = 2
        /** Our own messages from Wine; each is printed at most a few times. */
        const val OURS = 4
        const val NEVER = 8

        /** The first two characters of every word [wordAt] looks for. */
        val PAIRS = BooleanArray(128 * 128).also {
            for (pair in arrayOf("im", "no", "Un", "se", "sr", "vi", "vn", "Wi", "wi", "Im", "VK", "St", "OU"))
                it[pair[0].code * 128 + pair[1].code] = true
        }

        val OWN = listOf("[vn", "[patches]", "[locale]", "[start] ", "[patchdll] ", "[fonts] ")
        /** Trace functions that say nothing about a failure and fire thousands of times. */
        val NOISE = arrayOf("wg_parser_get_next_read_offset", "DDRAW_dump_members", "ExpandEnvironmentStringsW",
            "GetEnvironmentVariableW", "NtQueryInformationProcess", "StdMediaSample2_AddRef", "StdMediaSample2_Release",
            "StdMediaSample2_GetPointer", "SystemClockImpl_GetTime", "MediaEvent_GetEvent")
        val MEDIA = arrayOf("quartz", "wmvcore", "mfplat", "mf", "mfreadwrite", "mfplay", "mfmediaengine", "mci", "mciavi",
            "mciqtz", "avifile", "msvideo", "amstream", "qasf")
        val FAILURES = arrayOf("Failed", "failed", "hr 0x", "Unsupported", "unsupported")
        /** Function names of run, pause, stop, open and frame calls end so. */
        val MOVIE_ENDS = arrayOf("Run", "Pause", "Stop", "Start", "Open", "Close", "_render")
        val MOVIE_CALLS = arrayOf("RenderFile", "AddSourceFilter", "Notify", "SetPositions", "FromURL", "mciSendString")
    }
}
