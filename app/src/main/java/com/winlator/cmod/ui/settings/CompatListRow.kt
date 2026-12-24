package com.winlator.cmod.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.testlab.CompatDiff
import com.winlator.cmod.testlab.CompatList
import com.winlator.cmod.testlab.CompatOwner
import com.winlator.cmod.testlab.GameRef
import com.winlator.cmod.testlab.resultText
import com.winlator.cmod.testlab.statusColor
import com.winlator.cmod.ui.theme.DialogCancelButton
import com.winlator.cmod.ui.theme.DialogConfirmButton
import com.winlator.cmod.ui.theme.ThemedAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings block for the owner of the public compatibility list: the GitHub token, waiting marks and the editor. */
@Composable
internal fun CompatListRow() {
    val context = LocalContext.current
    // Read so that the block follows a saved or removed key and the queue.
    val revision = CompatOwner.revision.intValue
    val owner = remember(revision) { CompatOwner.canPublish(context) }
    val waiting = remember(revision) { CompatOwner.pending(context) }
    // Not saveable: the token must not end up in the activity's saved state.
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }

    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.tlc_owner_title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(if (owner) R.string.tlc_owner_saved else R.string.tlc_owner_how),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        if (!owner) {
            OutlinedTextField(token, { token = it; error = null }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.tlc_owner_token)) }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
            Spacer(Modifier.height(6.dp))
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!owner) Button({
                busy = true
                error = null
                val pasted = token
                CompatOwner.saveKey(context, pasted) {
                    busy = false
                    error = it
                    if (it == null) {
                        token = ""
                        forget(context, pasted)
                        Toast.makeText(context, R.string.tlc_owner_key_ok, Toast.LENGTH_SHORT).show()
                    }
                }
            }, enabled = !busy && token.isNotBlank()) { Text(stringResource(R.string.tlc_owner_check)) }
            if (owner) {
                Button({ editor = true }, enabled = !busy) { Text(stringResource(R.string.tlc_owner_edit_list)) }
                if (waiting > 0) OutlinedButton({
                    busy = true
                    error = null
                    CompatOwner.sendPending(context) {
                        busy = false
                        error = it
                        if (it == null) Toast.makeText(context, R.string.tlc_owner_published, Toast.LENGTH_SHORT).show()
                    }
                }, enabled = !busy) { Text(stringResource(R.string.tlc_owner_send, waiting)) }
                OutlinedButton({ CompatOwner.removeKey(context); error = null }, enabled = !busy) {
                    Text(stringResource(R.string.tlc_owner_remove))
                }
            }
            OutlinedButton({ compare = true }, enabled = !busy) { Text(stringResource(R.string.tlc_compare)) }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }
    if (compare) CompareDialog(owner) { compare = false }
    if (editor && owner) ListEditor { editor = false }
}

/** Takes the pasted token off the clipboard, which a running game could otherwise read. */
private fun forget(context: Context, token: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    if (clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim() == token.trim()) clipboard.clearPrimaryClip()
}

private val STATUSES = listOf("works" to R.string.tlc_status_works, "minor" to R.string.tlc_status_minor,
    "broken" to R.string.tlc_status_broken, "untested" to R.string.tlc_status_untested)
private val MOVIES = listOf("works" to R.string.tlc_movies_play, "broken" to R.string.tlc_movies_fail,
    "none" to R.string.tlc_movies_none, "unknown" to R.string.tlc_movies_not_seen)

