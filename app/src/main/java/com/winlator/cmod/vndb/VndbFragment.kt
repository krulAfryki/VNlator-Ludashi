package com.winlator.cmod.vndb

import android.content.Intent
import androidx.compose.ui.res.stringResource
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The VNDB tab: visual novel search with the website's filters, the user's list, and the account. */
class VndbFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        applyAppFullscreen(activity as? MainActivity)
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme { VndbScreen() } }
        }
    }

    override fun onResume() {
        super.onResume()
        (activity as? MainActivity)?.setDetailMode(false)
        (activity as? AppCompatActivity)?.supportActionBar?.setTitle(R.string.vndb)
    }
}

@Composable
private fun VndbScreen() {
    val context = LocalContext.current
    val activity = context as? MainActivity
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp

    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose {
            if (landscape && activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                activity?.setBottomNavigationVisible(true)
                activity?.setMainToolbarVisible(true)
            }
        }
    }

    var account by remember { mutableStateOf(VndbStore.account(context)) }
    var hideExplicit by remember { mutableStateOf(VndbStore.hideExplicitCovers(context)) }
    var tab by rememberSaveable { mutableStateOf(0) }
    // New results of the public compatibility list, at most once an hour.
    LaunchedEffect(Unit) { CompatDb.of(context).refresh(false) }
    val searchState = remember { SearchState() }

    Column(Modifier.fillMaxSize()) {
        if (landscape) {
            LandscapeMainNavigation(activity = activity, selected = R.id.main_menu_vndb, title = "VNDB")
        }
        TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            listOf("Search", "My list", "Reading", "Account").forEachIndexed { index, label ->
                Tab(selected = tab == index, onClick = { tab = index }, text = { Text(label) })
            }
        }
        Box(Modifier.weight(1f)) {
            // The search state lives here so the result list survives switching tabs.
            if (tab == 0) SearchTab(searchState, account, hideExplicit)
            if (tab == 1) MyListTab(account, hideExplicit, onLogin = { tab = 3 })
            if (tab == 2) com.winlator.cmod.reading.ReadingTab()
            if (tab == 3) AccountTab(
                account = account,
                hideExplicit = hideExplicit,
                onAccount = { account = it },
                onHideExplicit = { hideExplicit = it; VndbStore.setHideExplicitCovers(context, it) }
            )
        }
    }
}

// ------------------------------------------------------------------ search

private class RequestCounter { var value = 0 }

private class SearchState {
    var filters by mutableStateOf(VndbFilters())
    var queryText by mutableStateOf("")
    var results by mutableStateOf<List<VndbVn>>(emptyList())
    var page by mutableStateOf(1)
    var more by mutableStateOf(false)
    val counter = RequestCounter()
}

@Composable
private fun SearchTab(state: SearchState, account: VndbStore.Account?, hideExplicit: Boolean) {
    val scope = rememberCoroutineScope()
    var filters by state::filters
    var queryText by state::queryText
    var results by state::results
    var page by state::page
    var more by state::more
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<VndbVn?>(null) }
    val counter = state.counter

    fun load(f: VndbFilters, nextPage: Int) {
        val id = ++counter.value
        loading = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { VndbApi.search(f, nextPage, account?.token) } }
            if (id != counter.value) return@launch
            loading = false
            result.onSuccess { p ->
                results = if (nextPage == 1) p.items else results + p.items
                more = p.more
                page = nextPage
            }.onFailure { error = it.message ?: "Search failed" }
        }
    }

    LaunchedEffect(Unit) { if (results.isEmpty()) load(filters, 1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                queryText, { queryText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Search visual novels") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    filters = filters.copy(query = queryText.trim()); load(filters, 1)
                })
            )
            IconButton(onClick = { showFilters = true }) {
                Icon(Icons.Outlined.FilterList, "Filters", tint = if (filters.copy(query = "").isDefault) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
            }
        }
        if (loading && results.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!loading && error == null && results.isEmpty()) {
            Text("No visual novels match.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { vn -> VndbVnRow(vn, hideExplicit) { selected = vn } }
            if (more) {
                item {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        if (loading) CircularProgressIndicator() else OutlinedButton(onClick = { load(filters, page + 1) }) { Text("Load more") }
                    }
                }
            }
        }
    }

    if (showFilters) {
        VndbFilterSheet(
            current = filters.copy(query = queryText.trim()),
            onApply = { applied -> filters = applied; showFilters = false; load(applied, 1) },
            onDismiss = { showFilters = false }
        )
    }
    selected?.let { vn ->
        VndbDetailSheet(vn, account, hideExplicit, onDismiss = { selected = null })
    }
}

