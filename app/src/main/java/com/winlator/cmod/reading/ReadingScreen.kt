package com.winlator.cmod.reading

import android.graphics.Bitmap
import android.os.Environment
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.ui.library.LibraryImageCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import com.winlator.cmod.ui.theme.ThemedAlertDialog
import com.winlator.cmod.ui.theme.DialogCancelButton
import com.winlator.cmod.ui.theme.DialogConfirmButton

/** The "Reading" tab: daily goal ring, totals, streaks, a 7 day chart and a ranking of the most read games. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingTab() {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<ReadingStats.Snapshot?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var editGoal by remember { mutableStateOf(false) }

    // Games keep counting while you are inside them, so reload whenever this screen comes back.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(tick) { snapshot = withContext(Dispatchers.IO) { ReadingStats.snapshot(context) } }

    // Artwork for the ranking, found through the library's shortcuts (the stats are keyed by shortcut name).
    val artwork by produceState<Map<String, String>>(emptyMap()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val root = Environment.getExternalStorageDirectory()
                ContainerManager(context.applicationContext).loadShortcuts().filterNotNull().mapNotNull { shortcut ->
                    val base = FileUtils.getBasename(shortcut.file.path)
                    val path = listOf(File(root, "Winlator/icons/$base.user.png"), File(root, "Winlator/covers/$base.png"))
                        .firstOrNull { it.isFile }?.path
                    path?.let { shortcut.name to it }
                }.toMap()
            }.getOrDefault(emptyMap())
        }
    }

    val data = snapshot
    if (data == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item("goal") { GoalCard(data, onEdit = { editGoal = true }) }

        item("tiles") {
            val tiles = listOf(
                "Total reading" to ReadingStats.format(data.totalMillis),
                "This week" to ReadingStats.format(data.weekMillis),
                "This month" to ReadingStats.format(data.monthMillis),
                "Daily average (30d)" to ReadingStats.format(data.averageMillisPerDay),
                "Current streak" to "${data.currentStreak} day${if (data.currentStreak == 1) "" else "s"}",
                "Best streak" to "${data.bestStreak} day${if (data.bestStreak == 1) "" else "s"}",
                "Days read (30d)" to "${data.daysReadLast30} / 30",
                "Games read" to "${data.gamesRead}  ·  ${data.totalLaunches} launches"
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                data.longestDay?.let { (date, ms) ->
                    Text(
                        "Longest day: ${ReadingStats.format(ms)} on $date",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item("chart") {
            SectionCard("Last 7 days") { WeekChart(data.last7, data.goalMillis) }
        }

        item("rank-title") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ranking", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All time", "Last 30 days", "Last 7 days").forEachIndexed { index, label ->
                        FilterChip(selected = period == index, onClick = { period = index }, label = { Text(label) })
                    }
                }
                if (period != 0) {
                    Text(
                        "Per-day tracking started with this version, so shorter periods only count time read since then.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        val ranking = when (period) { 1 -> data.rank30; 2 -> data.rank7; else -> data.rankAllTime }
        if (ranking.isEmpty()) {
            item("rank-empty") { Text("Nothing read in this period yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            val top = ranking.first().millis.coerceAtLeast(1L)
            val sum = ranking.sumOf { it.millis }.coerceAtLeast(1L)
            items(ranking.take(25), key = { "rank-$period-${it.name}" }) { entry ->
                val position = ranking.indexOf(entry) + 1
                RankRow(position, entry, top, sum, artwork[entry.name])
            }
        }
    }

    if (editGoal) {
        GoalDialog(
            currentMinutes = ReadingStats.goalMinutes(context),
            onDismiss = { editGoal = false },
            onSave = { minutes -> ReadingStats.setGoalMinutes(context, minutes); editGoal = false; tick++ }
        )
    }
}

@Composable
private fun GoalCard(data: ReadingStats.Snapshot, onEdit: () -> Unit) {
    val remaining = (data.goalMillis - data.todayMillis).coerceAtLeast(0L)
    val reached = data.todayMillis >= data.goalMillis
    SectionCard("Daily reading goal") {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GoalRing(
                progress = if (data.goalMillis > 0) data.todayMillis.toFloat() / data.goalMillis else 0f,
                top = if (reached) "Done" else ReadingStats.format(remaining),
                bottom = if (reached) "+${ReadingStats.format(data.todayMillis - data.goalMillis)} extra" else "left today",
                modifier = Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(1f)
            )
            Text(
                "${ReadingStats.format(data.todayMillis)} read of ${ReadingStats.format(data.goalMillis)}",
                style = MaterialTheme.typography.bodyLarge
            )
            if (data.currentStreak > 0) {
                Text(
                    "${data.currentStreak}-day streak",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary
                )
            }
            OutlinedButton(onClick = onEdit) { Text("Change goal") }
        }
    }
}

@Composable
private fun GoalRing(progress: Float, top: String, bottom: String, modifier: Modifier) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(900), label = "goalProgress")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val color = MaterialTheme.colorScheme.primary
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.09f
            val arc = Size(size.width - stroke, size.height - stroke)
            val origin = Offset(stroke / 2, stroke / 2)
            drawArc(track, 0f, 360f, false, origin, arc, style = Stroke(stroke))
            if (animated > 0f) drawArc(color, -90f, 360f * animated, false, origin, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(top, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(bottom, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WeekChart(days: List<Pair<LocalDate, Long>>, goalMillis: Long) {
    val maxValue = maxOf(goalMillis, days.maxOfOrNull { it.second } ?: 0L, 1L).toFloat()
    val primary = MaterialTheme.colorScheme.primary
    val dim = primary.copy(alpha = 0.40f)
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            val slot = size.width / days.size
            val barWidth = slot * 0.56f
            days.forEachIndexed { index, (_, ms) ->
                val h = (ms / maxValue) * size.height
                val x = index * slot + (slot - barWidth) / 2
                if (h > 0f) drawRoundRect(
                    color = if (ms >= goalMillis) primary else dim,
                    topLeft = Offset(x, size.height - h), size = Size(barWidth, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 4)
                )
            }
            val y = size.height - (goalMillis / maxValue) * size.height
            drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (date, ms) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (ms > 0) ReadingStats.format(ms) else "–", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        Text("Dashed line = daily goal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RankRow(position: Int, entry: ReadingStats.RankEntry, top: Long, sum: Long, artworkPath: String?) {
    val thumb by produceState<Bitmap?>(null, artworkPath) {
        value = artworkPath?.let { path -> withContext(Dispatchers.IO) { LibraryImageCache.loadThumbnail(path) } }
    }
    Surface(
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "#$position", modifier = Modifier.widthIn(min = 34.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = if (position <= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val art = thumb
            if (art != null) {
                Image(art.asImageBitmap(), entry.name, Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))) {
                    Box(Modifier.fillMaxWidth(entry.millis.toFloat() / top).height(6.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
                }
                Text(
                    "${ReadingStats.format(entry.millis)}  ·  ${(entry.millis * 100 / sum)}% of all reading" +
                        if (entry.launches > 0) "  ·  ${entry.launches} launches" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Surface(
        modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalDialog(currentMinutes: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var text by remember { mutableStateOf(currentMinutes.toString()) }
    val minutes = text.toIntOrNull()
    ThemedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Daily reading goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(4) }, label = { Text("Minutes per day") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 45, 60, 90, 120, 180).forEach { preset ->
                        FilterChip(selected = minutes == preset, onClick = { text = preset.toString() }, label = { Text(if (preset >= 60 && preset % 60 == 0) "${preset / 60}h" else "${preset}m") })
                    }
                }
            }
        },
        confirmButton = { DialogConfirmButton(enabled = minutes != null && minutes > 0, onClick = { onSave(minutes ?: ReadingStats.DEFAULT_GOAL_MINUTES) }) { Text("Save") } },
        dismissButton = { DialogCancelButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