/** Every game this phone has another result for than the public list; the owner can send or drop each one. */
@Composable
internal fun CompareDialog(owner: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val revision = CompatDb.revision.intValue
    var fetched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val rows by produceState<List<CompatDiff>?>(null, revision, fetched) {
        value = withContext(Dispatchers.IO) { CompatDb.of(context).differences() }
    }
    // Compare with the list as it is now, not with an hour-old copy.
    LaunchedEffect(Unit) {
        CompatDb.of(context).refresh(true) { failed -> Handler(Looper.getMainLooper()).post { error = failed; fetched = true } }
    }
    // Asked in dialogs of their own: a ThemedAlertHost popup would open behind this one.
    var send by remember { mutableStateOf<CompatDiff?>(null) }
    var drop by remember { mutableStateOf<CompatDiff?>(null) }
    var busy by remember { mutableStateOf(false) }
    CompareDialog(rows, error, owner, busy, close, { send = it }, { drop = it })
    send?.let { row ->
        ThemedAlertDialog(
            onDismissRequest = { send = null },
            title = { Text(stringResource(R.string.tlc_update_list)) },
            text = {
                Text(stringResource(R.string.tlc_update_ask, row.phone.title, resultText(row.phone.status, row.phone.movies)) +
                    if (row.phone.note.isEmpty()) "" else "\n\n" + CompatList.note(row.phone.note))
            },
            dismissButton = { DialogCancelButton({ send = null }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                DialogConfirmButton({
                    send = null
                    busy = true
                    CompatOwner.publish(context, row.phone) {
                        busy = false
                        error = it
                        if (it == null) Toast.makeText(context, R.string.tlc_owner_published, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.tlc_update_list)) }
            }
        )
    }
    drop?.let { row ->
        ThemedAlertDialog(
            onDismissRequest = { drop = null },
            title = { Text(stringResource(R.string.tlc_forget)) },
            text = { Text(stringResource(R.string.tlc_forget_ask, row.phone.title)) },
            dismissButton = { DialogCancelButton({ drop = null }) { Text(stringResource(R.string.cancel)) } },
            confirmButton = {
                DialogConfirmButton({
                    drop = null
                    CompatDb.of(context).forget(GameRef(row.phone.title, row.phone.vndb))
                }) { Text(stringResource(R.string.tlc_forget)) }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompareDialog(rows: List<CompatDiff>?, error: String?, owner: Boolean, busy: Boolean, close: () -> Unit,
                           publish: (CompatDiff) -> Unit, forget: (CompatDiff) -> Unit) {
    ThemedAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.tlc_compare)) },
        confirmButton = { DialogCancelButton(close) { Text(stringResource(R.string.tlc_owner_close)) } },
        text = {
            Column {
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (rows == null || busy) CircularProgressIndicator(Modifier.padding(12.dp))
                if (rows != null && rows.isEmpty()) Text(stringResource(R.string.tlc_compare_same))
                else if (rows != null) LazyColumn {
                    items(rows, { it.phone.title }) { row ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text(row.phone.title, style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.tlc_phone_says, resultText(row.phone.status, row.phone.movies)),
                                style = MaterialTheme.typography.bodyMedium, color = statusColor(row.phone.status))
                            Text(stringResource(R.string.tlc_list_says, resultText(row.list.status, row.list.movies)),
                                style = MaterialTheme.typography.bodyMedium, color = statusColor(row.list.status))
                            if (row.phone.note.isNotEmpty()) Text(row.phone.note, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (owner) OutlinedButton({ publish(row) }, enabled = !busy) { Text(stringResource(R.string.tlc_update_list)) }
                                TextButton({ forget(row) }, enabled = !busy) { Text(stringResource(R.string.tlc_forget)) }
                            }
                        }
                    }
                }
            }
        }
    )
}

/** All entries of the public list, searchable; a tap changes or deletes one. */
@Composable
private fun ListEditor(close: () -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<CompatList.Row>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<CompatList.Row?>(null) }
    var load by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(load) {
        rows = null
        CompatOwner.load(context) { loaded, failed ->
            rows = loaded.orEmpty()
            error = failed
        }
    }
    ThemedAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.tlc_owner_edit_list)) },
        confirmButton = { DialogCancelButton(close) { Text(stringResource(R.string.tlc_owner_close)) } },
        text = {
            Column {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.tlc_owner_search)) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val all = rows
                if (all == null) CircularProgressIndicator(Modifier.padding(12.dp))
                else LazyColumn {
                    items(all.filter { it.title.contains(search.trim(), true) }) { row ->
                        Column(Modifier.fillMaxWidth().clickable { open = row }.padding(vertical = 8.dp)) {
                            Text(row.title, style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(STATUSES.firstOrNull { it.first == row.status }?.second,
                                MOVIES.firstOrNull { it.first == row.movies }?.second).map { stringResource(it) }.joinToString("  ·  "),
                                style = MaterialTheme.typography.bodySmall)
                            if (row.note.isNotEmpty()) Text(row.note, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    )
    open?.let { row ->
        EntryDialog(row, { open = null }) {
            open = null
            load++
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryDialog(row: CompatList.Row, cancel: () -> Unit, saved: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(row.status) }
    var movies by remember { mutableStateOf(row.movies) }
    var note by remember { mutableStateOf(row.note) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val done: (String?) -> Unit = {
        busy = false
        error = it
        if (it == null) {
            Toast.makeText(context, R.string.tlc_owner_published, Toast.LENGTH_SHORT).show()
            saved()
        }
    }

    @Composable
    fun choices(values: List<Pair<String, Int>>, chosen: String, choose: (String) -> Unit) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            values.forEach { (value, label) -> FilterChip(chosen == value, { choose(value) }, { Text(stringResource(label)) }) }
        }
    }

    ThemedAlertDialog(
        onDismissRequest = { if (!busy) cancel() },
        title = { Text(row.title) },
        dismissButton = { DialogCancelButton(cancel, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            DialogConfirmButton({
                busy = true
                CompatOwner.edit(context, row.title, status, movies, note, done)
            }, enabled = !busy) { Text(stringResource(R.string.tlc_save)) }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices(STATUSES, status) { status = it }
                Spacer(Modifier.height(8.dp))
                choices(MOVIES, movies) { movies = it }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.tlc_mark_note)) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton({ confirm = true }, enabled = !busy) { Text(stringResource(R.string.tlc_owner_delete)) }
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        }
    )
    if (confirm) ThemedAlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.tlc_owner_delete)) },
        text = { Text(stringResource(R.string.tlc_owner_delete_ask, row.title)) },
        dismissButton = { DialogCancelButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            DialogConfirmButton({
                confirm = false
                busy = true
                CompatOwner.delete(context, row.title, done)
            }, destructive = true) { Text(stringResource(R.string.tlc_owner_delete)) }
        }
    )
}
