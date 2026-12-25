package com.winlator.cmod.testlab

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import androidx.preference.PreferenceManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.suite.CompatResult
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.vndb.VndbLinks
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * The compatibility results this phone knows, in two parts that are never mixed: the public list (CompatSync), which
 * the badges show, and its own runs and hand marks (files/testlab/results.json), which are shown next to it and stay on
 * this phone until the list's owner sends one (CompatOwner). Reading is blocking: not on the UI thread.
 */
class CompatDb private constructor(private val context: Context) {
    companion object {
        /** The switch "Compatibility test mode". */
        const val PREF = "test_lab"
        private const val ASSET = "testlab/tested.json"

        @Volatile private var instance: CompatDb? = null

        /** Changes whenever results change; composables read it to load again. */
        val revision = mutableIntStateOf(0)

        fun of(context: Context): CompatDb = instance?.takeIf { it.context === context.applicationContext }
            ?: synchronized(this) { CompatDb(context.applicationContext).also { instance = it } }

        @JvmStatic
        fun enabled(context: Context): Boolean = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false)

        fun dir(context: Context): File = File(context.filesDir, "testlab")

        private val worker = Executors.newSingleThreadExecutor()

        private fun today(plusDays: Int = 0) = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(System.currentTimeMillis() + plusDays * 86_400_000L))

        /** The game folder of a shortcut; null for a folder that holds more than one game. Blocking. */
        fun gameDir(shortcut: Shortcut): File? {
            val dir = GameStatsLoader.resolveExeFile(shortcut)?.let(VnEngine::gameDirOf) ?: return null
            return if (GameStatsLoader.isBroadFolder(shortcut, dir)) null else dir
        }

        fun ref(shortcut: Shortcut): GameRef {
            val exe = GameStatsLoader.resolveExeFile(shortcut)
            return GameRef(shortcut.name, VndbLinks.linkedId(shortcut).orEmpty(), exe?.name.orEmpty(),
                exe?.let(VnEngine::gameDirOf)?.name.orEmpty())
        }
    }

    private val sync = CompatSync(File(dir(context), "compat"))
    private val results = File(dir(context), "results.json")
    private var cache: Known? = null

    private class Known(val phone: List<CompatEntry>, val list: List<CompatEntry>)

    private var refreshing = false

    private fun local(): List<CompatEntry> =
        if (results.isFile && results.length() < (4 shl 20)) CompatData.parseTested(results.readText()) else emptyList()

    @Synchronized
    private fun known(): Known = cache ?: run {
        val bundled = try {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            ""
        }
        val all = try {
            // Whatever a downloaded file says about its source, it is the public list.
            Known(local(), sync.entries(bundled, today(2)).map { it.copy(source = CompatEntry.Source.SHARED) })
        } catch (e: Exception) {
            Log.w("testlab", "cannot read compatibility results", e)
            Known(emptyList(), emptyList())
        }
        all.also { cache = it }
    }

    private fun changed() {
        synchronized(this) { cache = null }
        revision.intValue++
    }

    /** What the public list says. */
    fun statusFor(game: GameRef): GameStatus = CompatData.merge(game, known().list)

    /** What the public list says about a VNDB entry, by id, else by one of its [titles]; null: not listed. */
    fun listed(vndb: String, titles: List<String>): GameStatus? = titles.asSequence().map { statusFor(GameRef(it, vndb)) }
        .firstOrNull { it.status != TestStatus.NOT_TESTED || it.movies != MovieState.UNKNOWN }

    /** What this phone found out itself, or null. */
    fun phoneResult(game: GameRef): CompatEntry? = CompatData.phoneResult(game, known().phone)

    /** Where this phone's results and the public list disagree. */
    fun differences(): List<CompatDiff> = known().let { CompatData.differences(it.phone, it.list) }

    /** Forgets what this phone found out about a game. */
    fun forget(game: GameRef) {
        synchronized(this) { write(local().filterNot { CompatData.matches(game, it) }) }
        changed()
    }

    @Synchronized
    private fun store(added: List<CompatEntry>) {
        if (added.isEmpty()) return
        // One result per game and source: the newest replaces the older one.
        val kept = local().filterNot { old ->
            added.any { it.source == old.source && CompatData.matches(GameRef(it.title, it.vndb), old) }
        }
        write((added + kept).take(CompatData.MAX_ENTRIES))
    }

    private fun write(entries: List<CompatEntry>) {
        results.parentFile?.mkdirs()
        val temp = File(results.path + ".tmp")
        temp.writeText(CompatData.writeTested(entries))
        temp.renameTo(results)
    }

    /** Keeps the results of a run of this phone. */
    fun recordRun(report: TestReport) {
        store(CompatData.entries(report, CompatEntry.Source.LOCAL))
        changed()
    }

    /** Results a test run hands over (see SuiteHost.recordResults). */
    fun record(results: List<CompatResult>) {
        store(results.filter { it.title.isNotBlank() }.map {
            CompatEntry(cleanText(it.title, 200), vndb = it.vndb, status = listStatus(it.status),
                movies = enumOr(it.movies, MovieState.UNKNOWN), note = cleanText(it.note, 300), build = cleanText(it.build, 40),
                date = it.date.take(30), source = CompatEntry.Source.LOCAL)
        })
        changed()
    }

    /**
     * The owner wrote the public list: it is read at once. This phone's own results for [games] are dropped where the
     * list now says the same; one that still differs stays visible.
     */
    fun listWritten(text: String, games: List<GameRef>) {
        sync.written(text.toByteArray())
        synchronized(this) {
            val old = local()
            val list = CompatData.parseTested(text)
            val same = games.filter { game ->
                CompatData.phoneResult(game, old)?.let { !CompatData.differs(it, CompatData.merge(game, list)) } ?: false
            }
            val kept = old.filterNot { entry -> same.any { CompatData.matches(it, entry) } }
            if (kept.size != old.size) write(kept)
        }
        changed()
    }

    /** A mark by the user. */
    fun mark(game: GameRef, status: TestStatus, movies: MovieState, note: String) {
        store(listOf(CompatEntry(cleanText(game.title, 200), vndb = game.vndb, status = status, movies = movies,
            note = cleanText(note, 300), build = CompatOwner.appBuild(context), date = today() + "T" + SimpleDateFormat("HH:mm:ss'Z'", Locale.ROOT)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date()), source = CompatEntry.Source.MANUAL)))
        changed()
    }

    /**
     * Fetches new public results in the background ([force]: the refresh button, else at most once an hour).
     * [done] runs on a worker thread with null or a short reason why it failed.
     */
    fun refresh(force: Boolean, done: ((String?) -> Unit)? = null) {
        synchronized(this) {
            if (refreshing) return
            refreshing = true
        }
        worker.execute {
            var error: String? = null
            try {
                if (sync.refresh(force)) changed()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                changed()
            } finally {
                synchronized(this) { refreshing = false }
            }
            done?.invoke(error)
        }
    }
}
