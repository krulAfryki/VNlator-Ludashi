package com.winlator.cmod.vndb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.ui.library.LibraryImageCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** The signed-in VNDB account (a personal API token, created on vndb.org/u/tokens) and VNDB-related settings. */
object VndbStore {
    private const val PREFS = "vndb"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Account(val token: String, val user: VndbUser)

    fun account(context: Context): Account? {
        val p = prefs(context)
        val token = p.getString("token", null)?.takeIf { it.isNotBlank() } ?: return null
        val id = p.getString("user_id", null) ?: return null
        return Account(
            token,
            VndbUser(id, p.getString("username", "") ?: "", p.getBoolean("can_read", false), p.getBoolean("can_write", false))
        )
    }

    fun signIn(context: Context, token: String, user: VndbUser) {
        prefs(context).edit()
            .putString("token", token.trim())
            .putString("user_id", user.id)
            .putString("username", user.username)
            .putBoolean("can_read", user.canReadList)
            .putBoolean("can_write", user.canWriteList)
            .apply()
    }

    fun signOut(context: Context) {
        prefs(context).edit().remove("token").remove("user_id").remove("username").remove("can_read").remove("can_write").apply()
    }

    /** Covers VNDB flags as sexual/violent are shown blurred out in the app unless this is turned off. */
    fun hideExplicitCovers(context: Context): Boolean = prefs(context).getBoolean("hide_explicit_covers", true)
    fun setHideExplicitCovers(context: Context, value: Boolean) { prefs(context).edit().putBoolean("hide_explicit_covers", value).apply() }

    /** Whether launching a linked game moves it to "Playing" on the VNDB list automatically. */
    fun autoMarkPlaying(context: Context): Boolean = prefs(context).getBoolean("auto_mark_playing", false)
    fun setAutoMarkPlaying(context: Context, value: Boolean) { prefs(context).edit().putBoolean("auto_mark_playing", value).apply() }

    /** Whether newly added games are looked up on VNDB (off by default: their names leave the device). */
    fun lookupNewGames(context: Context): Boolean = prefs(context).getBoolean("lookup_new_games", false)
    fun setLookupNewGames(context: Context, value: Boolean) { prefs(context).edit().putBoolean("lookup_new_games", value).apply() }
}

/** Links library shortcuts to VNDB entries and downloads their covers. */
object VndbLinks {
    private const val EXTRA_ID = "vndbId"
    private const val EXTRA_TITLE = "vndbTitle"

    private val http: OkHttpClient by lazy { OkHttpClient() }

    fun linkedId(shortcut: Shortcut): String? = shortcut.getExtra(EXTRA_ID).takeIf { it.isNotBlank() }
    fun linkedTitle(shortcut: Shortcut): String? = shortcut.getExtra(EXTRA_TITLE).takeIf { it.isNotBlank() }

    fun link(shortcut: Shortcut, vn: VndbVn) {
        shortcut.putExtra(EXTRA_ID, vn.id)
        shortcut.putExtra(EXTRA_TITLE, vn.title)
        shortcut.saveData()
    }

    fun unlink(shortcut: Shortcut) {
        shortcut.putExtra(EXTRA_ID, null)
        shortcut.putExtra(EXTRA_TITLE, null)
        shortcut.saveData()
    }

