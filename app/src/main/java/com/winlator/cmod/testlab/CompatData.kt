package com.winlator.cmod.testlab

import java.text.Normalizer
import java.util.Locale

/** How the library names a game; [exe] and [folder] are only hints and never match on their own. */
data class GameRef(val title: String, val vndb: String = "", val exe: String = "", val folder: String = "")

/** One result from somewhere; [date] is ISO ("2026-12-24" or with a time), newest wins. */
data class CompatEntry(val title: String, val aliases: List<String> = emptyList(), val vndb: String = "",
                       val status: TestStatus = TestStatus.NOT_TESTED, val movies: MovieState = MovieState.UNKNOWN,
                       val note: String = "", val build: String = "", val date: String = "", val source: Source = Source.SHARED) {
    /** Later ones win over earlier ones of the same date. */
    enum class Source { SHARED, LOCAL, MANUAL }

    fun toMap(): Map<String, Any?> = linkedMapOf("title" to title, "aliases" to aliases, "vndb" to vndb,
        "status" to if (status == TestStatus.NOT_TESTED) "untested" else status.name.lowercase(Locale.ROOT),
        "movies" to movies.name.lowercase(Locale.ROOT), "note" to note, "build" to build, "date" to date, "source" to source.name)
}

data class GameStatus(val status: TestStatus = TestStatus.NOT_TESTED, val movies: MovieState = MovieState.UNKNOWN,
                      val note: String = "", val date: String = "")

/** A result of this phone that says something else than the public list. [list]: NOT_TESTED when the game is not on it. */
data class CompatDiff(val phone: CompatEntry, val list: GameStatus)

/** "works", "minor", "broken"; everything else is not tested. */
fun listStatus(word: String): TestStatus = when (word) {
    "works" -> TestStatus.WORKS
    "minor" -> TestStatus.MINOR
    "broken" -> TestStatus.BROKEN
    else -> TestStatus.NOT_TESTED
}

/** Parsing, matching and merging of compatibility results. All input from outside is untrusted. */
object CompatData {
    const val MAX_ENTRIES = 3000
    private val VNDB = Regex("v[1-9][0-9]{0,6}")
    private val DATE = Regex("""\d{4}-\d{2}-\d{2}([T ][0-9:.Z+-]{0,20})?""")

    private fun vndb(s: String) = s.lowercase(Locale.ROOT).takeIf { VNDB.matches(it) }.orEmpty()

    /** A date that is well formed and not later than [latest] ("yyyy-MM-dd"), else empty: a made-up future date would always win. */
    private fun date(s: String, latest: String) = s.takeIf { DATE.matches(it) && it.take(10) <= latest }.orEmpty()

    /** tested.json and the stored local results; throws nothing, unreadable input gives no entries. */
    fun parseTested(json: String, latest: String = "9999-12-31"): List<CompatEntry> {
        val root = try { Json.parse(json) as? Map<*, *> } catch (e: Json.Error) { null } ?: return emptyList()
        if (root.int("schema") != 1) return emptyList()
        return root.maps("games", MAX_ENTRIES).mapNotNull { g ->
            val title = g.str("title").ifEmpty { return@mapNotNull null }
            CompatEntry(title, g.strings("aliases", 20), vndb(g.str("vndb", 12)), listStatus(g.str("status", 12)),
                enumOr(g["movies"], MovieState.UNKNOWN), g.str("note", 300), g.str("build", 40), date(g.str("date", 30), latest),
                enumOr(g["source"], CompatEntry.Source.SHARED))
        }
    }

    fun writeTested(entries: List<CompatEntry>): String =
        Json.write(linkedMapOf("schema" to 1, "games" to entries.map { it.toMap() }), indent = true)

