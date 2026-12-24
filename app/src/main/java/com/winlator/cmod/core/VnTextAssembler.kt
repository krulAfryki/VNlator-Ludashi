package com.winlator.cmod.core

import kotlin.math.abs

/**
 * Turns the records our gdi32 writes with `WINE_VN_TEXT` (see wine-patches/gdi32/0010) into readable lines.
 * No Android code, so it is tested with recorded streams.
 *
 * Record: `time pid tid kind dc height weight x y flags face text`. Engines differ in how they draw:
 * - whole strings (ExtTextOut) or one glyph per call (ExtTextOut or GetGlyphOutline), each sometimes in several
 *   passes (shadow, outline) that double the characters;
 * - KiriKiri keeps rendered glyphs in a cache, but measures the line as it grows: the longest measured string is
 *   the line;
 * - engines that cache glyphs and measure nothing (Siglus) give incomplete text, see [incomplete].
 *
 * Not thread safe: feed it from one thread.
 */
class VnTextAssembler(
    private val japaneseOnly: Boolean = true,
    private val emit: (Line) -> Unit,
) {
    /** [replacesPrevious]: the line continues the last emitted one and takes its place. */
    data class Line(val time: Long, val speaker: String?, val text: String, val replacesPrevious: Boolean = false)

    /** True once a glyph stream looks like an engine that draws every character only the first time. */
    var incomplete = false
        private set

    private data class Key(val pid: Long, val tid: Long, val face: String, val height: Int)
    private class Segment(val x: Int, val y: Int, var text: String)

    private class Source(val key: Key) {
        val segments = ArrayList<Segment>()
        var chain = ""
        var chainGrowth = 0
        var query: String? = null
        var passes = 1
        var first = 0L
        var last = 0L
        var glyphs = 0
        val seen = HashSet<Char>()
        var measured = false
        var positional = false
        var lastX = 0
        var lastY = 0

        val pending get() = segments.isNotEmpty() || chain.isNotEmpty()
    }

    private val sources = LinkedHashMap<Key, Source>()
    private val ignoredPids = HashSet<Long>()
    private val recent = ArrayDeque<String>()
    private var lastLine: Line? = null
    private var name: Line? = null
    private var mainHeight = 0

    fun feed(record: String) {
        val f = record.split('\t', limit = 12)
        if (f.size < 12) return
        val time = f[0].toLongOrNull() ?: return
        val pid = f[1].toLongOrNull() ?: return
        val kind = f[3].singleOrNull() ?: return
        val text = f[11]
        if (kind == 'P') {
            if (text.lowercase() in SYSTEM_PROGRAMS) ignoredPids.add(pid) else ignoredPids.remove(pid)
            return
        }
        flushIdle(time)
        if (pid in ignoredPids || text.isEmpty() || f[10].lowercase() in UI_FACES) return
        val height = abs(f[5].toIntOrNull() ?: return)
        val key = Key(pid, f[2].toLongOrNull() ?: return, f[10], height)
        val x = f[7].toIntOrNull() ?: return
        val y = f[8].toIntOrNull() ?: return
        val flags = f[9].toLongOrNull(16) ?: return
        val source = sources.getOrPut(key) { Source(key) }
        if (!source.pending) source.first = time
        when (kind) {
            'M', 'C' -> measured(source, time, text)
            'G' -> {
                // A glyph is asked for twice: its size, then (flag 0x10000) its bitmap. Format 0 only measures.
                if (flags and 0x10000L != 0L) {
                    source.query = null
                    glyph(source, time, text)
                } else {
                    // A query without a bitmap is a space (or a cache that only asked for the size).
                    source.query?.takeIf { it != text && it.isBlank() }?.let { glyph(source, time, it) }
                    source.query = text.takeIf { flags and 0xffffL != 0L }
                }
            }
            'E' -> drawn(source, time, x, y, text)
        }
        source.last = time
    }

    /** Ends bursts that were quiet for [GAP_MS] before [now] (a GetTickCount value of the records). */
    private fun flushIdle(now: Long) {
        flushAll(sources.values.filter { it.pending && now - it.last > GAP_MS })
        name?.let { if (now - it.time > NAME_MS) releaseName() }
    }

    /** Call when nothing has arrived for a while, and at the end. */
    fun flush() {
        flushAll(sources.values.filter { it.pending })
        releaseName()
    }

    private fun flushAll(idle: List<Source>) {
        // Larger text first, so that ruby is compared with the line it belongs to.
        idle.sortedByDescending { it.key.height }.forEach(::complete)
    }

    private fun measured(source: Source, time: Long, text: String) {
        source.measured = true
        if (text.length < 2) return
        val chain = source.chain
        if (chain.isNotEmpty() && text.length > chain.length && text.startsWith(chain)) {
            source.chain = text
            source.chainGrowth++
        } else if (!chain.startsWith(text) && text != chain) {
            // Another text is being measured: the previous line is over.
            if (source.chainGrowth >= 2) {
                complete(source)
                source.first = time
            }
            source.chain = text
            source.chainGrowth = 0
        }
    }

    private fun glyph(source: Source, time: Long, text: String) {
        count(source, text)
        source.segments.add(Segment(0, 0, text))
    }

    private fun drawn(source: Source, time: Long, x: Int, y: Int, text: String) {
        val height = source.key.height.coerceAtLeast(8)
        if (x != 0 || y != 0) source.positional = true
        if (source.positional && source.segments.isNotEmpty()) {
            // Outline or shadow: the same string again a few pixels away.
            val tail = source.segments.takeLast(8)
            if (tail.any { it.text == text && abs(it.x - x) <= SHADOW && abs(it.y - y) <= SHADOW }) return
            // A string redrawn longer in the same place (typewriter effect).
            tail.lastOrNull { abs(it.x - x) <= SHADOW && abs(it.y - y) <= SHADOW && text.startsWith(it.text) }?.let {
                it.text = text
                return
            }
            // Back up or back to the left: a new page or a redraw of the row.
            val upwards = y < source.lastY - height / 2
            val back = abs(y - source.lastY) <= height / 2 && x < source.lastX - height * 2
            if (upwards || back) {
                complete(source)
                source.first = time
            }
        }
        source.lastX = x
        source.lastY = y
        count(source, text)
        source.segments.add(Segment(x, y, text))
    }

    private fun count(source: Source, text: String) {
        if (text.isBlank()) return
        for (c in text) if (isJapanese(c)) {
            source.glyphs++
            source.seen.add(c)
        }
    }

    private fun complete(source: Source) {
        var text = source.segments.joinToString("") { it.text }
        // Only single glyphs can be doubled by drawing passes; positions already removed the others.
        if (source.segments.all { it.text.length <= 2 }) text = collapse(source, text)
        // A measured line that grew is complete even when the engine cached the glyphs.
        val chain = source.chain.takeIf { source.chainGrowth >= 2 && it.length >= text.length }
        if (chain != null) text = chain
        if (!source.measured && source.glyphs >= CACHE_SAMPLE && source.seen.size > source.glyphs * CACHE_UNIQUE) {
            incomplete = true
        }
        val time = source.first
        val height = source.key.height
        source.segments.clear()
        source.chain = ""
        source.chainGrowth = 0
        source.query = null
        source.lastX = 0
        source.lastY = 0

        if (mainHeight > 0 && height < mainHeight * RUBY) return
        var accepted = false
        for (part in split(text)) accepted = accept(time, part.first, part.second) or accepted
        if (accepted && text.length >= 8) mainHeight = height
    }

    private fun collapse(source: Source, text: String): String {
        val n = text.length
        if (n >= 6) {
            for (k in 5 downTo 2) {
                if (n % k == 0 && (0 until n).all { text[it] == text[it - it % k] }) {
                    source.passes = k
                    return text.filterIndexed { i, _ -> i % k == 0 }
                }
            }
            source.passes = 1
        }
        val k = source.passes
        if (k > 1 && n % k == 0 && (0 until n).all { text[it] == text[it - it % k] }) return text.filterIndexed { i, _ -> i % k == 0 }
        // The whole line drawn again (fill after outline).
        if (n >= 8) for (times in 2..4) {
            if (n % times == 0 && text == text.substring(0, n / times).repeat(times)) return text.substring(0, n / times)
        }
        return text
    }

    /** Speaker and text pairs of one burst. */
    private fun split(text: String): List<Pair<String?, String>> {
        val marked = NAME_MARK.findAll(text).toList()
        val parts = ArrayList<Pair<String?, String>>()
        if (marked.isEmpty()) {
            parts.add(null to text)
        } else {
            parts.add(null to text.substring(0, marked.first().range.first))
            marked.forEachIndexed { i, m ->
                val end = marked.getOrNull(i + 1)?.range?.first ?: text.length
                parts.add(m.groupValues[1] to text.substring(m.range.last + 1, end))
            }
        }
        // Two quotes in one burst: the reader clicked through quickly.
        return parts.flatMap { (speaker, t) -> t.split(QUOTE_BOUNDARY).map { speaker to it } }
    }

    private fun accept(time: Long, speaker: String?, raw: String): Boolean {
        var text = raw.trim { it.isWhitespace() || it == '　' }
        var who = speaker
        if (who == null) NAME_QUOTE.matchEntire(text)?.let {
            if (it.groupValues[1].last() !in PARTICLES) {
                who = it.groupValues[1]
                text = it.groupValues[2]
            }
        }
        if (text.length < 2 || FILE_NAME.containsMatchIn(text) || '\\' in text) return false
        if (japaneseOnly && text.none(::isJapanese)) return false
        if (text.all { it.isDigit() || it in "/:.%- " }) return false

        // A name box drawn on its own, followed by the quote.
        if (who == null && text.length <= 8 && text.none { it in PUNCTUATION }) {
            releaseName()
            name = Line(time, null, text)
            return false
        }
        name?.let {
            if (who == null && text.first() in "「『（" && time - it.time <= NAME_MS) {
                who = it.text
                name = null
            } else {
                releaseName()
            }
        }

        val previous = lastLine
        // A quote that was split into rows drawn as separate bursts.
        if (previous != null && who == null && text.first() !in "「『（【" && time - previous.time <= JOIN_MS &&
            previous.text.count { it == '「' } > previous.text.count { it == '」' }
        ) {
            return publish(Line(previous.time, previous.speaker, previous.text + text, true))
        }
        if (previous != null && who == previous.speaker && text.length > previous.text.length &&
            previous.text.length >= 4 && text.startsWith(previous.text) && time - previous.time <= JOIN_MS
        ) {
            return publish(Line(previous.time, who, text, true))
        }
        if (text in recent || (previous != null && previous.text.startsWith(text))) return false
        return publish(Line(time, who, text))
    }

    private fun releaseName() {
        val held = name ?: return
        name = null
        if (held.text !in recent) publish(held)
    }

    private fun publish(line: Line): Boolean {
        recent.addLast(line.text)
        while (recent.size > RECENT) recent.removeFirst()
        lastLine = line
        emit(line)
        return true
    }

    companion object {
        private const val GAP_MS = 1200L
        private const val NAME_MS = 1500L
        private const val JOIN_MS = 5000L
        private const val SHADOW = 3
        private const val RUBY = 0.65
        private const val RECENT = 6
        private const val CACHE_SAMPLE = 120
        private const val CACHE_UNIQUE = 0.85

        /** Programs of Wine itself and helpers of the app: their windows are not the game. */
        private val SYSTEM_PROGRAMS = setOf(
            "explorer.exe", "winhandler.exe", "services.exe", "wineboot.exe", "winedevice.exe", "plugplay.exe",
            "rpcss.exe", "svchost.exe", "conhost.exe", "rundll32.exe", "start.exe", "winemenubuilder.exe",
            "vnclip.exe", "wfm.exe", "taskmgr.exe", "regedit.exe", "winecfg.exe", "msiexec.exe",
        )

        /** Fonts of menus, title bars and standard dialogs, not of a game's message window. */
        private val UI_FACES = setOf("tahoma", "ms shell dlg", "ms shell dlg 2", "marlett", "segoe ui", "microsoft sans serif")

        private val NAME_MARK = Regex("【([^】「」]{1,12})】")
        private val NAME_QUOTE = Regex("^([^「」『』（）。、！？…\\s　]{1,8})[　 ]?([「『][^「『]*[」』])$")
        private val QUOTE_BOUNDARY = Regex("(?<=[」』])[　 ]*(?=[「『])")
        private val FILE_NAME = Regex("\\.[A-Za-z0-9]{2,4}$")
        private const val PARTICLES = "はがをとにのでも"
        private const val PUNCTUATION = "「」『』（）。、！？…―"

        fun isJapanese(c: Char): Boolean =
            c in '぀'..'ヿ' || c in '㐀'..'鿿' || c in '　'..'〿' || c in '＀'..'￯' || c == '…'
    }
}
