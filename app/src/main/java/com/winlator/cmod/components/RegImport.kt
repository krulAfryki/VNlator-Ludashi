package com.winlator.cmod.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.winlator.cmod.container.Container
import com.winlator.cmod.core.ContainerSessionGate
import com.winlator.cmod.core.RegFileImport
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Advanced tab row: merge a Windows .reg file into this container's registry (games that need install keys
 * such as `HKLM\SOFTWARE\Company\Game`). Edits system.reg/user.reg directly (see [RegFileImport]), so it is only
 * possible while no Wine session of the container runs; the previous files stay as `*.vnreg.bak`.
 */
@Composable fun RegImportEntry(container: Container?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<ByteArray?>(null) }
    var name by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (e: Exception) { null }
            }
            if (bytes == null || bytes.isEmpty()) { message = "Could not read the file."; return@launch }
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: ".reg file"
            picked = bytes
        }
    }

    fun import(view32: Boolean) {
        val c = container ?: return
        val data = picked ?: return
        picked = null
        if (!ContainerSessionGate.edit(c.id)) { message = "Close this container's Wine session first."; return }
        busy = true
        scope.launch {
            try {
                val wine = File(c.rootDir, ".wine")
                val r = withContext(Dispatchers.IO) {
                    RegFileImport.importInto(data, view32, File(wine, "system.reg"), File(wine, "user.reg"))
                }
                message = "Imported $name: $r"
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
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Import $name") },
            text = { Text("Merge this registry file into the container.\n\n" +
                "32-bit game (most visual novels): HKLM\\SOFTWARE keys go to the 32-bit view (Wow6432Node), " +
                "which is what a 32-bit game reads. Files that already name Wow6432Node are used as they are.\n\n" +
                "64-bit game: keys are written as they are.\n\n" +
                "The previous registry files are kept as system.reg.vnreg.bak / user.reg.vnreg.bak.") },
            confirmButton = { TextButton(onClick = { import(true) }) { Text("32-bit game") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { import(false) }) { Text("64-bit game") }
                    TextButton(onClick = { picked = null }) { Text("Cancel") }
                }
            }
        )
    }
    message?.let { m ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(".reg import") },
            text = { Text(m) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }
        )
    }
}
