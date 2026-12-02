package com.winlator.cmod.vndb

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.library.ComposeOverlay
import com.winlator.cmod.ui.theme.ThemedDialog
import com.winlator.cmod.ui.theme.ThemedDialogScrollBody
import com.winlator.cmod.ui.theme.ThemedDialogTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The VNDB entry of the library's ⋮ menu: finds the game on VNDB, links it, and scrapes its cover.
 * [onChanged] runs after the artwork or the link changed so the library can refresh.
 */
object VndbLibraryDialog {
    @JvmStatic
    fun show(fragment: Fragment, shortcut: Shortcut, onChanged: Runnable) {
        ComposeOverlay.show(fragment.requireActivity(), "vndb_library_dialog") { dismiss ->
            VndbLibraryPanel(shortcut, dismiss) { onChanged.run() }
        }
    }
}

@Composable
private fun VndbLibraryPanel(shortcut: Shortcut, dismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = remember { VndbStore.account(context) }
    val hideExplicit = remember { VndbStore.hideExplicitCovers(context) }

    var linkedId by remember { mutableStateOf(VndbLinks.linkedId(shortcut)) }
    var linkedTitle by remember { mutableStateOf(VndbLinks.linkedTitle(shortcut)) }
    var query by remember { mutableStateOf(VndbLinks.guessSearchTerm(shortcut.name)) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<VndbVn>>(emptyList()) }
    var changing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<VndbVn?>(null) }
    var listEditor by remember { mutableStateOf<VndbVn?>(null) }

    fun search() {
        if (query.isBlank()) return
        searching = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { VndbApi.search(VndbFilters(query = query.trim()), 1, account?.token, pageSize = 10) }
            }
            searching = false
            result.onSuccess { page ->
                results = page.items
                if (page.items.isEmpty()) message = "Nothing found for that name."
            }.onFailure { message = it.message ?: "Search failed" }
        }
    }

    // First look-up as soon as the dialog opens, using the game's name.
    LaunchedEffect(Unit) { if (linkedId == null) search() }

    fun linkAndFetch(vn: VndbVn) {
        busy = true
        message = "Downloading cover…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    VndbLinks.link(shortcut, vn)
                    VndbLinks.downloadCover(shortcut, vn)
                }
            }
            busy = false
            val linkedOnly = result.exceptionOrNull()
            if (linkedOnly == null) {
                Toast.makeText(context, "Linked to ${vn.title}, cover updated", Toast.LENGTH_SHORT).show()
            } else {
                // The link was saved first, so only the cover failed.
                Toast.makeText(context, "Linked to ${vn.title}. ${linkedOnly.message}", Toast.LENGTH_LONG).show()
            }
            linkedId = vn.id
            linkedTitle = vn.title
            detail = null
            changing = false
            results = emptyList()
            message = null
            onChanged()
            if (linkedOnly == null) dismiss()
        }
    }

    ThemedDialog(onDismissRequest = { if (!busy) dismiss() }) {
        ThemedDialogTitle("VNDB")
        ThemedDialogScrollBody(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(shortcut.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (linkedId != null && !changing) {
                Text("Linked to ${linkedTitle ?: linkedId}", style = MaterialTheme.typography.bodyLarge)
                Text(linkedId.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    val id = linkedId ?: return@Button
                    busy = true
                    message = "Downloading cover…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val vn = VndbApi.vnById(id, account?.token) ?: error("This visual novel no longer exists on VNDB")
                                VndbLinks.downloadCover(shortcut, vn)
                            }
                        }
                        busy = false
                        message = null
                        result.onSuccess { Toast.makeText(context, "Cover updated", Toast.LENGTH_SHORT).show(); onChanged(); dismiss() }
                            .onFailure { message = it.message ?: "Could not download the cover" }
                    }
                }) { Text("Fetch cover again") }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    val id = linkedId ?: return@OutlinedButton
                    scope.launch {
                        val vn = withContext(Dispatchers.IO) { runCatching { VndbApi.vnById(id, account?.token) }.getOrNull() }
                        if (vn != null) listEditor = vn else message = "Could not load the visual novel"
                    }
                }) { Text("Log / edit on my VNDB list") }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { changing = true; search() }) { Text("Link to a different visual novel") }
                TextButton(enabled = !busy, onClick = {
                    VndbLinks.unlink(shortcut)
                    linkedId = null; linkedTitle = null
                    onChanged()
                }) { Text("Unlink", color = MaterialTheme.colorScheme.error) }
            } else {
                Text("Find this game on VNDB to link it and use its cover.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        query, { query = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("Title") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() })
                    )
                    Button(enabled = !searching && !busy, onClick = { search() }) { Text("Search") }
                }
                if (searching || busy) CircularProgressIndicator(Modifier.padding(8.dp))
                results.forEach { vn -> VndbVnRow(vn, hideExplicit) { detail = vn } }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = !busy, onClick = dismiss) { Text("Close") }
        }
    }

    detail?.let { vn ->
        VndbDetailSheet(
            initial = vn, account = account, hideExplicit = hideExplicit,
            onDismiss = { detail = null },
            chooseLabel = "Link and use this cover",
            onChoose = { chosen -> linkAndFetch(chosen) }
        )
    }
    listEditor?.let { vn ->
        VndbDetailSheet(initial = vn, account = account, hideExplicit = hideExplicit, onDismiss = { listEditor = null })
    }
}