    private fun dir(name: String): File = File(Environment.getExternalStorageDirectory(), "Winlator/$name").apply {
        if (!exists()) mkdirs()
        val nomedia = File(this, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
    }

    /**
     * Downloads the VN's cover and installs it as the shortcut's artwork: the cover (grid view), the user icon
     * (list view thumbnail) and the banner (card background). Blocking: call off the main thread.
     */
    @Throws(IOException::class)
    fun downloadCover(shortcut: Shortcut, vn: VndbVn) {
        val url = vn.imageUrl ?: throw IOException("This visual novel has no cover on VNDB")
        val bytes = http.newCall(Request.Builder().url(url).header("User-Agent", "Winlator-Ludashi-VN").build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Cover download failed (${response.code})")
            response.body?.bytes() ?: throw IOException("Empty cover response")
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Cover is not a valid image")
        try {
            val base = FileUtils.getBasename(shortcut.file.path)
            writePng(bitmap, File(dir("covers"), "$base.png"))
            writePng(bitmap, File(dir("banners"), "$base.png"))
            val side = minOf(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, 0, side, side)
            try {
                writePng(square, File(dir("icons"), "$base.user.png"))
            } finally {
                if (square !== bitmap) square.recycle()
            }
        } finally {
            bitmap.recycle()
        }
        LibraryImageCache.notifyArtworkChanged()
    }

    private fun writePng(bitmap: Bitmap, target: File) {
        // Write beside the target and rename so the library never reads a half written image.
        val pending = File(target.parentFile, target.name + ".download")
        try {
            pending.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("Could not encode cover") }
            if (!pending.renameTo(target)) throw IOException("Could not replace ${target.name}")
        } finally {
            if (pending.exists()) pending.delete()
        }
    }

    /** Best search guess for a library title: strips version/edition noise so VNDB's search finds it. */
    fun guessSearchTerm(name: String): String = name
        .replace(Regex("""[\[(（【].*?[\])）】]"""), " ")
        .replace(Regex("""\b(?:v|ver|version)\.?\s*\d+(?:\.\d+)*\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\b(?:english|eng|patched|uncensored|win|pc)\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""[_]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
}

/** Library-wide VNDB helpers: bulk cover matching and the "Playing" auto label. */
private fun normalizeTitle(text: String): String = buildString { text.lowercase().forEach { if (Character.isLetterOrDigit(it)) append(it) } }

private fun isConfidentMatch(term: String, vn: VndbVn): Boolean {
    val wanted = normalizeTitle(term)
    if (wanted.length < 3) return false
    return listOfNotNull(vn.title, vn.altTitle).map(::normalizeTitle).any { candidate ->
        candidate == wanted || (
            (candidate.contains(wanted) || wanted.contains(candidate)) &&
                minOf(candidate.length, wanted.length).toDouble() / maxOf(candidate.length, wanted.length) >= 0.6
            )
    }
}

private fun findMatch(term: String, token: String?): VndbVn? =
    VndbApi.search(VndbFilters(query = term), 1, token, pageSize = 5).items.firstOrNull { isConfidentMatch(term, it) }

/**
 * Links a newly added game to the first of [names] that VNDB matches confidently and fetches its cover.
 * The entry is read again just before writing, so settings changed meanwhile are kept. Blocking.
 */
fun VndbLinks.autoLink(container: Container, file: File, names: List<String>, token: String?) {
    for (term in names.map(::guessSearchTerm).filter { it.isNotBlank() }.distinct()) {
        val match = findMatch(term, token)
        // Stay far below VNDB's API rate limit.
        Thread.sleep(400)
        if (match == null) continue
        if (!file.isFile) return
        val shortcut = Shortcut(container, file)
        if (linkedId(shortcut) != null) return
        link(shortcut, match)
        if (match.imageUrl != null && !match.coverIsExplicit) downloadCover(shortcut, match)
        return
    }
}

fun VndbLinks.matchLibrary(
    context: Context,
    shortcuts: List<Shortcut?>,
    token: String?,
    progress: (done: Int, total: Int, name: String) -> Unit
): String {
    val candidates = shortcuts.filterNotNull().filter {
        it.file != null && it.file.name.endsWith(".desktop") && linkedId(it) == null && it.getExtra("steamAppId").isEmpty()
    }
    var linked = 0
    var covers = 0
    var skipped = 0
    var failed = 0
    candidates.forEachIndexed { index, shortcut ->
        progress(index + 1, candidates.size, shortcut.name)
        try {
            val term = guessSearchTerm(shortcut.name)
            val match = if (term.isBlank()) null else findMatch(term, token)
            if (match == null) {
                skipped++
            } else {
                link(shortcut, match)
                linked++
                if (match.imageUrl != null && !match.coverIsExplicit) {
                    downloadCover(shortcut, match)
                    covers++
                }
            }
        } catch (_: Exception) {
            failed++
        }
        // Stay far below VNDB's API rate limit.
        Thread.sleep(400)
    }
    return "Done: linked $linked, covers downloaded $covers, no confident match $skipped, failed $failed. Pull the library to refresh."
}

/** Moves a linked game to "Playing" on the user's VNDB list on launch. Blocking: call off the main thread. */
fun VndbLinks.markPlaying(context: Context, shortcut: Shortcut) {
    if (!VndbStore.autoMarkPlaying(context)) return
    val account = VndbStore.account(context) ?: return
    if (!account.user.canWriteList || !account.user.canReadList) return
    val id = linkedId(shortcut) ?: return
    try {
        val entry = VndbApi.userEntry(account.user.id, account.token, id)
        if (entry != null && entry.labels.any { it.id in 1..4 }) return
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        VndbApi.updateListEntry(
            account.token, id,
            VndbApi.ListUpdate(
                labelsAll = (entry?.labels?.map { it.id }.orEmpty() + 1).distinct(),
                labelsAdd = listOf(1),
                started = if (entry?.started == null) today else null
            )
        )
    } catch (_: Exception) {
        // Best effort: never get in the way of launching the game.
    }
}
