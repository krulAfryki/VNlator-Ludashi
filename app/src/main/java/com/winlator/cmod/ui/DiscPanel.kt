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

/** Sidebar panel: add disc images and mount each in its own CD drive (E:, F:, ...) of the running container. */
@Composable
internal fun DiscPanel(state: ModernSidebarController) {
    val activity = state.activity
    val container = activity.container
    val revision = VirtualDiscs.revision
    val discs = remember(revision) { VirtualDiscs.list(activity) }
    val mounted = remember(revision) { container?.let { VirtualDiscs.mounted(it) } ?: emptyMap() }
    var message by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) VirtualDiscs.import(activity, uri) { disc ->
            // The first disc is mounted right away; later ones wait to be swapped in ("Put in E:") or mounted.
            if (disc != null && container != null && VirtualDiscs.mounted(container).isEmpty())
                activity.runOnUiThread { message = VirtualDiscs.mount(activity, container, disc.id, activity.winHandler) }
        }
    }

    Text(stringResource(R.string.ui_disc_drive), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    if (container == null) {
        Text("No container is running.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (mounted.isEmpty()) "No disc mounted"
                else mounted.entries.joinToString("   ") { (letter, id) ->
                    "${letter.uppercaseChar()}: " + (discs.firstOrNull { it.id == id }?.let { it.label.ifEmpty { it.name } } ?: "?")
                }, style = MaterialTheme.typography.titleMedium)
            Text("Disc images (.iso, .bin, .img, .mdf) are unpacked once into the app. If the game plays CD music, pick the .cue, .ccd or .mds file instead. Mount disc 1, start the installer, " +
                "and when it asks for the next disc tap \"Put in E:\" on that disc, then OK in the installer. " +
                "\"New drive\" mounts a disc as an extra drive instead (F:, G:, ...). Unmounting takes effect when the game restarts.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = VirtualDiscs.progress < 0) { Text("Add disc image…") }
        }
    }
    if (VirtualDiscs.progress >= 0) {
        LinearProgressIndicator(progress = { VirtualDiscs.progress }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = { VirtualDiscs.cancelImport() }) { Text("Cancel") }
    }
    VirtualDiscs.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

    for (disc in discs) {
        val letter = mounted.entries.firstOrNull { it.value == disc.id }?.key
        Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text((letter?.let { "${it.uppercaseChar()}:  " } ?: "") + disc.name,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${disc.label.ifEmpty { "no label" }} · ${disc.bytes / (1024 * 1024)} MB",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (letter != null) TextButton(onClick = { message = VirtualDiscs.unmount(container, disc.id, true) }) { Text("Unmount") }
                else {
                    // Swap into an existing drive: for installers that ask for the next disc in the same drive.
                    for (drive in mounted.keys) TextButton(onClick = {
                        message = VirtualDiscs.swap(activity, container, drive, disc.id, activity.winHandler != null)
                    }) { Text("Put in ${drive.uppercaseChar()}:") }
                    TextButton(onClick = { message = VirtualDiscs.mount(activity, container, disc.id, activity.winHandler) }) {
                        Text(if (mounted.isEmpty()) "Mount" else "New drive")
                    }
                    TextButton(onClick = { VirtualDiscs.delete(activity, container, disc) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