    /** What a run (of this phone or an uploaded one) says about each game. */
    fun entries(report: TestReport, source: CompatEntry.Source, latest: String = "9999-12-31"): List<CompatEntry> =
        report.games.filter { testStatus(it) != TestStatus.NOT_TESTED }.map {
            val note = listOf(it.reason, report.device.model.takeIf { _ -> source == CompatEntry.Source.SHARED }.orEmpty())
                .filter { s -> s.isNotEmpty() }.joinToString(" - ")
            CompatEntry(it.title, vndb = vndb(it.vndb), status = testStatus(it), movies = movieState(it), note = cleanText(note, 300),
                build = report.app.build, date = date(report.started, latest), source = source)
        }

    private val TRIAL = Regex("""体験版|\b(?:web ?)?(?:trial|demo)(?: ?(?:version|edition|ver))?\b|\btaikenban\b""")
    private val EXTRAS = Regex("""\[[^\]]*]|\([^)]*\)|【[^】]*】|\b(?:v|ver|version)\.? ?\d+(?:\.\d+)*\b|\b(?:english|eng|patched|uncensored)\b""")

    /** Full width to normal, lower case, no trial/version/patch marks, only letters and digits. */
    fun normalize(title: String): String {
        val lower = Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace('_', ' ')
        fun letters(s: String) = s.filter { it.isLetterOrDigit() }
        return letters(lower.replace(EXTRAS, " ").replace(TRIAL, " ")).ifEmpty { letters(lower) }
    }

    /** Same game: the same VNDB id, or (when not both have one) the same title or alias. */
    fun matches(game: GameRef, entry: CompatEntry): Boolean {
        val id = vndb(game.vndb)
        if (id.isNotEmpty() && entry.vndb.isNotEmpty()) return id == entry.vndb
        val names = (entry.aliases + entry.title).map(::normalize).filter { it.isNotEmpty() }
        val title = normalize(game.title)
        if (title in names) return true
        // A longer or shorter title counts only when the folder says exactly which game it is.
        val folder = normalize(game.folder)
        return folder.length >= 4 && folder in names && title.length >= 4 && names.any { it.startsWith(title) || title.startsWith(it) }
    }

    private fun newest(game: GameRef, entries: List<CompatEntry>) =
        entries.filter { matches(game, it) }.sortedWith(compareByDescending<CompatEntry> { it.date }.thenByDescending { it.source })

    /** What this phone found out about [game], as one entry; null: nothing. */
    fun phoneResult(game: GameRef, phone: List<CompatEntry>): CompatEntry? {
        val mine = newest(game, phone)
        val first = mine.firstOrNull { it.status != TestStatus.NOT_TESTED } ?: mine.firstOrNull() ?: return null
        return first.copy(movies = mine.firstOrNull { it.movies != MovieState.UNKNOWN }?.movies ?: MovieState.UNKNOWN)
    }

    fun differs(phone: CompatEntry, list: GameStatus) =
        phone.status != TestStatus.NOT_TESTED && phone.status != list.status ||
            phone.movies != MovieState.UNKNOWN && phone.movies != list.movies

    /** Every game whose result on this phone is not what the public list says, by title. */
    fun differences(phone: List<CompatEntry>, list: List<CompatEntry>): List<CompatDiff> {
        val seen = ArrayList<GameRef>()
        return phone.mapNotNull { entry ->
            if (seen.any { matches(it, entry) }) return@mapNotNull null
            val game = GameRef(entry.title, entry.vndb).also(seen::add)
            val result = phoneResult(game, phone) ?: return@mapNotNull null
            CompatDiff(result, merge(game, list)).takeIf { differs(it.phone, it.list) }
        }.sortedBy { it.phone.title.lowercase(Locale.ROOT) }
    }

    /** The newest result wins; the movie answer is the newest that has one. */
    fun merge(game: GameRef, entries: List<CompatEntry>): GameStatus {
        val mine = newest(game, entries)
        val status = mine.firstOrNull { it.status != TestStatus.NOT_TESTED }
        val movies = mine.firstOrNull { it.movies != MovieState.UNKNOWN }?.movies ?: MovieState.UNKNOWN
        return GameStatus(status?.status ?: TestStatus.NOT_TESTED, movies, status?.note.orEmpty(), status?.date.orEmpty())
    }
}
