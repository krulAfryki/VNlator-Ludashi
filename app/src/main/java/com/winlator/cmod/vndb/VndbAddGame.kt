package com.winlator.cmod.vndb

import android.content.Context
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameRename
import com.winlator.cmod.core.NameGuess
import com.winlator.cmod.core.ShortcutCreator
import com.winlator.cmod.ui.library.ComposeOverlay
import com.winlator.cmod.ui.theme.DialogCancelButton
import com.winlator.cmod.ui.theme.DialogConfirmButton
import com.winlator.cmod.ui.theme.ThemedAlertDialog
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.isCompactDialogHeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** A game just added to the library and what to search VNDB for. */
data class NewGame(val container: Container, val file: File, val guesses: List<String>) {
    /** The text that found the entry comes first: it decides the language of the title. */
    fun searched(query: String) = copy(guesses = listOf(query) + guesses)
}

/** What a search for [query] found, the best fit first. */
data class Found(val query: String, val results: List<VndbVn>)

/** Offering the VNDB entry of games that were just added. Only the search text is sent. */
object VndbAddGame {
    /** Searches the [guesses] one after the other until one finds something. Blocking. */
    @Throws(IOException::class)
    fun find(guesses: List<String>, search: (String) -> List<VndbVn>): Found {
        for (guess in guesses) {
            val results = search(guess)
            if (results.isNotEmpty()) return Found(guess, rank(guess, results))
        }
        return Found(guesses.firstOrNull().orEmpty(), emptyList())
    }

    /** Best fit first; VNDB's own order stays for equal fits. */
    fun rank(query: String, results: List<VndbVn>) = results.sortedByDescending { NameGuess.similarity(query, it.names) }

    fun search(context: Context, query: String): List<VndbVn> =
        VndbApi.search(VndbFilters(query = query.trim()), 1, VndbStore.account(context)?.token, pageSize = 10).items

    /**
     * Gives the game the entry's title (in the language it was searched in), links it and fetches the cover. Returns the game's name and why there is no
     * cover, if there is none. Blocking.
     */
    @Throws(IOException::class)
    fun apply(context: Context, game: NewGame, vn: VndbVn): Pair<String, String?> {
        if (!game.file.isFile) throw IOException(context.getString(R.string.vnfind_gone))
        var shortcut = Shortcut(game.container, game.file)
        val others = ContainerManager(context).loadShortcuts().filter { it.file != game.file }.map { it.name }
        val files = game.file.parentFile?.list().orEmpty()
            .filter { it != game.file.name && (it.endsWith(".desktop", true) || it.endsWith(".lnk", true)) }
            .map { it.substringBeforeLast('.') }
        val name = ShortcutCreator.uniqueName(ShortcutCreator.sanitizeName(vn.titleFor(game.guesses)), others + files)
        GameRename.rename(context, shortcut, name)?.let { shortcut = Shortcut(game.container, it) }
        VndbLinks.link(shortcut, vn)
        val cover = runCatching { VndbLinks.downloadCover(shortcut, vn) }.exceptionOrNull()
        return shortcut.name to cover?.message
    }

    /** The dialog for one game. [found] is the first search, done before it opens. */
    fun show(activity: ComponentActivity, game: NewGame, found: Found, onChanged: () -> Unit) {
        ComposeOverlay.show(activity, "vndb_add_" + game.file.path) { dismiss ->
            val context = LocalContext.current.applicationContext
            val scope = rememberCoroutineScope()
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            FindDialog(game.file.nameWithoutExtension, game.guesses, found, busy, error, { search(context, it) }, dismiss) { query, vn ->
                busy = true
                error = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { apply(context, game.searched(query), vn) } }
                    busy = false
                    result.onSuccess { (name, coverProblem) ->
                        val text = if (coverProblem == null) context.getString(R.string.vnfind_linked, name)
                        else context.getString(R.string.vnfind_no_cover, name, coverProblem)
                        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        dismiss()
                        onChanged()
                    }.onFailure { error = it.message }
                }
            }
        }
    }

    /** One list for games added together: the best fit of each, ticked when it is sure. */
    fun showList(activity: ComponentActivity, games: List<Pair<NewGame, Found>>, onDone: (List<Pair<NewGame, VndbVn>>) -> Unit) {
        ComposeOverlay.show(activity, "vndb_add_list") { dismiss ->
            val context = LocalContext.current.applicationContext
            ListDialog(games, { search(context, it) }, dismiss) { dismiss(); onDone(it) }
        }
    }
}

