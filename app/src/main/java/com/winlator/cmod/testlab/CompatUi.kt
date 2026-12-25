package com.winlator.cmod.testlab

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.ThemedAlertHost
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Status and movie facts of one game, as shown in the library. [status] is the public list's, [phone] what this phone
 * found out. [movies] is null while the folder is not scanned.
 */
data class CompatView(val status: GameStatus, val movies: MoviesInFiles?, val phone: CompatEntry? = null)

private val scanner by lazy { Executors.newSingleThreadExecutor().asCoroutineDispatcher() }

/** Cards come and go while scrolling: a folder is walked again only after some minutes. */
private val recent = ConcurrentHashMap<String, Pair<Long, MoviesInFiles>>()

private fun movies(context: android.content.Context, folder: File): MoviesInFiles {
    val now = System.currentTimeMillis()
    recent[folder.path]?.let { if (now - it.first < 10 * 60_000) return it.second }
    return MovieScan.forGame(folder, CompatDb.dir(context)).state.also { recent[folder.path] = now to it }
}

/** The shortcuts behind the library's cards, which only know the shortcut's path. */
object CompatLibrary {
    private val shortcuts = ConcurrentHashMap<String, Shortcut>()

    /** Called for every shortcut the library lists; also looks for new public results (at most hourly). */
    @JvmStatic
    fun register(context: android.content.Context, shortcut: Shortcut) {
        shortcuts[shortcut.file.path] = shortcut
        if (CompatDb.enabled(context)) CompatDb.of(context).refresh(false)
    }

    fun shortcut(path: String): Shortcut? = shortcuts[path]
}

@Composable
private fun rememberCompat(key: String, ref: () -> GameRef?, gameDir: () -> File?): CompatView? {
    val context = LocalContext.current.applicationContext
    val revision = CompatDb.revision.intValue
    val view by produceState<CompatView?>(null, key, revision) {
        val db = CompatDb.of(context)
        var dir: File? = null
        value = withContext(Dispatchers.IO) {
            val game = ref() ?: return@withContext null
            dir = gameDir()
            CompatView(db.statusFor(game), dir.let { if (it == null) MoviesInFiles.UNKNOWN else MovieScan.cached(it, CompatDb.dir(context))?.state },
                db.phoneResult(game))
        }
        val folder = dir ?: return@produceState
        val movies = withContext(scanner) { movies(context, folder) }
        value = value?.copy(movies = movies)
    }
    return view
}

internal fun statusIcon(status: TestStatus): ImageVector = when (status) {
    TestStatus.WORKS -> Icons.Outlined.CheckCircle
    TestStatus.MINOR -> Icons.Outlined.WarningAmber
    TestStatus.BROKEN -> Icons.Outlined.Cancel
    TestStatus.NOT_TESTED -> Icons.Outlined.HelpOutline
}

internal fun statusColor(status: TestStatus): Color = when (status) {
    TestStatus.WORKS -> Color(0xFF4CAF50)
    TestStatus.MINOR -> Color(0xFFFFA726)
    TestStatus.BROKEN -> Color(0xFFEF5350)
    TestStatus.NOT_TESTED -> Color(0xFF9E9E9E)
}

internal fun statusLabel(status: TestStatus) = when (status) {
    TestStatus.WORKS -> R.string.tlc_status_works
    TestStatus.MINOR -> R.string.tlc_status_minor
    TestStatus.BROKEN -> R.string.tlc_status_broken
    TestStatus.NOT_TESTED -> R.string.tlc_status_untested
}

/** The movie answer in a word or two: whether they play, else whether there are any. Null: nothing to say yet. */
private fun movieShort(view: CompatView): Int? = when (view.status.movies) {
    MovieState.WORKS -> R.string.tlc_movies_play
    MovieState.BROKEN -> R.string.tlc_movies_fail
    MovieState.NONE -> R.string.tlc_movies_none
    MovieState.UNKNOWN -> when (view.movies) {
        MoviesInFiles.YES -> R.string.tlc_movies_yes
        MoviesInFiles.PROBABLY -> R.string.tlc_movies_probably
        MoviesInFiles.NONE_FOUND -> R.string.tlc_movies_none
        MoviesInFiles.UNKNOWN, null -> null
    }
}