// ----------------------------------------------------------------- my list

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyListTab(account: VndbStore.Account?, hideExplicit: Boolean, onLogin: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var labels by remember { mutableStateOf(VndbApi.DEFAULT_LABELS) }
    var selectedLabel by rememberSaveable { mutableStateOf(0) }
    var entries by remember { mutableStateOf<List<VndbListEntry>>(emptyList()) }
    var page by remember { mutableStateOf(1) }
    var more by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<VndbVn?>(null) }
    var logText by remember { mutableStateOf("") }
    var logBusy by remember { mutableStateOf(false) }
    val counter = remember { RequestCounter() }

    if (account == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            Text("Log in to see and edit your VNDB list.", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onLogin) { Text("Go to Account") }
        }
        return
    }

    fun load(nextPage: Int) {
        val id = ++counter.value
        loading = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { VndbApi.userList(account.user.id, account.token, nextPage, selectedLabel.takeIf { it != 0 }) }
            }
            if (id != counter.value) return@launch
            loading = false
            result.onSuccess { p ->
                entries = if (nextPage == 1) p.items else entries + p.items
                more = p.more
                page = nextPage
            }.onFailure { error = it.message ?: "Could not load your list" }
        }
    }

    LaunchedEffect(account.token) {
        withContext(Dispatchers.IO) { runCatching { VndbApi.userLabels(account.user.id, account.token) } }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { labels = it }
    }
    LaunchedEffect(account.token, selectedLabel) { load(1) }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(4.dp))
        // Manual logging: any visual novel can be logged by its VNDB id or link.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                logText, { logText = it }, modifier = Modifier.weight(1f), singleLine = true,
                label = { Text("Log a visual novel by ID or link") }, placeholder = { Text("v17  or  vndb.org/v17") }
            )
            Button(enabled = logText.isNotBlank() && !logBusy, onClick = {
                val id = VndbApi.parseVnId(logText)
                if (id == null) {
                    Toast.makeText(context, "That is not a VNDB id", Toast.LENGTH_SHORT).show()
                } else {
                    logBusy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { VndbApi.vnById(id, account.token) } }
                        logBusy = false
                        result.onSuccess { vn ->
                            if (vn == null) Toast.makeText(context, "No visual novel $id on VNDB", Toast.LENGTH_SHORT).show() else { selected = vn; logText = "" }
                        }.onFailure { Toast.makeText(context, it.message ?: "Lookup failed", Toast.LENGTH_SHORT).show() }
                    }
                }
            }) { Text("Log") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selectedLabel == 0, onClick = { selectedLabel = 0 }, label = { Text("All") })
            labels.filter { it.id != 0 }.forEach { label ->
                FilterChip(selected = selectedLabel == label.id, onClick = { selectedLabel = label.id }, label = { Text(label.label) })
            }
        }
        if (loading && entries.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!loading && error == null && entries.isEmpty()) {
            Text("Nothing here yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.vn.id }) { entry ->
                val summary = listOfNotNull(
                    entry.labels.joinToString(", ") { it.label }.takeIf { it.isNotBlank() },
                    entry.vote?.let { "Vote ${formatVote(it)}" },
                    entry.started?.let { "Started $it" },
                    entry.finished?.let { "Finished $it" }
                ).joinToString("  ·  ")
                VndbVnRow(entry.vn, hideExplicit, trailing = summary.ifBlank { null }) { selected = entry.vn }
            }
            if (more) {
                item {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        if (loading) CircularProgressIndicator() else OutlinedButton(onClick = { load(page + 1) }) { Text("Load more") }
                    }
                }
            }
        }
    }

    selected?.let { vn ->
        VndbDetailSheet(vn, account, hideExplicit, onDismiss = { selected = null }, onChanged = { load(1) })
    }
}

