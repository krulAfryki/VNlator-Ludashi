package com.winlator.cmod.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.ContainerSessionGate
import com.winlator.cmod.core.RegFileImport
import com.winlator.cmod.core.RegPathFix
import com.winlator.cmod.ui.library.GameStatsLoader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.winlator.cmod.ui.theme.ThemedAlertDialog
import com.winlator.cmod.ui.theme.DialogCancelButton
import com.winlator.cmod.ui.theme.DialogConfirmButton

/** Folder on disk of a drive letter in this container, null when it has no such drive. */
private fun driveRoot(container: Container, letter: String): File? {
    if (letter == "c") return File(container.rootDir, ".wine/drive_c")
    for (drive in container.drivesIterator()) if (drive[0].equals(letter, true)) return File(drive[1])
    return null
}

/** The shortcut's game folder as the Windows path the game sees, or null when it is not on a drive letter. */
private fun regGame(shortcut: Shortcut): RegPathFix.Game? {
    val exe = GameStatsLoader.resolveExeFile(shortcut) ?: return null
    val dir = GameStatsLoader.gameFolder(shortcut) ?: return null
    val raw = shortcut.path.trim().trim('"').replace('\\', '/').replace(Regex("/{2,}"), "/")
    // Games added with the file manager are started by their Android path; the registry needs the Windows one.
    val path = if (raw.startsWith("/")) GameStatsLoader.windowsPath(shortcut.container, exe) ?: return null else raw
    if (path.length < 3 || path[1] != ':') return null
    // Same number of levels up as from the exe to its game folder (gameFolder skips bin/x64/...).
    var win = path
    var file: File? = exe
    while (file != null && file != dir) { file = file.parentFile; win = win.substringBeforeLast('/', "") }
    return if (file == null || win.length < 3) null else RegPathFix.Game(win, dir)
}

/**
 * Advanced tab row: merge a Windows .reg file into this container's registry (games that need install keys
 * such as `HKLM\SOFTWARE\Company\Game`). Edits system.reg/user.reg directly (see [RegFileImport]), so it is only
 * possible while no Wine session of the container runs; the previous files stay as `*.vnreg.bak`.
 * Paths of the game's folder on the PC the file came from can be moved to the folder here ([RegPathFix]); the game is
 * [shortcut], or whichever shortcut of the container the paths fit.
 */
@Composable fun RegImportEntry(container: Container?, shortcut: Shortcut? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<ByteArray?>(null) }
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf(RegPathFix.Plan()) }
    var movePaths by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (e: Exception) { null }
            }
            if (bytes == null || bytes.isEmpty()) { message = "Could not read the file."; return@launch }
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: ".reg file"
            plan = withContext(Dispatchers.IO) {
                try {
                    val c = container
                    if (c == null) RegPathFix.Plan() else {
                        val shortcuts = if (shortcut != null) listOf(shortcut)
                            else ContainerManager(context).loadShortcuts().filter { it.container.id == c.id }
                        RegPathFix.plan(RegFileImport.stringValues(bytes), shortcuts.mapNotNull { regGame(it) }) { driveRoot(c, it) }
                    }
                } catch (e: Exception) { RegPathFix.Plan() }
            }
            movePaths = true
            picked = bytes
        }
    }

    fun import(view32: Boolean) {
        val c = container ?: return
        val data = picked ?: return
        val moves = if (movePaths) plan else RegPathFix.Plan()
        picked = null
        if (!ContainerSessionGate.edit(c.id)) { message = "Close this container's Wine session first."; return }
        busy = true
        scope.launch {
            try {
                val wine = File(c.rootDir, ".wine")
                val r = withContext(Dispatchers.IO) {
                    RegFileImport.importInto(data, view32, File(wine, "system.reg"), File(wine, "user.reg")) { moves.apply(it) }
                }
                message = "Imported $name: $r" + if (moves.isEmpty) "" else "\nGame folder changed in ${moves.values} values."
            } catch (e: Exception) {
                message = "Import failed: ${e.message}"
            } finally { ContainerSessionGate.edited(c.id); busy = false }
        }
    }

    TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = container != null && !busy,
        modifier = Modifier.fillMaxWidth()) {
        Text("Import .reg file", Modifier.weight(1f))
        Text(if (container == null) "Save first" else if (busy) "Importing…" else "Choose")
    }

    if (picked != null) {
        ThemedAlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Import $name") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!plan.isEmpty) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = movePaths, onCheckedChange = { movePaths = it })
                        Text("Use this game's folder (${plan.values} values)")
                    }
                    Text(plan.moves.entries.joinToString("\n") { "${it.key} → ${it.value}" } +
                        "\nOther paths are not changed.\n")
                }
                Text("Merge this registry file into the container.\n\n" +
                "32-bit game (most visual novels): HKLM\\SOFTWARE keys go to the 32-bit view (Wow6432Node), " +
                "which is what a 32-bit game reads. Files that already name Wow6432Node are used as they are.\n\n" +
                "64-bit game: keys are written as they are.\n\n" +
                "The previous registry files are kept as system.reg.vnreg.bak / user.reg.vnreg.bak.")
            } },
            confirmButton = { DialogConfirmButton(onClick = { import(true) }) { Text("32-bit game") } },
            dismissButton = {
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    DialogCancelButton(onClick = { import(false) }) { Text("64-bit game") }
                    DialogCancelButton(onClick = { picked = null }) { Text("Cancel") }
                }
            }
        )
    }
    message?.let { m ->
        ThemedAlertDialog(
            onDismissRequest = { message = null },
            title = { Text(".reg import") },
            text = { Text(m) },
            confirmButton = { DialogConfirmButton(onClick = { message = null }) { Text("OK") } }
        )
    }
}
