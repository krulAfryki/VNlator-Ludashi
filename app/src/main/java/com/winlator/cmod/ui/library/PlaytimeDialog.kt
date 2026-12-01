package com.winlator.cmod.ui.library

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.theme.ThemedDialog
import com.winlator.cmod.ui.theme.ThemedDialogScrollBody
import com.winlator.cmod.ui.theme.ThemedDialogTitle
import java.text.DateFormat
import java.util.Date

/**
 * Per-game playtime. The game screen adds up the time the game is in the foreground (see XServerDisplayActivity);
 * this is where the total, the launch count and the last launch can be read and corrected by hand
 * (for example after playing on another device).
 */
object PlaytimeStore {
    private const val PREFS = "playtime_stats"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun playtimeMillis(context: Context, name: String): Long = prefs(context).getLong(name + "_playtime", 0L)
    fun playCount(context: Context, name: String): Int = prefs(context).getInt(name + "_play_count", 0)

    fun setPlaytimeMillis(context: Context, name: String, millis: Long) {
        prefs(context).edit().putLong(name + "_playtime", millis.coerceAtLeast(0L)).apply()
    }

    fun setPlayCount(context: Context, name: String, count: Int) {
        prefs(context).edit().putInt(name + "_play_count", count.coerceAtLeast(0)).apply()
    }

    fun reset(context: Context, name: String) {
        prefs(context).edit().remove(name + "_playtime").remove(name + "_play_count").apply()
    }

    fun format(millis: Long): String {
        val totalMinutes = millis / 60_000L
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            millis <= 0L -> "Not played yet"
            hours > 0 -> "${hours}h ${minutes}m"
            totalMinutes > 0 -> "${minutes}m"
            else -> "< 1m"
        }
    }
}

object PlaytimeDialog {
    @JvmStatic
    fun show(fragment: Fragment, shortcut: Shortcut) {
        ComposeOverlay.show(fragment.requireActivity(), "playtime_dialog") { dismiss -> PlaytimePanel(shortcut, dismiss) }
    }
}

@Composable
private fun PlaytimePanel(shortcut: Shortcut, dismiss: () -> Unit) {
    val context = LocalContext.current
    var total by remember { mutableStateOf(PlaytimeStore.playtimeMillis(context, shortcut.name)) }
    var plays by remember { mutableStateOf(PlaytimeStore.playCount(context, shortcut.name)) }
    var hours by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    val lastRun = remember(shortcut.file.path) {
        runCatching { Shortcut(shortcut.container, shortcut.file).getExtra("lastRunAt", "0").toLongOrNull() ?: 0L }.getOrDefault(0L)
    }

    fun entered(): Long? {
        val h = hours.trim().ifEmpty { "0" }.toLongOrNull()
        val m = minutes.trim().ifEmpty { "0" }.toLongOrNull()
        if (h == null || m == null || h < 0 || m < 0 || (h == 0L && m == 0L && hours.isBlank() && minutes.isBlank())) {
            Toast.makeText(context, "Enter hours and/or minutes", Toast.LENGTH_SHORT).show()
            return null
        }
        return (h * 60 + m) * 60_000L
    }

    ThemedDialog(onDismissRequest = dismiss) {
        ThemedDialogTitle("Playtime")
        ThemedDialogScrollBody(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(shortcut.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(PlaytimeStore.format(total), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Text("Launched $plays time${if (plays == 1) "" else "s"}", style = MaterialTheme.typography.bodyMedium)
            if (plays > 0 && total > 0) {
                Text("Average ${PlaytimeStore.format(total / plays)} per launch", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (lastRun > 0L) {
                Text(
                    "Last played ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastRun))}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "Time counts while the game is in the foreground and is saved every minute and when you leave the game.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val vndbId = remember(shortcut.file.path) { com.winlator.cmod.vndb.VndbLinks.linkedId(shortcut) }
            if (vndbId != null) {
                Text("VNDB play time", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                Text(
                    "Linked to ${com.winlator.cmod.vndb.VndbLinks.linkedTitle(shortcut) ?: vndbId}. Copy your tracked time, then enter it on VNDB's play time form " +
                        "(hours, minutes, vote type, reading speed).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                        val h = total / 3_600_000L
                        val m = (total / 60_000L) % 60
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("playtime", "$h hours $m minutes"))
                        Toast.makeText(context, "Copied: $h hours $m minutes", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy time") }
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://vndb.org/$vndbId")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("Open on VNDB") }
                }
            }
            Text("Adjust manually", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hours, { hours = it.filter(Char::isDigit).take(5) }, label = { Text("Hours") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(4) }, label = { Text("Minutes") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                    entered()?.let { delta ->
                        total += delta
                        PlaytimeStore.setPlaytimeMillis(context, shortcut.name, total)
                        hours = ""; minutes = ""
                    }
                }) { Text("Add") }
                OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                    entered()?.let { value ->
                        total = value
                        PlaytimeStore.setPlaytimeMillis(context, shortcut.name, total)
                        hours = ""; minutes = ""
                    }
                }) { Text("Set total") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                    plays += 1; PlaytimeStore.setPlayCount(context, shortcut.name, plays)
                }) { Text("+1 launch") }
                OutlinedButton(modifier = Modifier.weight(1f), onClick = {
                    if (confirmReset) {
                        PlaytimeStore.reset(context, shortcut.name)
                        total = 0L; plays = 0; confirmReset = false
                    } else confirmReset = true
                }) { Text(if (confirmReset) "Tap to confirm" else "Reset") }
            }
        }
        Spacer(Modifier.heightIn(min = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = dismiss) { Text("Done") }
        }
    }
}