@Composable
private fun Chip(icon: ImageVector, tint: Color, text: String, onArtwork: Boolean) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (onArtwork) Color.Black.copy(.66f) else MaterialTheme.colorScheme.surfaceVariant.copy(.75f),
        contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(13.dp), tint = tint)
            Spacer(Modifier.width(3.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The two small badges of a card; [column] stacks them for narrow grid cards. */
@Composable
fun CompatChips(view: CompatView, onArtwork: Boolean, column: Boolean = false) {
    val chips: @Composable () -> Unit = {
        Chip(statusIcon(view.status.status), statusColor(view.status.status), stringResource(statusLabel(view.status.status)), onArtwork)
        movieShort(view)?.let {
            val bad = view.status.movies == MovieState.BROKEN
            Chip(Icons.Outlined.Movie, if (bad) statusColor(TestStatus.BROKEN) else if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
                stringResource(it), onArtwork)
        }
    }
    if (column) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) { chips() }
    else Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { chips() }
}

/** Badges for a library card; nothing while test mode is off. */
@Composable
fun LibraryCompatBadge(shortcutPath: String, onArtwork: Boolean, column: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!CompatDb.enabled(context)) return
    val view = rememberCompat(shortcutPath, { CompatLibrary.shortcut(shortcutPath)?.let(CompatDb::ref) },
        { CompatLibrary.shortcut(shortcutPath)?.let(CompatDb::gameDir) }) ?: return
    Column(modifier.padding(top = 3.dp)) { CompatChips(view, onArtwork, column) }
}

/** The public list's badge on a VNDB entry. An entry that is not listed says so only with [showUntested]. */
@Composable
fun VndbCompatChips(vndb: String, titles: List<String>, showUntested: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val revision = CompatDb.revision.intValue
    val view by produceState<CompatView?>(null, vndb, revision) {
        value = withContext(Dispatchers.IO) {
            val status = CompatDb.of(context).listed(vndb, titles)
            if (status == null && !showUntested) null else CompatView(status ?: GameStatus(), null)
        }
    }
    view?.let { CompatChips(it, onArtwork = false) }
}

/** Icon and text for one game in a list: tested status and movies. Shown whether test mode is on or not. */
@Composable
fun CompatLine(ref: GameRef, gameDir: File?, modifier: Modifier = Modifier) {
    val view = rememberCompat("$ref|$gameDir", { ref }, { gameDir }) ?: return
    Column(modifier) { CompatChips(view, onArtwork = false) }
}

/** The full line of the game page, with the buttons to mark the game and to fetch new results. */
@Composable
fun CompatCard(shortcut: Shortcut, onArtwork: Boolean = false) {
    val context = LocalContext.current
    if (!CompatDb.enabled(context)) return
    val view = rememberCompat(shortcut.file.path, { CompatDb.ref(shortcut) }, { CompatDb.gameDir(shortcut) }) ?: return
    val activity = remember(context) { context as? AppCompatActivity }
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = if (onArtwork) Color.Black.copy(.55f) else MaterialTheme.colorScheme.surface,
        contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.18f) else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 8.dp)) {
            val status = view.status
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(statusIcon(status.status), null, Modifier.size(18.dp), tint = statusColor(status.status))
                Spacer(Modifier.width(7.dp))
                Text(stringResource(R.string.tlc_list_says, stringResource(statusLabel(status.status))) + if (status.date.isEmpty()) "" else "  ·  " + status.date.take(10),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            if (status.note.isNotEmpty()) Text(status.note, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            view.phone?.let { PhoneResult(it, status) }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Movie, null, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(stringResource(when (view.movies) {
                    MoviesInFiles.YES -> R.string.tlc_files_yes
                    MoviesInFiles.PROBABLY -> R.string.tlc_files_probably
                    MoviesInFiles.NONE_FOUND -> R.string.tlc_files_none
                    MoviesInFiles.UNKNOWN -> R.string.tlc_files_unknown
                    null -> R.string.tlc_files_scanning
                }) + when (status.movies) {
                    MovieState.WORKS -> "  ·  " + stringResource(R.string.tlc_movies_play)
                    MovieState.BROKEN -> "  ·  " + stringResource(R.string.tlc_movies_fail)
                    else -> ""
                }, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({
                    CompatDb.of(context).refresh(true) { error ->
                        if (error != null) activity?.runOnUiThread { ThemedAlertHost.info(activity, activity.getString(R.string.tlc_refresh), error) }
                    }
                }) { Text(stringResource(R.string.tlc_refresh)) }
                TextButton({ activity?.let { showMarkDialog(it, shortcut) } }) { Text(stringResource(R.string.tlc_mark)) }
            }
        }
    }
}

