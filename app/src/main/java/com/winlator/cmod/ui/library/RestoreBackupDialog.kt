package com.winlator.cmod.ui.library

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GameSaveManager
import com.winlator.cmod.ui.uiStr
import java.io.File
import java.text.DateFormat
import java.util.Date
import com.winlator.cmod.ui.theme.ThemedAlertDialog
import com.winlator.cmod.ui.theme.DialogCancelButton

/** Lists every backup of the game, newest first; the tapped one is restored. */
@Composable
fun RestoreBackupDialog(shortcut: Shortcut, onDismiss: () -> Unit, onRestore: (File) -> Unit) {
    val context = LocalContext.current
    val backups = remember(shortcut) { GameSaveManager.listBackups(shortcut) }
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    ThemedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(R.string.vn_restore_choose)) },
        text = {
            Column {
                Text(uiStr(R.string.vn_restore_note), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 320.dp)) {
                    items(backups) { backup ->
                        val kind = when {
                            GameSaveManager.isSafetyCopy(backup) -> R.string.vn_backup_before_restore
                            GameSaveManager.isAutomatic(backup) -> R.string.vn_backup_automatic
                            else -> R.string.vn_backup_manual
                        }
                        Column(Modifier.fillMaxWidth().clickable { onRestore(backup) }.padding(vertical = 10.dp)) {
                            Text(dates.format(Date(backup.lastModified())), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                uiStr(kind) + " • " + Formatter.formatShortFileSize(context, backup.length()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { DialogCancelButton(onClick = onDismiss) { Text(uiStr(android.R.string.cancel)) } }
    )
}
