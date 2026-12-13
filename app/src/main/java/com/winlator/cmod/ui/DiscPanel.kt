package com.winlator.cmod.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.VirtualDiscs
import com.winlator.cmod.ui.theme.WinZShapes

/** Sidebar panel: add disc images, insert / swap / eject them in the container's virtual CD drive. */
@Composable
internal fun DiscPanel(state: ModernSidebarController) {
    val activity = state.activity
    val container = activity.container
    val revision = VirtualDiscs.revision
    val discs = remember(revision) { VirtualDiscs.list(activity) }
    val inserted = remember(revision) { container?.let { VirtualDiscs.inserted(it) } ?: "" }
    var message by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) VirtualDiscs.import(activity, uri) { disc ->
            // A freshly added disc goes straight into an empty drive.
            if (disc != null && container != null && VirtualDiscs.inserted(container).isEmpty())
                activity.runOnUiThread { message = VirtualDiscs.insert(activity, container, disc.id, activity.winHandler) }
        }
    }

    Text(stringResource(R.string.ui_disc_drive), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    if (container == null) {
        Text("No container is running.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val letter = VirtualDiscs.driveLetter(container).uppercaseChar()
    val current = discs.firstOrNull { it.id == inserted }
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$letter:  " + (current?.let { it.label.ifEmpty { it.name } } ?: "empty"),
                style = MaterialTheme.typography.titleMedium)
            Text("Disc images (.iso, .bin, .img, .mdf) are unpacked once into the app; the game sees them as a CD in " +
                "drive $letter:. Swap discs here when an installer asks for the next one.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = VirtualDiscs.progress < 0) { Text("Add disc image…") }
                OutlinedButton(onClick = { message = VirtualDiscs.insert(activity, container, null, activity.winHandler) },
                    enabled = inserted.isNotEmpty()) { Text("Eject") }
            }
        }
    }
    if (VirtualDiscs.progress >= 0) {
        LinearProgressIndicator(progress = { VirtualDiscs.progress }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { VirtualDiscs.cancelImport() }) { Text("Cancel") }
    }
    VirtualDiscs.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

    for (disc in discs) {
        Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(disc.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${disc.label.ifEmpty { "no label" }} · ${disc.bytes / (1024 * 1024)} MB",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (disc.id == inserted) Text("In drive", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp))
                else TextButton(onClick = { message = VirtualDiscs.insert(activity, container, disc.id, activity.winHandler) }) { Text("Insert") }
                TextButton(onClick = { VirtualDiscs.delete(activity, container, disc, activity.winHandler) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
