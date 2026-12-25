package com.winlator.cmod.vndb

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.testlab.VndbCompatChips
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory image cache for VNDB covers (they are fetched from images.vndb.org). */
object VndbImages {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount / 1024
    }
    private val client: OkHttpClient by lazy { OkHttpClient() }

    fun peek(url: String): Bitmap? = cache.get(url)

    /** Blocking; call off the main thread. Decodes at most ~[maxSide] px on the long edge. */
    fun load(url: String, maxSide: Int): Bitmap? {
        cache.get(url)?.let { return it }
        return try {
            val bytes = client.newCall(Request.Builder().url(url).header("User-Agent", "Winlator-Ludashi-VN").build()).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            bitmap?.also { cache.put(url, it) }
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun VndbCover(vn: VndbVn, modifier: Modifier, hideExplicit: Boolean, full: Boolean = false) {
    val url = if (full) vn.imageUrl else (vn.thumbnailUrl ?: vn.imageUrl)
    val hidden = hideExplicit && vn.coverIsExplicit
    val bitmap by produceState<Bitmap?>(if (hidden) null else url?.let(VndbImages::peek), url, hidden) {
        value = if (url == null || hidden) null else withContext(Dispatchers.IO) { VndbImages.load(url, if (full) 900 else 400) }
    }
    val shape = RoundedCornerShape(8.dp)
    val current = bitmap
    if (current != null) {
        Image(current.asImageBitmap(), vn.title, modifier.then(Modifier.background(MaterialTheme.colorScheme.surfaceVariant, shape)), contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant, shape), contentAlignment = Alignment.Center) {
            Text(
                if (hidden) "18+" else if (url == null) "No cover" else "…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun formatRating(rating: Double?): String? = rating?.let { String.format(Locale.US, "%.2f", it / 10.0) }

fun formatVote(vote: Int?): String = vote?.let { String.format(Locale.US, "%.1f", it / 10.0) } ?: ""

/** "8", "8.5", "8,5" -> 80 / 85. Null when blank or out of 1..10. */
fun parseVote(text: String): Int? {
    val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    val vote = Math.round(value * 10).toInt()
    return vote.takeIf { it in 10..100 }
}

fun formatLength(vn: VndbVn): String? = when {
    vn.lengthMinutes != null && vn.lengthMinutes > 0 -> {
        val hours = vn.lengthMinutes / 60
        val minutes = vn.lengthMinutes % 60
        if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }
    vn.length != null -> VndbApi.LENGTH_LABELS[vn.length]?.substringBefore(" (")
    else -> null
}

@Composable
fun VndbVnRow(vn: VndbVn, hideExplicit: Boolean, trailing: String? = null, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VndbCover(vn, Modifier.width(62.dp).height(88.dp), hideExplicit)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(vn.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (vn.altTitle != null && vn.altTitle != vn.title) {
                    Text(vn.altTitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val meta = listOfNotNull(
                    vn.released?.takeIf { it.isNotBlank() },
                    formatLength(vn),
                    formatRating(vn.rating)?.let { "★ $it" + if (vn.voteCount > 0) " (${vn.voteCount})" else "" }
                ).joinToString("  ·  ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (vn.developers.isNotEmpty()) {
                    Text(vn.developers.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                VndbCompatChips(vn.id, listOfNotNull(vn.title, vn.altTitle))
                if (trailing != null) {
                    Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

private fun isValidDate(text: String): Boolean = text.isBlank() || Regex("""\d{4}-\d{2}-\d{2}""").matches(text.trim())

/**
 * Details of one visual novel plus the list editor (status labels, vote, dates, notes). This is also where
 * a VN is logged by hand: whatever is entered is written to the user's VNDB list.
 *
 * When [onChoose] is set the sheet shows a "use this visual novel" button (library linking / cover scraping).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VndbDetailSheet(
    initial: VndbVn,
    account: VndbStore.Account?,
    hideExplicit: Boolean,
    onDismiss: () -> Unit,
    onChanged: () -> Unit = {},
    chooseLabel: String? = null,
    onChoose: ((VndbVn) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var vn by remember(initial.id) { mutableStateOf(initial) }
    var labels by remember { mutableStateOf(VndbApi.DEFAULT_LABELS) }
    var entry by remember(initial.id) { mutableStateOf<VndbListEntry?>(null) }
    var loadedEntry by remember(initial.id) { mutableStateOf(account == null || !account.user.canReadList) }
    var selectedLabels by remember(initial.id) { mutableStateOf(setOf<Int>()) }
    var voteText by remember(initial.id) { mutableStateOf("") }
    var started by remember(initial.id) { mutableStateOf("") }
    var finished by remember(initial.id) { mutableStateOf("") }
    var notes by remember(initial.id) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var showSpoilers by remember { mutableStateOf(false) }

    LaunchedEffect(initial.id) {
        withContext(Dispatchers.IO) {
            runCatching { VndbApi.vnById(initial.id, account?.token) }.getOrNull()
        }?.let { vn = it }
    }
    LaunchedEffect(initial.id, account?.token) {
        if (account == null || !account.user.canReadList) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching {
                Pair(VndbApi.userLabels(account.user.id, account.token), VndbApi.userEntry(account.user.id, account.token, initial.id))
            }
        }
        result.onSuccess { (userLabels, existing) ->
            if (userLabels.isNotEmpty()) labels = userLabels.filter(VndbApi::isSettable)
            entry = existing
            if (existing != null) {
                selectedLabels = existing.labels.filter(VndbApi::isSettable).map { it.id }.toSet()
                voteText = formatVote(existing.vote)
                started = existing.started.orEmpty()
                finished = existing.finished.orEmpty()
                notes = existing.notes.orEmpty()
            }
        }
        loadedEntry = true
    }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun save() {
        val signedIn = account ?: return
        val vote = parseVote(voteText)
        if (voteText.isNotBlank() && vote == null) { toast("Vote must be between 1 and 10"); return }
        if (!isValidDate(started) || !isValidDate(finished)) { toast("Dates must look like 2024-01-31"); return }
        saving = true
        scope.launch {
            val existing = entry
            val previous = existing?.labels?.filter(VndbApi::isSettable)?.map { it.id }.orEmpty().toSet()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    VndbApi.updateListEntry(
                        signedIn.token, vn.id,
                        VndbApi.ListUpdate(
                            labelsAll = selectedLabels.toList().sorted(),
                            labelsAdd = (selectedLabels - previous).toList(),
                            labelsRemove = (previous - selectedLabels).toList(),
                            vote = vote,
                            clearVote = vote == null && existing?.vote != null,
                            started = started.trim().ifEmpty { null },
                            clearStarted = started.isBlank() && existing?.started != null,
                            finished = finished.trim().ifEmpty { null },
                            clearFinished = finished.isBlank() && existing?.finished != null,
                            notes = notes
                        )
                    )
                }
            }
            saving = false
            result.onSuccess { toast("Saved to your VNDB list"); onChanged(); onDismiss() }
                .onFailure { toast(it.message ?: "Could not save") }
        }
    }

    fun remove() {
        val signedIn = account ?: return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { VndbApi.removeListEntry(signedIn.token, vn.id) } }
            saving = false
            result.onSuccess { toast("Removed from your VNDB list"); onChanged(); onDismiss() }
                .onFailure { toast(it.message ?: "Could not remove") }
        }
    }

    // A stable snapshot so nullable members can be smart cast below.
    val v = vn
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                VndbCover(v, Modifier.width(110.dp).height(158.dp), hideExplicit, full = true)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(v.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (v.altTitle != null && v.altTitle != v.title) Text(v.altTitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v.id, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    v.released?.let { Text("Released: $it", style = MaterialTheme.typography.bodySmall) }
                    formatLength(v)?.let { Text("Length: $it", style = MaterialTheme.typography.bodySmall) }
                    formatRating(v.rating)?.let { Text("Rating: $it (${v.voteCount} votes)", style = MaterialTheme.typography.bodySmall) }
                    if (v.developers.isNotEmpty()) Text("By ${v.developers.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                    VndbApi.DEV_STATUS_LABELS[v.devStatus]?.takeIf { v.devStatus != 0 }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    VndbCompatChips(v.id, listOfNotNull(v.title, v.altTitle), showUntested = true)
                }
            }

            if (onChoose != null) {
                Button(onClick = { onChoose(v) }, modifier = Modifier.fillMaxWidth()) { Text(chooseLabel ?: "Use this visual novel") }
            }

            if (v.languages.isNotEmpty() || v.platforms.isNotEmpty()) {
                val languages = v.languages.joinToString(", ") { code -> VndbApi.LANGUAGES.firstOrNull { it.first == code }?.second ?: code }
                val platforms = v.platforms.joinToString(", ") { code -> VndbApi.PLATFORMS.firstOrNull { it.first == code }?.second ?: code }
                if (languages.isNotEmpty()) Text("Languages: $languages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (platforms.isNotEmpty()) Text("Platforms: $platforms", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            val visibleTags = v.tags.filter { showSpoilers || it.spoiler == 0 }.sortedByDescending { it.rating }.take(16)
            if (visibleTags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    visibleTags.forEach { tag ->
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(tag.name, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                TextButton(onClick = { showSpoilers = !showSpoilers }) { Text(if (showSpoilers) "Hide spoiler tags" else "Show spoiler tags") }
            }

            v.description?.let {
                Text(VndbApi.plainDescription(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider()
            Text("Your VNDB list", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            if (account == null) {
                Text("Log in on the VNDB tab with an API token to add this visual novel to your list.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (!account.user.canWriteList) {
                Text("This token can't change your list. Create a token with the \"Access to your list\" permissions that allow editing.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            } else if (!loadedEntry) {
                CircularProgressIndicator(Modifier.size(24.dp))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    labels.forEach { label ->
                        FilterChip(
                            selected = label.id in selectedLabels,
                            onClick = { selectedLabels = if (label.id in selectedLabels) selectedLabels - label.id else selectedLabels + label.id },
                            label = { Text(label.label) }
                        )
                    }
                }
                OutlinedTextField(
                    voteText, { voteText = it }, label = { Text("Vote (1 - 10, e.g. 8.5)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(started, { started = it }, label = { Text("Started") }, placeholder = { Text("YYYY-MM-DD") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { started = today() }) { Text("Today") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(finished, { finished = it }, label = { Text("Finished") }, placeholder = { Text("YYYY-MM-DD") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { finished = today() }) { Text("Today") }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { save() }, enabled = !saving, modifier = Modifier.weight(1f)) { Text(if (entry == null) "Add to list" else "Save changes") }
                    if (entry != null) {
                        OutlinedButton(onClick = { remove() }, enabled = !saving) { Text("Remove") }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The filter sheet: everything vndb.org's visual novel search offers that the API can filter on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VndbFilterSheet(current: VndbFilters, onApply: (VndbFilters) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(current) }
    val scope = rememberCoroutineScope()
    var tagQuery by remember { mutableStateOf("") }
    var tagResults by remember { mutableStateOf<List<VndbTag>>(emptyList()) }
    var excludeMode by remember { mutableStateOf(false) }
    var tagBusy by remember { mutableStateOf(false) }

    // Suggestions appear while typing (like vndb.org's tag box): wait for a short pause, then look up.
    LaunchedEffect(tagQuery) {
        val q = tagQuery.trim()
        if (q.length < 2) { tagResults = emptyList(); tagBusy = false; return@LaunchedEffect }
        delay(300)
        tagBusy = true
        tagResults = withContext(Dispatchers.IO) { runCatching { VndbApi.searchTags(q) }.getOrDefault(emptyList()) }
        tagBusy = false
    }

    fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Filters", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

            SectionLabel("Sort by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.SORT_OPTIONS.forEach { (label, value) ->
                    FilterChip(selected = draft.sort == value, onClick = {
                        draft = draft.copy(sort = value, descending = value != "title")
                    }, label = { Text(label) })
                }
            }
            if (draft.sort.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Descending", Modifier.weight(1f))
                    Switch(draft.descending, { draft = draft.copy(descending = it) })
                }
            }

            SectionLabel("Language (available in)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.LANGUAGES.forEach { (code, label) ->
                    FilterChip(selected = code in draft.languages, onClick = { draft = draft.copy(languages = draft.languages.toggle(code)) }, label = { Text(label) })
                }
            }
            SectionLabel("Original language")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.LANGUAGES.forEach { (code, label) ->
                    FilterChip(selected = code in draft.originalLanguages, onClick = { draft = draft.copy(originalLanguages = draft.originalLanguages.toggle(code)) }, label = { Text(label) })
                }
            }
            SectionLabel("Platform")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.PLATFORMS.forEach { (code, label) ->
                    FilterChip(selected = code in draft.platforms, onClick = { draft = draft.copy(platforms = draft.platforms.toggle(code)) }, label = { Text(label) })
                }
            }
            SectionLabel("Length")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.LENGTH_LABELS.forEach { (value, label) ->
                    FilterChip(selected = value in draft.lengths, onClick = { draft = draft.copy(lengths = draft.lengths.toggle(value)) }, label = { Text(label) })
                }
            }
            SectionLabel("Development status")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VndbApi.DEV_STATUS_LABELS.forEach { (value, label) ->
                    FilterChip(selected = value in draft.devStatuses, onClick = { draft = draft.copy(devStatuses = draft.devStatuses.toggle(value)) }, label = { Text(label) })
                }
            }

            SectionLabel("Release date (YYYY, YYYY-MM or YYYY-MM-DD)")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(draft.releasedFrom, { draft = draft.copy(releasedFrom = it) }, label = { Text("From") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(draft.releasedTo, { draft = draft.copy(releasedTo = it) }, label = { Text("To") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    draft.minRating?.toString().orEmpty(), { draft = draft.copy(minRating = it.toIntOrNull()?.coerceIn(1, 10)) },
                    label = { Text("Min rating (1-10)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    draft.minVotes?.toString().orEmpty(), { draft = draft.copy(minVotes = it.toIntOrNull()) },
                    label = { Text("Min votes") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
            }

            SectionLabel("Tags")
            if (draft.tags.isNotEmpty() || draft.excludedTags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    draft.tags.forEach { tag ->
                        FilterChip(selected = true, onClick = { draft = draft.copy(tags = draft.tags - tag) }, label = { Text("+ ${tag.name}  ✕") })
                    }
                    draft.excludedTags.forEach { tag ->
                        FilterChip(selected = true, onClick = { draft = draft.copy(excludedTags = draft.excludedTags - tag) }, label = { Text("− ${tag.name}  ✕") })
                    }
                }
            }
            OutlinedTextField(
                tagQuery, { tagQuery = it }, label = { Text("Search tags") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = { if (tagBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Exclude instead of include", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(excludeMode, { excludeMode = it })
            }
            if (tagResults.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tagResults.forEach { tag ->
                        FilterChip(selected = false, onClick = {
                            draft = if (excludeMode) draft.copy(excludedTags = (draft.excludedTags + tag).distinctBy { it.id }, tags = draft.tags.filter { it.id != tag.id })
                            else draft.copy(tags = (draft.tags + tag).distinctBy { it.id }, excludedTags = draft.excludedTags.filter { it.id != tag.id })
                        }, label = { Text(tag.name) })
                    }
                }
            }

            SectionLabel("Must have")
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Screenshots", Modifier.weight(1f)); Switch(draft.hasScreenshot, { draft = draft.copy(hasScreenshot = it) }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Reviews", Modifier.weight(1f)); Switch(draft.hasReview, { draft = draft.copy(hasReview = it) }) }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Anime adaptation", Modifier.weight(1f)); Switch(draft.hasAnime, { draft = draft.copy(hasAnime = it) }) }

            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { draft = VndbFilters(query = draft.query) }, modifier = Modifier.weight(1f)) { Text("Reset") }
                Button(onClick = { onApply(draft) }, modifier = Modifier.weight(1f)) { Text("Apply") }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
}
