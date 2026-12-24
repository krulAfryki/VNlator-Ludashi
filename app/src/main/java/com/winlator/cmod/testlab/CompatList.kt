package com.winlator.cmod.testlab

import com.winlator.cmod.core.VnLogText
import com.winlator.cmod.suite.CompatResult
import java.util.Locale

/**
 * tested.json of the public list while it is being changed. It works on the parsed objects, not on [CompatEntry], so
 * that a field or an entry this build does not understand stays in the file, and it writes the file the way it was
 * formatted, so that a commit shows only what changed. Everything it adds follows check.py of the list repository.
 */
class CompatList private constructor(private val root: Map<String, Any?>, private val games: MutableList<MutableMap<String, Any?>>,
                                     private val indent: Int, private val space: String, private val end: String) {
    /** One entry as the editor shows it. */
    data class Row(val title: String, val status: String, val movies: String, val note: String)

    val size get() = games.size

    fun rows(): List<Row> = games.map {
        Row(it.text("title"), it.text("status"), it.text("movies"), it.text("note"))
    }

    fun text(): String = StringBuilder().also { write(it, LinkedHashMap(root).apply { put("games", games) }, 0) }.append(end).toString()

    /**
     * Puts one result of the owner into the list; a result older than the entry changes nothing.
     * Returns what was written as "title: status", or null when the list stays as it is.
     */
    fun apply(result: CompatResult, today: String): String? {
        val title = cut(VnLogText.redact(cleanText(result.title, 400)), 200)
        if (title.isEmpty()) return null
        val vndb = result.vndb.lowercase(Locale.ROOT).takeIf { VNDB.matches(it) }.orEmpty()
        val status = result.status.lowercase(Locale.ROOT).takeIf { it in STATUS } ?: UNTESTED
        val movies = result.movies.lowercase(Locale.ROOT).takeIf { it in MOVIES } ?: UNKNOWN
        val note = note(result.note)
        val build = cut(cleanText(result.build, 100), 40)
        val date = result.date.take(10).takeIf { DAY.matches(it) && it <= today } ?: today
        val entry = find(title, vndb)
        if (entry == null) {
            if (status == UNTESTED && movies == UNKNOWN) return null
            if (games.size >= CompatData.MAX_ENTRIES) throw CompatError(CompatError.Kind.BAD_FILE)
            // Another VNDB id means another game, but every title may be in the list only once.
            val unique = if (games.any { fold(it.text("title")) == fold(title) }) "${cut(title, 185)} ($vndb)" else title
            games.add(linkedMapOf("title" to unique, "aliases" to emptyList<String>(), "vndb" to vndb, "status" to status,
                "movies" to movies, "note" to note, "build" to build, "date" to date))
            return describe(unique, status, movies)
        }
        if (entry.text("date").take(10) > date) return null
        val before = LinkedHashMap(entry)
        val newStatus = status != UNTESTED && status != entry.text("status")
        if (status != UNTESTED) entry["status"] = status
        if (movies != UNKNOWN) entry["movies"] = movies
        // A note and a build belong to the status they were written for.
        if (note.isNotEmpty() || newStatus) entry["note"] = note
        if (build.isNotEmpty() || newStatus) entry["build"] = build
        entry["date"] = date
        if (vndb.isNotEmpty() && entry.text("vndb").isEmpty() && games.none { it.text("vndb") == vndb }) entry["vndb"] = vndb
        return if (entry == before) null else describe(entry.text("title"), entry.text("status"), entry.text("movies"))
    }

    /** The editor's change of the entry with exactly this title. Null: nothing changed. */
    fun edit(title: String, status: String, movies: String, note: String, today: String): String? {
        val entry = games.firstOrNull { it.text("title") == title } ?: throw CompatError(CompatError.Kind.GONE)
        val before = LinkedHashMap(entry)
        if (status in STATUS || status == UNTESTED) entry["status"] = status
        if (movies in MOVIES || movies == UNKNOWN) entry["movies"] = movies
        entry["note"] = note(note)
        if (entry == before) return null
        entry["date"] = today
        return describe(title, entry.text("status"), entry.text("movies"))
    }

    fun delete(title: String) {
        // check.py wants at least one game.
        if (games.size <= 1) throw CompatError(CompatError.Kind.LAST_ENTRY)
        if (!games.removeAll { it.text("title") == title }) throw CompatError(CompatError.Kind.GONE)
    }

    private fun find(title: String, vndb: String): MutableMap<String, Any?>? {
        val game = GameRef(title, vndb)
        val same = games.filter {
            CompatData.matches(game, CompatEntry(it.text("title"), (it["aliases"] as? List<*>).orEmpty().filterIsInstance<String>(),
                it.text("vndb")))
        }
        return same.firstOrNull { vndb.isNotEmpty() && it.text("vndb") == vndb }
            ?: same.firstOrNull { fold(it.text("title")) == fold(title) } ?: same.firstOrNull()
    }

    private fun write(out: StringBuilder, value: Any?, level: Int) {
        fun line(n: Int) { if (indent > 0) { out.append('\n'); repeat(n * indent) { out.append(' ') } } }
        when {
            value is Map<*, *> && value.isNotEmpty() -> {
                out.append('{')
                value.entries.forEachIndexed { i, (k, v) ->
                    if (i > 0) out.append(',')
                    line(level + 1)
                    out.append(Json.write(k.toString())).append(':').append(space)
                    write(out, v, level + 1)
                }
                line(level)
                out.append('}')
            }
            value is List<*> && value.isNotEmpty() -> {
                out.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    line(level + 1)
                    write(out, v, level + 1)
                }
                line(level)
                out.append(']')
            }
            else -> out.append(Json.write(value))
        }
    }

    companion object {
        private const val UNTESTED = "untested"
        private const val UNKNOWN = "unknown"
        private val STATUS = setOf("works", "minor", "broken")
        private val MOVIES = setOf("works", "broken", "none")
        private val VNDB = Regex("v[1-9][0-9]{0,6}")
        private val DAY = Regex("""\d{4}-\d{2}-\d{2}""")
        private val TITLE_KEY = Regex("""(?<!\\)"title"\s*:""")
        private val USER_DIR = Regex("""(?i)\b(users|home)[\\/][^\\/\s"']+""")
        private val PATH = Regex("""(?i)(?:[a-z]:[\\/]|/(?:storage|data|sdcard|mnt)/)(?:[^\\/:*?"<>|\n]*[\\/])*""")

        /** One line for the public list: no paths (only the last name stays), e-mail addresses or secrets. */
        fun note(text: String): String =
            cut(VnLogText.redact(PATH.replace(USER_DIR.replace(cleanText(text, 2000), "$1/x"), "")), 300)

        /** At most [max] UTF-16 units without cutting a character in half. */
        private fun cut(s: String, max: Int): String =
            (if (s.length <= max) s else s.take(if (s[max - 1].isHighSurrogate()) max - 1 else max)).trim()

        private fun fold(title: String) = title.trim().uppercase(Locale.ROOT).lowercase(Locale.ROOT)

        private fun describe(title: String, status: String, movies: String) =
            "$title: " + if (status == UNTESTED) "movies $movies" else status

        private fun Map<*, *>.text(key: String) = this[key] as? String ?: ""

        /**
         * Throws BAD_FILE for anything that could not be written back completely: not JSON, another schema, an entry
         * without a title, or keys that occur twice (the reader keeps only the last one).
         */
        fun parse(text: String): CompatList {
            val bad = CompatError(CompatError.Kind.BAD_FILE)
            val root = try { Json.parse(text) as? Map<*, *> } catch (e: Json.Error) { null } ?: throw bad
            val list = root["games"] as? List<*> ?: throw bad
            if ((root["schema"] as? Number)?.toInt() != 1 || list.isEmpty()) throw bad
            val games = list.mapTo(ArrayList<MutableMap<String, Any?>>()) { entry ->
                val map = entry as? Map<*, *> ?: throw bad
                if (map.text("title").isBlank()) throw bad
                LinkedHashMap<String, Any?>().also { out -> map.forEach { (k, v) -> out[k.toString()] = v } }
            }
            if (TITLE_KEY.findAll(text).count() != games.size) throw bad
            val indent = Regex("""\n( *)\S""").find(text)?.groupValues?.get(1)?.length ?: 0
            val space = if (Regex(""""schema"\s*: """).containsMatchIn(text)) " " else ""
            return CompatList(root.entries.associate { it.key.toString() to it.value }, games, indent, space,
                text.substring(text.trimEnd().length))
        }
    }
}