/** "Has problems · movies fail": a result in a few words; the movies only when something is known. */
@Composable
internal fun resultText(status: TestStatus, movies: MovieState): String = listOfNotNull(statusLabel(status), when (movies) {
    MovieState.WORKS -> R.string.tlc_movies_play
    MovieState.BROKEN -> R.string.tlc_movies_fail
    MovieState.NONE -> R.string.tlc_movies_none
    MovieState.UNKNOWN -> null
}).map { stringResource(it) }.joinToString("  ·  ")

/** What this phone found out, under what the list says; the owner can send it from here. */
@Composable
private fun PhoneResult(phone: CompatEntry, list: GameStatus) {
    val context = LocalContext.current
    val differs = CompatData.differs(phone, list)
    val owner = remember(CompatOwner.revision.intValue) { CompatOwner.canPublish(context) }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(statusIcon(phone.status), null, Modifier.size(18.dp), tint = statusColor(phone.status))
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.tlc_phone_says, resultText(phone.status, phone.movies)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(if (differs) R.string.tlc_phone_differs else R.string.tlc_phone_same), style = MaterialTheme.typography.bodySmall)
        }
        if (differs && owner) TextButton({ (context as? AppCompatActivity)?.let { askPublish(it, phone) } }) {
            Text(stringResource(R.string.tlc_update_list))
        }
    }
}

private fun words(activity: AppCompatActivity, entry: CompatEntry) = activity.getString(statusLabel(entry.status)) + when (entry.movies) {
    MovieState.WORKS -> R.string.tlc_movies_play
    MovieState.BROKEN -> R.string.tlc_movies_fail
    MovieState.NONE -> R.string.tlc_movies_none
    MovieState.UNKNOWN -> null
}?.let { ", " + activity.getString(it) }.orEmpty()

/** Asks, then writes one result of this phone to the public list. The only way a result gets there from the library. */
private fun askPublish(activity: AppCompatActivity, entry: CompatEntry) {
    val text = activity.getString(R.string.tlc_update_ask, entry.title, words(activity, entry)) +
        if (entry.note.isEmpty()) "" else "\n\n" + CompatList.note(entry.note)
    ThemedAlertHost.confirm(activity, activity.getString(R.string.tlc_update_list), text, activity.getString(R.string.tlc_update_list), Runnable {
        CompatOwner.publish(activity, entry) { error ->
            if (error == null) Toast.makeText(activity, R.string.tlc_owner_published, Toast.LENGTH_SHORT).show()
            else if (!activity.isDestroyed) ThemedAlertHost.info(activity, activity.getString(R.string.tlc_owner_failed_title),
                error + "\n\n" + activity.getString(R.string.tlc_owner_waits))
        }
    })
}

/** "Mark as tested…": works / problems / broken, then the movies, then a note. The mark stays on this phone. */
fun showMarkDialog(activity: AppCompatActivity, shortcut: Shortcut) {
    Executors.newSingleThreadExecutor().apply {
        execute {
            val game = CompatDb.ref(shortcut)
            activity.runOnUiThread { markStatus(activity, game) }
        }
        shutdown()
    }
}

private fun markStatus(activity: AppCompatActivity, game: GameRef) {
    val statuses = listOf(TestStatus.WORKS, TestStatus.MINOR, TestStatus.BROKEN)
    val next = activity.getString(R.string.tlc_next)
    val cancel = activity.getString(R.string.cancel)
    ThemedAlertHost.pick(activity, activity.getString(R.string.tlc_mark_title), game.title,
        statuses.map { ThemedAlertHost.Choice(activity.getString(statusLabel(it))) }, 0, next, cancel) { status ->
        val movies = listOf(MovieState.WORKS to R.string.tlc_movies_play, MovieState.BROKEN to R.string.tlc_movies_fail,
            MovieState.NONE to R.string.tlc_movies_none, MovieState.UNKNOWN to R.string.tlc_movies_not_seen)
        ThemedAlertHost.pick(activity, activity.getString(R.string.tlc_mark_movies), game.title,
            movies.map { ThemedAlertHost.Choice(activity.getString(it.second)) }, 3, next, cancel) { movie ->
            ThemedAlertHost.prompt(activity, activity.getString(R.string.tlc_mark_note), "", activity.getString(R.string.tlc_save)) { note ->
                val answer = movies[movie].first
                CompatDb.of(activity).mark(game, statuses[status], answer, note)
            }
        }
    }
}