// ----------------------------------------------------------------- account

@Composable
private fun AccountTab(
    account: VndbStore.Account?,
    hideExplicit: Boolean,
    onAccount: (VndbStore.Account?) -> Unit,
    onHideExplicit: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var autoPlaying by remember { mutableStateOf(VndbStore.autoMarkPlaying(context)) }
    var lookupNew by remember { mutableStateOf(VndbStore.lookupNewGames(context)) }
    var matchStatus by remember { mutableStateOf<String?>(null) }
    var matching by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (account == null) {
            Text("Log in to VNDB", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "VNDB logins use a personal API token. Open vndb.org/u/tokens while logged in on the website, add a token " +
                    "with list access (read and write), then paste it here.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://vndb.org/u/tokens")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("Open the token page") }
            OutlinedTextField(
                token, { token = it }, label = { Text("API token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = token.isNotBlank() && !busy, onClick = {
                busy = true
                error = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { VndbApi.authenticate(token) } }
                    busy = false
                    result.onSuccess { user ->
                        VndbStore.signIn(context, token, user)
                        token = ""
                        onAccount(VndbStore.account(context))
                    }.onFailure { error = it.message ?: "Login failed" }
                }
            }) { Text(if (busy) "Checking…" else "Log in") }
        } else {
            Text("Signed in as ${account.user.username.ifBlank { account.user.id }}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "${account.user.id}  ·  list ${if (account.user.canReadList) "readable" else "not readable"}, ${if (account.user.canWriteList) "editable" else "read only"}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = { VndbStore.signOut(context); onAccount(null) }) { Text("Log out") }
        }

        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hide explicit covers", style = MaterialTheme.typography.bodyLarge)
                Text("Covers VNDB flags as sexual or violent show as 18+ in the VNDB tab.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(hideExplicit, onHideExplicit)
        }
        if (account != null && account.user.canWriteList) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mark as Playing when launched", style = MaterialTheme.typography.bodyLarge)
                    Text("Games linked to a VNDB entry get the Playing label (and a start date) the first time you launch them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(autoPlaying, { autoPlaying = it; VndbStore.setAutoMarkPlaying(context, it) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.vnlib_lookup_title), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.vnlib_lookup_summary), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(lookupNew, { lookupNew = it; VndbStore.setLookupNewGames(context, it) })
        }

        Spacer(Modifier.height(4.dp))
        Text("Library covers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Looks up every game in your library that isn't linked yet on VNDB by its name and, when the match is confident, " +
                "links it and replaces its artwork with the VNDB cover. Games can also be linked one by one from the ⋮ menu in the library. " +
                "Explicit covers are never downloaded automatically.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        matchStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (matching) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(enabled = !matching, onClick = {
            matching = true
            matchStatus = "Starting…"
            val appContext = context.applicationContext
            scope.launch {
                val summary = withContext(Dispatchers.IO) {
                    runCatching {
                        VndbLinks.matchLibrary(appContext, ContainerManager(appContext).loadShortcuts(), account?.token) { done, total, name ->
                            matchStatus = "Matching $done / $total: $name"
                        }
                    }
                }
                matching = false
                matchStatus = summary.fold({ it }, { "Failed: ${it.message}" })
            }
        }) { Text("Match covers for my library") }
    }
}