/** An editable search with the other guesses and the results; tapping a result picks it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FindDialog(
    subject: String, guesses: List<String>, found: Found, busy: Boolean, problem: String?,
    search: (String) -> List<VndbVn>, onDismiss: () -> Unit, onPick: (query: String, VndbVn) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hideExplicit = remember { VndbStore.hideExplicitCovers(context) }
    var query by remember { mutableStateOf(found.query) }
    var results by remember { mutableStateOf(found.results) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var latest by remember { mutableStateOf(0) }

    fun run(text: String) {
        query = text
        if (text.isBlank()) return
        val id = ++latest
        searching = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { VndbAddGame.rank(text, search(text)) } }
            if (id != latest) return@launch
            searching = false
            result.onSuccess { results = it }.onFailure { results = emptyList(); error = it.message }
        }
    }

    ThemedAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        dismissButton = { DialogCancelButton(onDismiss, enabled = !busy) { Text(stringResource(R.string.vnfind_not_now)) } },
        confirmButton = {
            DialogConfirmButton({ run(query) }, enabled = !busy && !searching && query.isNotBlank()) {
                Text(stringResource(R.string.vnfind_search))
            }
        },
        // One scrolling column: with the keyboard up in landscape there is room for little else.
        text = {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    // A phone on its side has no height to spare.
                    val low = isCompactDialogHeight()
                    Column {
                        Text(stringResource(R.string.vnfind_title), fontWeight = FontWeight.SemiBold,
                            style = if (low) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge)
                        if (!low) Text(subject, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                item {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { run(query) })
                    )
                }
                if (guesses.size > 1) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        guesses.forEach { FilterChip(it == query, { if (!busy) run(it) }, label = { Text(it, maxLines = 1) }) }
                    }
                }
                if (searching || busy) item { CircularProgressIndicator(Modifier.padding(4.dp), color = controlAccentColor()) }
                (error ?: problem)?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (!searching && error == null && results.isEmpty()) item { Text(stringResource(R.string.vnfind_nothing)) }
                if (!searching) items(results, key = { it.id }) { vn -> VndbVnRow(vn, hideExplicit) { if (!busy) onPick(query, vn) } }
            }
        }
    )
}

@Composable
fun ListDialog(
    games: List<Pair<NewGame, Found>>, search: (String) -> List<VndbVn>, onDismiss: () -> Unit,
    onLink: (List<Pair<NewGame, VndbVn>>) -> Unit
) {
    val context = LocalContext.current
    val hideExplicit = remember { VndbStore.hideExplicitCovers(context) }
    val choice = remember { mutableStateMapOf<Int, VndbVn>().apply { games.forEachIndexed { i, g -> g.second.results.firstOrNull()?.let { put(i, it) } } } }
    val queries = remember { mutableStateMapOf<Int, String>() }
    val ticked = remember {
        mutableStateMapOf<Int, Boolean>().apply {
            games.forEachIndexed { i, (_, found) ->
                put(i, found.results.firstOrNull()?.let { NameGuess.strong(found.query, it.names) } == true)
            }
        }
    }
    var picking by remember { mutableStateOf<Int?>(null) }
    val selected = games.indices.filter { ticked[it] == true && choice[it] != null }

    ThemedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vnfind_list_title)) },
        dismissButton = { DialogCancelButton(onDismiss) { Text(stringResource(R.string.vnfind_not_now)) } },
        confirmButton = {
            DialogConfirmButton({ onLink(selected.map { games[it].first.searched(queries[it] ?: games[it].second.query) to choice.getValue(it) }) }, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.vnfind_link_count, selected.size))
            }
        },
        text = {
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(games.size) { i ->
                    val vn = choice[i]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(ticked[i] == true && vn != null, { ticked[i] = it }, enabled = vn != null,
                            colors = CheckboxDefaults.colors(checkedColor = controlAccentColor()))
                        Row(Modifier.weight(1f).clickable { picking = i }, horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (vn != null) VndbCover(vn, Modifier.width(44.dp).height(62.dp), hideExplicit)
                            Column {
                                Text(games[i].first.file.nameWithoutExtension, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(vn?.title ?: stringResource(R.string.vnfind_nothing), style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                TextButton({ picking = i }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.vnfind_other)) }
                            }
                        }
                    }
                }
            }
        }
    )

    picking?.let { i ->
        val (game, found) = games[i]
        FindDialog(game.file.nameWithoutExtension, game.guesses, found, false, null, search, { picking = null }) { query, vn ->
            choice[i] = vn
            queries[i] = query
            ticked[i] = true
            picking = null
        }
    }
}
