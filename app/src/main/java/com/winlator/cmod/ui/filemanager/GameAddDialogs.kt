package com.winlator.cmod.ui.filemanager

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.core.GameArchiveImport
import com.winlator.cmod.core.unpack.SevenZip
import com.winlator.cmod.core.GameScanner
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.theme.ThemedDialogTitle
import com.winlator.cmod.ui.theme.controlAccentColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private class GameChoice(val game: GameScanner.Game) {
    var checked by mutableStateOf(true)
    var name by mutableStateOf(game.name)
    var exe by mutableStateOf(game.candidates.first())
}

/** The games found in a folder, each with an editable name and a changeable executable. */
internal fun showGameChecklist(
    activity: AppCompatActivity, games: List<GameScanner.Game>, known: Int, containers: List<Container>,
    onAdd: (List<GameAddFlows.Selection>, Container) -> Unit
) {
    val choices = games.map(::GameChoice)
    val container = mutableStateOf(containers.first())
    ThemedAlertHost.custom(activity, dismissOnOutsideTap = false) { dismiss ->
        ThemedDialogTitle(stringResource(R.string.vnlib_found_games, games.size))
        if (known > 0) Text(
            stringResource(R.string.vnlib_already_in_library, known),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Picker(
            label = stringResource(R.string.vnlib_container, container.value.name),
            options = containers.map { it.name }
        ) { container.value = containers[it] }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(choices) { choice -> GameRow(choice) }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
            val selected = choices.count { it.checked }
            Button(
                enabled = selected > 0,
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary),
                onClick = {
                    dismiss()
                    onAdd(choices.filter { it.checked }.map {
                        GameAddFlows.Selection(it.exe, it.name.ifBlank { it.game.name })
                    }, container.value)
                }
            ) { Text(stringResource(R.string.vnlib_add_count, selected)) }
        }
    }
}

@Composable
private fun GameRow(choice: GameChoice) {
    fun relative(file: File) = file.path.removePrefix(choice.game.folder.path).trimStart('/')
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Checkbox(choice.checked, { choice.checked = it }, colors = CheckboxDefaults.colors(checkedColor = controlAccentColor()))
        Column(Modifier.weight(1f)) {
            OutlinedTextField(choice.name, { choice.name = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Picker(relative(choice.exe), choice.game.candidates.take(30).map(::relative)) { choice.exe = choice.game.candidates[it] }
            choice.game.engine?.let {
                Text(
                    stringResource(R.string.vnlib_engine, it.name),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// A button showing the current value that opens the other values.
@Composable
private fun Picker(label: String, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = options.size > 1) {
            Text(label, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
        DropdownMenu(open, { open = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { open = false; onPick(index) })
            }
        }
    }
}

internal fun sevenZip(context: Context): ((Array<String>) -> ProcessBuilder)? =
    if (SevenZip.isAvailable(context)) { arguments -> SevenZip.newProcess(context, *arguments) } else null

internal fun archiveError(context: Context, error: Exception): String {
    val problem = (error as? GameArchiveImport.ArchiveProblem)?.problem
    return context.getString(
        when (problem) {
            GameArchiveImport.Problem.UNSAFE_PATH -> R.string.vnlib_archive_unsafe
            GameArchiveImport.Problem.NO_SPACE -> R.string.vnlib_archive_no_space
            GameArchiveImport.Problem.ENCRYPTED -> R.string.vnlib_archive_encrypted
            GameArchiveImport.Problem.UNSUPPORTED -> R.string.vnlib_archive_unsupported
            GameArchiveImport.Problem.EMPTY -> R.string.vnlib_archive_empty
            GameArchiveImport.Problem.MISSING_PART -> R.string.vnlib_archive_missing_part
            GameArchiveImport.Problem.DAMAGED -> R.string.vnlib_archive_damaged
            GameArchiveImport.Problem.CANCELLED -> R.string.ui_cancelled
            else -> R.string.vnlib_archive_failed
        },
        (error as? GameArchiveImport.ArchiveProblem)?.detail?.takeIf { it.isNotEmpty() } ?: error.message.orEmpty()
    )
}

/** Choice of the file name code page, with the first names as they would be written. */
@OptIn(ExperimentalLayoutApi::class)
internal fun showArchiveDialog(activity: AppCompatActivity, archive: File, onExtract: (GameArchiveImport.NameCharset) -> Unit) {
    val zip = GameArchiveImport.isZip(archive)
    // Reads only the zip's directory; a 7z has its names in Unicode.
    val charset = mutableStateOf(GameArchiveImport.likelyCharset(archive))
    ThemedAlertHost.custom(activity, dismissOnOutsideTap = true) { dismiss ->
        val selected = charset.value
        val preview by produceState<Result<GameArchiveImport.Preview>?>(null, selected) {
            value = null
            value = withContext(Dispatchers.IO) {
                runCatching { GameArchiveImport.preview(archive, selected, sevenZip = sevenZip(activity)) }
            }
        }
        ThemedDialogTitle(stringResource(R.string.vnlib_extract_here))
        Text(archive.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        if (zip) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GameArchiveImport.NameCharset.entries.forEach {
                val label = when (it) {
                    GameArchiveImport.NameCharset.JAPANESE -> R.string.vnlib_charset_japanese
                    GameArchiveImport.NameCharset.UTF8 -> R.string.vnlib_charset_utf8
                    GameArchiveImport.NameCharset.CHINESE -> R.string.vnlib_charset_chinese
                    GameArchiveImport.NameCharset.KOREAN -> R.string.vnlib_charset_korean
                }
                FilterChip(selected == it, { charset.value = it }, label = { Text(stringResource(label)) })
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            val result = preview
            val names = result?.getOrNull()?.names
            when {
                result == null -> item { Text(stringResource(R.string.vnlib_reading)) }
                names == null -> item {
                    val failure = result.exceptionOrNull() as? Exception
                    Text(
                        if (failure == null) "" else archiveError(activity, failure),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                else -> {
                    items(names) {
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                    val more = result.getOrThrow().entries - names.size
                    if (more > 0) item { Text(stringResource(R.string.vnlib_more_files, more), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) }
            Button(
                enabled = preview?.isSuccess == true,
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary),
                onClick = { dismiss(); onExtract(charset.value) }
            ) { Text(stringResource(R.string.vnlib_extract)) }
        }
    }
}
