package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.uiStr
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.preference.PreferenceManager
import com.winlator.cmod.core.UpstreamUpdates
import com.winlator.cmod.core.ActionsUpdateService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.WinlatorThemePreferenceCard
import kotlin.math.roundToInt

@Immutable
data class SettingChoice(val id: String, val name: String)

@Immutable
data class SettingsModel(
    val box64Presets: List<SettingChoice>,
    val selectedBox64Preset: String,
    val fexPresets: List<SettingChoice>,
    val selectedFexPreset: String,
    val soundFonts: List<SettingChoice>,
    val winlatorPath: String,
    val shortcutPath: String,
    val cursorSpeedPercent: Int,
    val cursorLock: Boolean,
    val xInput: Boolean,
    val useDri3: Boolean,
    val useXr: Boolean,
    val xrSupported: Boolean,
    val highRefreshRate: Boolean,
    val fileProvider: Boolean,
    val openInBrowser: Boolean,
    val shareClipboard: Boolean,
    val pauseWine: Boolean,
    val removeLoadingBar: Boolean,
    val gameSavesAllShortcuts: Boolean,
    val autoDownloadGameArtwork: Boolean,
    val wineDebug: Boolean,
    val wineDebugChannels: String,
    val winlatorLogs: Boolean,
    val box64Logs: Boolean,
    val vnMediaDebug: Boolean,
    val vnPerfLog: Boolean,
    val contentsUrl: String,
    val wineDebugOptions: List<String>
)

@Stable
interface SettingsCallbacks {
    fun onOpenComponents()
    fun onBox64PresetSelected(id: String)
    fun onFexPresetSelected(id: String)
    fun onInstallSoundFont()
    fun onRemoveSoundFont(name: String)
    fun onChooseWinlatorPath()
    fun onChooseShortcutPath()
    fun onBooleanChanged(key: String, value: Boolean)
    fun onCursorSpeedChanged(percent: Int)
    fun onContentsUrlChanged(value: String)
    fun onWineDebugChannelsChanged(value: String)
    fun onReinstallImageFs()
    fun onUpdateVnPatches()
    fun onPresetAction(kind: String, id: String, action: String)
}

object SettingsComposeHost {
    @JvmStatic
    fun create(context: Context, model: SettingsModel, callbacks: SettingsCallbacks): ComposeView {
        val modelState = mutableStateOf(model)
        return ComposeView(context).apply {
            tag = modelState
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme { SettingsScreen(modelState.value, callbacks) } }
        }
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun update(view: View?, model: SettingsModel) {
        (view?.tag as? MutableState<SettingsModel>)?.value = model
    }
}

@Composable
private fun SettingsScreen(model: SettingsModel, callbacks: SettingsCallbacks) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = context as? MainActivity
    var updateNotice by remember { mutableStateOf<UpstreamUpdates.AvailableUpdate?>(null) }
    var openedUpdater by remember { mutableStateOf(false) }
    LaunchedEffect(activity) {
        val host = activity ?: return@LaunchedEffect
        if (ActionsUpdateService.state.value.active) return@LaunchedEffect
        val development = PreferenceManager.getDefaultSharedPreferences(host)
            .getBoolean("app_update_development", false) || UpstreamUpdates.ACTIONS_ONLY
        try {
            val available = UpstreamUpdates.available(host, development)
            val prefs = PreferenceManager.getDefaultSharedPreferences(host)
            if (available != null && !openedUpdater && !host.isFinishing && !host.isDestroyed &&
                !ActionsUpdateService.state.value.active &&
                ActionsUpdateService.state.value.update?.key != available.key &&
                prefs.getString("app_update_notice_key", "") != available.key) {
                updateNotice = available
                prefs.edit().putString("app_update_notice_key", available.key).apply()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Settings stays usable offline or when the update endpoint is unavailable.
        }
    }
    updateNotice?.let { available ->
        AlertDialog(
            onDismissRequest = { updateNotice = null },
            icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
            title = { Text("Update available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(available.title, style = MaterialTheme.typography.titleMedium)
                    Text(available.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (available.downloadSize > 0) Text(UpstreamUpdates.sizeText(available.downloadSize), style = MaterialTheme.typography.titleLarge)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updateNotice = null
                    openedUpdater = true
                    activity?.let { UpstreamUpdates.show(it, onDismiss = {}, initial = available) }
                }) { Text("View update") }
            },
            dismissButton = { TextButton(onClick = { updateNotice = null }) { Text("Later") } }
        )
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.data?.getStringExtra("storage_action") == "containers") activity?.navigateToMainDestination(R.id.main_menu_containers)
    }

    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose {
            if (landscape) {
                activity?.setBottomNavigationVisible(true)
                activity?.setMainToolbarVisible(true)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) LandscapeMainNavigation(activity, R.id.main_menu_settings, uiStr(R.string.settings))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            item("appearance-title") { SectionTitle(uiStr(R.string.ui_appearance)) }
            item("theme") { WinlatorThemePreferenceCard() }
            item("language") { GroupCard { AppLanguagePreference() } }

            item("environment-title") { SectionTitle(uiStr(R.string.ui_environments)) }
            item("components") {
                NavigationRow(Icons.Outlined.Apps, uiStr(R.string.ui_components), null, callbacks::onOpenComponents)
            }

            item("file-manager") {
                NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.ui_file_manager), null) {
                    activity?.navigateToMainDestination(R.id.main_menu_file_manager)
                }
            }
            item("presets-title") { SectionTitle(uiStr(R.string.ui_presets)) }
            item("presets") {
                GroupCard {
                    PresetChoiceRow(
                        icon = Icons.Outlined.Memory,
                        title = stringResource(R.string.box64_preset),
                        choices = model.box64Presets,
                        selectedId = model.selectedBox64Preset,
                        kind = "box64",
                        onSelected = callbacks::onBox64PresetSelected,
                        onAction = callbacks::onPresetAction
                    )
                    GroupDivider()
                    PresetChoiceRow(
                        icon = Icons.Outlined.Speed,
                        title = stringResource(R.string.fexcore_preset),
                        choices = model.fexPresets,
                        selectedId = model.selectedFexPreset,
                        kind = "fexcore",
                        onSelected = callbacks::onFexPresetSelected,
                        onAction = callbacks::onPresetAction
                    )
                }
            }

            item("paths-title") { SectionTitle(uiStr(R.string.ui_path_settings)) }
            item("winlator-path") { NavigationRow(Icons.Outlined.Storage, uiStr(R.string.ui_winlator_path), model.winlatorPath, callbacks::onChooseWinlatorPath) }
            item("shortcut-path") { NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.ui_shortcut_export_path), model.shortcutPath, callbacks::onChooseShortcutPath) }

            item("library-title") { SectionTitle(uiStr(R.string.ui_library)) }
            item("library-artwork") {
                GroupCard {
                    ToggleRow(
                        uiStr(R.string.ui_download_game_artwork_automatically),
                        model.autoDownloadGameArtwork,
                        null
                    ) { callbacks.onBooleanChanged("auto_download_game_artwork", it) }
                    GroupDivider()
                    ToggleRow(
                        uiStr(R.string.ui_game_saves_for_all_shortcuts),
                        model.gameSavesAllShortcuts,
                        null
                    ) { callbacks.onBooleanChanged("game_saves_all_shortcuts", it) }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_animated_artwork), com.winlator.cmod.ui.library.rememberArtworkMotionEnabled()) {
                        callbacks.onBooleanChanged("animated_artwork", it)
                    }
                }
            }

            item("fonts-title") { SectionTitle("Fonts and text") }
            item("fonts") { FontSettingsCard() }

            item("xserver-title") { SectionTitle(stringResource(R.string.xserver)) }
            item("xserver") {
                GroupCard {
                    CursorSpeedRow(model.cursorSpeedPercent, callbacks::onCursorSpeedChanged)
                    GroupDivider()
                    ToggleRow(stringResource(R.string.use_dri3_extension), model.useDri3) { callbacks.onBooleanChanged("use_dri3", it) }
                    if (model.xrSupported) {
                        GroupDivider()
                        ToggleRow(stringResource(R.string.use_xr), model.useXr) { callbacks.onBooleanChanged("use_xr", it) }
                    }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_capture_external_pointer), model.cursorLock) { callbacks.onBooleanChanged("cursor_lock", it) }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_disable_xinput_used_for_exclusive_m_kb_support), model.xInput) { callbacks.onBooleanChanged("xinput_toggle", it) }
                }
            }

            item("logs-title") { SectionTitle(stringResource(R.string.logs)) }
            item("logs") {
                GroupCard {
                    ToggleRow(stringResource(R.string.enable_wine_debug), model.wineDebug) { callbacks.onBooleanChanged("enable_wine_debug", it) }
                    if (model.wineDebug) {
                        GroupDivider()
                        WineDebugChannelsRow(
                            selectedValue = model.wineDebugChannels,
                            options = model.wineDebugOptions,
                            onSave = callbacks::onWineDebugChannelsChanged
                        )
                    }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_winlator_logs), model.winlatorLogs) { callbacks.onBooleanChanged("enable_winlator_logs", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_box64_logs), model.box64Logs) { callbacks.onBooleanChanged("enable_box64_logs", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_vn_media_debug), model.vnMediaDebug) { callbacks.onBooleanChanged(com.winlator.cmod.core.VnMediaDebug.PREF_KEY, it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_vn_perf_log), model.vnPerfLog) { callbacks.onBooleanChanged(com.winlator.cmod.core.VnPerfLog.PREF_KEY, it) }
                    GroupDivider()
                    VnLogsExtras()
                }
            }

            item("experimental-title") { SectionTitle(stringResource(R.string.experimental)) }
            item("experimental") {
                GroupCard {
                    ToggleRow(stringResource(R.string.enable_file_provider), model.fileProvider) { callbacks.onBooleanChanged("enable_file_provider", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.open_with_android_browser), model.openInBrowser) { callbacks.onBooleanChanged("open_with_android_browser", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.share_android_clipboard), model.shareClipboard) { callbacks.onBooleanChanged("share_android_clipboard", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.pause_resume_wine), model.pauseWine) { callbacks.onBooleanChanged("pause_resume_wine", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.high_refresh_rate), model.highRefreshRate) { callbacks.onBooleanChanged("high_refresh_rate_mode", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.remove_loading_bar_when_booting_games), model.removeLoadingBar) { callbacks.onBooleanChanged("remove_loading_bar_when_booting_games", it) }
                }
            }
            item("device-simulation") { DeviceSimulationCard() }
            item("contents-url") { EditableValueCard(uiStr(R.string.ui_downloadable_contents_url), model.contentsUrl, callbacks::onContentsUrlChanged) }

            item("imagefs-title") { SectionTitle(stringResource(R.string.imagefs)) }
            item("imagefs") { NavigationRow(Icons.Outlined.Refresh, stringResource(R.string.reinstall_imagefs), null, callbacks::onReinstallImageFs) }
            item("vn-patches") { NavigationRow(Icons.Outlined.Refresh, stringResource(R.string.update_vn_patches), stringResource(R.string.update_vn_patches_summary), callbacks::onUpdateVnPatches) }

            item("storage") {
                NavigationRow(Icons.Outlined.Storage, uiStr(R.string.storage_title), null) {
                    storage.launch(Intent(context, com.winlator.cmod.storage.StorageActivity::class.java))
                }
            }
            item("labs") {
                NavigationRow(Icons.Outlined.Memory, uiStr(R.string.ui_labs), null) {
                    context.startActivity(Intent(context, WinlatorLabsActivity::class.java))
                }
            }

            item("about-title") { SectionTitle(uiStr(R.string.ui_about)) }
            item("app-updates") {
                NavigationRow(Icons.Outlined.Refresh, uiStr(R.string.ui_app_updates), uiStr(R.string.ui_check_for_upstream_updates)) {
                    openedUpdater = true
                    updateNotice = null
                    activity?.let { UpstreamUpdates.show(it) }
                }
            }
            item("about") {
                NavigationRow(Icons.Outlined.Info, uiStr(R.string.about), null) { activity?.showAboutDialog() }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        modifier = Modifier.padding(start = 3.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { Column { content() } }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable
private fun NavigationRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIcon(icon)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector) {
    Surface(Modifier.size(38.dp), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(21.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onChecked: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun CursorSpeedRow(value: Int, onChanged: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(10, 200).toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiStr(R.string.ui_cursor_speed), modifier = Modifier.weight(1f))
            Text("${draft.roundToInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onChanged(draft.roundToInt()) },
            valueRange = 10f..200f
        )
    }
}

@Composable
private fun PresetChoiceRow(
    icon: ImageVector,
    title: String,
    choices: List<SettingChoice>,
    selectedId: String,
    kind: String,
    onSelected: (String) -> Unit,
    onAction: (String, String, String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId } ?: choices.firstOrNull()

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = { expanded = !expanded },
                modifier = Modifier.weight(1f),
                color = androidx.compose.ui.graphics.Color.Transparent
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallIcon(icon)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, fontWeight = FontWeight.Medium)
                        Text(selected?.name.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box {
                IconButton(onClick = { actionsOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_preset_actions))
                }
                DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.ui_create_new)) },
                        leadingIcon = { Icon(Icons.Outlined.Add, null) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, "", "add")
                        }
                    )
                    if (selectedId.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.ui_clone)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "duplicate")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.edit)) },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "edit")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.ui_delete)) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "remove")
                            }
                        )
                    }
                }
            }
        }

        if (expanded) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
            choices.forEach { choice ->
                Surface(
                    onClick = {
                        onSelected(choice.id)
                        expanded = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    color = androidx.compose.ui.graphics.Color.Transparent
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 62.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            choice.name,
                            modifier = Modifier.weight(1f),
                            color = if (choice.id == selectedId) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (choice.id == selectedId) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (choice.id == selectedId) Text("✓", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WineDebugChannelsRow(
    selectedValue: String,
    options: List<String>,
    onSave: (String) -> Unit
) {
    var dialogOpen by remember { mutableStateOf(false) }
    val selectedChannels = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val summary = when {
        selectedChannels.isEmpty() -> uiStr(R.string.ui_no_channels_selected)
        selectedChannels.size <= 3 -> selectedChannels.joinToString(", ")
        else -> selectedChannels.take(3).joinToString(", ") + " +${selectedChannels.size - 3}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { dialogOpen = true }
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(uiStr(R.string.ui_wine_debug_channels), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (dialogOpen) {
        WineDebugChannelsDialog(
            selectedValue = selectedValue,
            options = options,
            onDismiss = { dialogOpen = false },
            onApply = {
                dialogOpen = false
                onSave(it)
            }
        )
    }
}

@Composable
private fun WineDebugChannelsDialog(
    selectedValue: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val selectedAtOpen = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val allOptions = remember(options, selectedValue) { (selectedAtOpen + options).distinct() }
    var selected by remember(selectedValue) { mutableStateOf(selectedAtOpen.toSet()) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(allOptions, query) {
        if (query.isBlank()) allOptions else allOptions.filter { it.contains(query.trim(), ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(R.string.ui_wine_debug_channels)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(uiStr(R.string.ui_search_channels)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(filtered, key = { it }) { channel ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = selected.toMutableSet().apply {
                                        if (!add(channel)) remove(channel)
                                    }
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = channel in selected,
                                onCheckedChange = { checked ->
                                    selected = selected.toMutableSet().apply {
                                        if (checked) add(channel) else remove(channel)
                                    }
                                }
                            )
                            Text(channel, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(allOptions.filter { it in selected }.joinToString(",")) }) {
                Text(uiStr(R.string.ui_apply))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } }
    )
}

@Composable
private fun SoundFontCard(choices: List<SettingChoice>, onInstall: () -> Unit, onRemove: (String) -> Unit) {
    GroupCard {
        choices.forEachIndexed { index, choice ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(choice.name) }) { Icon(Icons.Outlined.DeleteOutline, null) }
            }
            if (index != choices.lastIndex) GroupDivider()
        }
        Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(7.dp))
            Text(uiStr(R.string.ui_install_soundfont))
        }
    }
}

@Composable
private fun EditableValueCard(label: String, initial: String, onSave: (String) -> Unit) {
    GroupCard { EditableInlineValue(label, initial, onSave) }
}

@Composable
private fun EditableInlineValue(label: String, initial: String, onSave: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = { onSave(value) }, modifier = Modifier.align(Alignment.End)) { Text(uiStr(R.string.save)) }
    }
}

@Composable
private fun FontSettingsCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var install by remember { mutableStateOf(com.winlator.cmod.core.WineFontManager.installFontsEnabled(context)) }
    var smoothing by remember { mutableStateOf(com.winlator.cmod.core.WineFontManager.smoothingMode(context)) }
    var fontStatus by remember { mutableStateOf("") }
    var fontBusy by remember { mutableStateOf(false) }
    var ipaStatus by remember { mutableStateOf(com.winlator.cmod.core.WineFontManager.ipaStatus(context)) }
    var importedFonts by remember { mutableStateOf(com.winlator.cmod.core.WineFontManager.importedFonts(context)) }
    var fontListExpanded by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun installFonts(uris: List<android.net.Uri>) {
        if (fontBusy) return
        fontBusy = true
        fontStatus = "Installing fonts…"
        scope.launch {
            fontStatus = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val added = if (uris.isEmpty()) 0 else com.winlator.cmod.core.WineFontManager.importFonts(context, uris) { n ->
                        scope.launch { fontStatus = "Installing fonts… $n added" }
                    }
                    if (uris.isNotEmpty()) scope.launch { fontStatus = "Copying $added font(s) into the containers…" }
                    val containers = com.winlator.cmod.core.WineFontManager.applyToAllContainers(context)
                    when {
                        uris.isNotEmpty() && added == 0 -> "No font files added (only .ttf, .otf, .ttc, or a .zip containing them)."
                        uris.isNotEmpty() -> "Installed $added font file(s) into $containers container(s)."
                        else -> "Fonts installed into $containers container(s)."
                    }
                }
            } catch (e: Exception) {
                "Font install failed: ${e.message}"
            } finally {
                fontBusy = false
                ipaStatus = com.winlator.cmod.core.WineFontManager.ipaStatus(context)
                importedFonts = com.winlator.cmod.core.WineFontManager.importedFonts(context)
            }
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) installFonts(uris)
    }
    GroupCard {
        ToggleRow(
            "Install CJK fonts",
            install,
            "Installs Japanese fonts into every container: IPA Gothic/Mincho (bundled, same size and spacing as MS Gothic / MS Mincho, " +
                "which most visual novels ask for) and this device's Noto Sans/Serif CJK for Meiryo, Yu Gothic and Chinese/Korean names. " +
                "Fonts you put in Winlator/fonts and font files in a game's folder are installed too." +
                if (ipaStatus.isNotBlank()) "\n\n" + context.getString(com.winlator.cmod.R.string.vn_fonts_ipa_status, ipaStatus) else ""
        ) {
            install = it
            com.winlator.cmod.core.WineFontManager.setInstallFontsEnabled(context, it)
        }
        GroupDivider()
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 10.dp, bottom = 12.dp)) {
            Text("Install fonts", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Adds font files (.ttf, .otf, .ttc, or a .zip of them, subfolders included) to every container now and to new ones " +
                    "when a game starts. Real Windows fonts (e.g. MS Gothic) take priority over the bundled look-alikes. " +
                    "\"Install now\" applies the CJK fonts and font settings to all containers without starting a game.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.heightIn(min = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { fontPicker.launch(arrayOf("*/*")) }, enabled = !fontBusy) { Text("Install fonts / .zip…") }
                androidx.compose.material3.OutlinedButton(onClick = { installFonts(emptyList()) }, enabled = !fontBusy) { Text("Install now") }
            }
            if (importedFonts.isNotEmpty()) {
                // Folded by default: a font pack adds hundreds of files and the list
                // pushed the settings below it far down.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clickable { fontListExpanded = !fontListExpanded }
                        .padding(vertical = 6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        "Installed font files (${importedFonts.size})",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (fontListExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (fontListExpanded) "Hide font list" else "Show font list"
                    )
                }
                if (fontListExpanded) {
                Text(
                    "Installed again on every start until removed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                androidx.compose.material3.TextButton(
                    onClick = {
                        if (!fontBusy) {
                            fontBusy = true
                            scope.launch {
                                fontStatus = try {
                                    val names = importedFonts
                                    val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        names.count { com.winlator.cmod.core.WineFontManager.removeImportedFont(context, it) }
                                    }
                                    "Removed $removed of ${names.size} font files from the app and every container."
                                } catch (e: Exception) {
                                    "Font removal failed: ${e.message}"
                                } finally {
                                    importedFonts = com.winlator.cmod.core.WineFontManager.importedFonts(context)
                                    fontBusy = false
                                }
                            }
                        }
                    },
                    enabled = !fontBusy
                ) { Text("Remove all") }
                for (name in importedFonts) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        androidx.compose.material3.TextButton(
                            onClick = {
                                if (!fontBusy) {
                                    fontBusy = true
                                    scope.launch {
                                        fontStatus = try {
                                            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                com.winlator.cmod.core.WineFontManager.removeImportedFont(context, name)
                                            }
                                            if (ok) "Removed $name from the app and every container." else "Could not remove $name."
                                        } catch (e: Exception) {
                                            "Font removal failed: ${e.message}"
                                        } finally {
                                            importedFonts = com.winlator.cmod.core.WineFontManager.importedFonts(context)
                                            fontBusy = false
                                        }
                                    }
                                }
                            },
                            enabled = !fontBusy
                        ) { Text("Remove") }
                    }
                }
                }
            }
            if (fontStatus.isNotBlank()) Text(fontStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
        GroupDivider()
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 10.dp, bottom = 12.dp)) {
            Text("Font anti-aliasing", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Smooths text drawn by Windows itself (most visual novels). Applied when a game starts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.heightIn(min = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    com.winlator.cmod.core.WineFontManager.SMOOTHING_GRAYSCALE to "Grayscale",
                    com.winlator.cmod.core.WineFontManager.SMOOTHING_CLEARTYPE to "ClearType",
                    com.winlator.cmod.core.WineFontManager.SMOOTHING_OFF to "Off"
                ).forEach { (mode, label) ->
                    androidx.compose.material3.FilterChip(
                        selected = smoothing == mode,
                        onClick = { smoothing = mode; com.winlator.cmod.core.WineFontManager.setSmoothingMode(context, mode) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}


@Composable
private fun VnLogsExtras() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var full by remember { mutableStateOf(prefs.getBoolean(com.winlator.cmod.core.VnMediaDebug.FULL_PREF_KEY, false)) }
    var probes by remember { mutableStateOf(prefs.getBoolean(com.winlator.cmod.core.VnProbeInstaller.PREF_SHORTCUTS, false)) }
    ToggleRow(
        "VN full debug",
        full,
        "Everything needed to diagnose a visual novel in one log: all media channels (DirectShow, WMV, Media Foundation, codecs) plus Wine " +
            "errors/warnings/fixmes, exceptions (+seh), DLL loading, registry, DirectDraw/Direct3D/window warnings, audio warnings, DXVK/VKD3D logs, " +
            "FEXCore and Box64/WoWBox64 logs, and a [vndebug] header with device, build, settings and the game exe's sections. " +
            "Logs get large and games run slower: turn it off for normal play."
    ) {
        full = it
        prefs.edit().putBoolean(com.winlator.cmod.core.VnMediaDebug.FULL_PREF_KEY, it).apply()
    }
    GroupDivider()
    ToggleRow(
        "VN Probe shortcuts",
        probes,
        "Adds \"VN Probe\" and \"VN Probe 64\" (compatibility test apps) to every container's desktop. Off by default; turning it off removes them."
    ) {
        probes = it
        Thread { com.winlator.cmod.core.VnProbeInstaller.setShortcuts(context.applicationContext, it) }.start()
    }
}

@Composable
private fun DeviceSimulationCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val total = remember { com.winlator.cmod.core.SimProfile.coreTotal() }
    var enabled by remember { mutableStateOf(com.winlator.cmod.core.SimProfile.isEnabled(prefs)) }
    var profile by remember { mutableStateOf(com.winlator.cmod.core.SimProfile.active(prefs)) }
    var saved by remember { mutableStateOf(com.winlator.cmod.core.SimProfile.saved(context)) }
    var status by remember { mutableStateOf("") }
    val builtIn = remember { com.winlator.cmod.core.SimProfile.builtIn() }
    var pasteOpen by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }

    fun update(p: com.winlator.cmod.core.SimProfile) {
        profile = p
        com.winlator.cmod.core.SimProfile.setActive(prefs, p)
    }
    fun importText(text: String) {
        try {
            val p = com.winlator.cmod.core.SimProfile.fromJson(text)
            com.winlator.cmod.core.SimProfile.save(context, p)
            saved = com.winlator.cmod.core.SimProfile.saved(context)
            update(p)
            status = "Imported \"${p.name}\"."
        } catch (e: Exception) {
            status = "Import failed: ${e.message}"
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = try {
                context.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            } catch (e: Exception) { "" }
            if (text.isBlank()) status = "Could not read that file." else importText(text)
        }
    }

    SectionTitle("Device simulation")
    GroupCard {
        ToggleRow(
            "Simulate a weaker device",
            enabled,
            "Limits what games get from this phone so you can judge how they would run on a budget device: fewer/slower CPU cores, " +
                "a CPU speed cap and less free RAM. Applies at the next game start. It is an approximation: GPU, storage speed and " +
                "per-core performance of the real device differ."
        ) {
            enabled = it
            prefs.edit().putBoolean(com.winlator.cmod.core.SimProfile.PREF_ENABLED, it).apply()
        }
        GroupDivider()
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 10.dp, bottom = 12.dp)) {
            OutlinedTextField(
                value = profile.name,
                onValueChange = { update(profile.copy().also { p -> p.name = it }) },
                label = { Text("Profile name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.heightIn(min = 8.dp))
            Text(
                "CPU cores: " + (if (profile.cores != null && profile.cores!!.isNotEmpty()) "fixed list " + profile.cores!!.joinToString(",")
                    else if (profile.coreCount <= 0 || profile.coreCount >= total) "all $total"
                    else "${profile.coreCount} of $total (${if (profile.slowest) "slowest" else "fastest"})"),
                style = MaterialTheme.typography.bodyLarge
            )
            Slider(
                value = (if (profile.coreCount <= 0) total else profile.coreCount).toFloat(),
                onValueChange = { v ->
                    val n = v.toInt().coerceIn(1, total)
                    update(profile.copy().also { p -> p.cores = null; p.coreCount = if (n >= total) 0 else n })
                },
                valueRange = 1f..total.toFloat(), steps = (total - 2).coerceAtLeast(0)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Use the slowest cores", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = profile.slowest, onCheckedChange = { v -> update(profile.copy().also { p -> p.slowest = v }) })
            }
            Spacer(Modifier.heightIn(min = 6.dp))
            Text("CPU speed: ${profile.cpuPercent}%", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = profile.cpuPercent.toFloat(),
                onValueChange = { v -> update(profile.copy().also { p -> p.cpuPercent = (v / 5).toInt() * 5 }) },
                valueRange = 10f..100f, steps = 17
            )
            Text(
                "Free RAM left for the game: " + (if (profile.ramAvailableMb <= 0) "no limit" else "${profile.ramAvailableMb} MB"),
                style = MaterialTheme.typography.bodyLarge
            )
            Slider(
                value = (profile.ramAvailableMb / 256).toFloat(),
                onValueChange = { v -> update(profile.copy().also { p -> p.ramAvailableMb = v.toInt() * 256 }) },
                valueRange = 0f..32f, steps = 31
            )
            Text(
                "0 = no limit. The app fills memory with incompressible data until about this much stays available (the system always keeps 256 MB), " +
                    "so Android starts killing background apps and the game feels the pressure like on a low-RAM phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.heightIn(min = 6.dp))
            Text("Now: " + profile.describe(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.heightIn(min = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    try {
                        com.winlator.cmod.core.SimProfile.save(context, profile)
                        saved = com.winlator.cmod.core.SimProfile.saved(context)
                        status = "Saved \"${profile.name}\"."
                    } catch (e: Exception) { status = "Save failed: ${e.message}" }
                }) { Text("Save") }
                androidx.compose.material3.OutlinedButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("VN simulation profile", profile.toJson()))
                    status = "Profile JSON copied to the clipboard."
                }) { Text("Copy") }
            }
            Spacer(Modifier.heightIn(min = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.OutlinedButton(onClick = { filePicker.launch(arrayOf("*/*")) }) { Text("Import file…") }
                androidx.compose.material3.OutlinedButton(onClick = { pasteText = ""; pasteOpen = true }) { Text("Paste JSON…") }
            }
            if (status.isNotBlank()) {
                Spacer(Modifier.heightIn(min = 6.dp))
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        GroupDivider()
        Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 11.dp, top = 10.dp, bottom = 12.dp)) {
            Text("Profiles", style = MaterialTheme.typography.bodyLarge)
            for (p in builtIn) {
                Row(Modifier.fillMaxWidth().clickable { update(p.copy()); status = "Loaded \"${p.name}\"." }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyMedium)
                        Text(p.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            for (p in saved) {
                Row(Modifier.fillMaxWidth().clickable { update(p.copy()); status = "Loaded \"${p.name}\"." }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name + " (saved)", style = MaterialTheme.typography.bodyMedium)
                        Text(p.describe(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        com.winlator.cmod.core.SimProfile.delete(context, p.name)
                        saved = com.winlator.cmod.core.SimProfile.saved(context)
                    }) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete profile") }
                }
            }
        }
    }
    if (pasteOpen) {
        AlertDialog(
            onDismissRequest = { pasteOpen = false },
            title = { Text("Paste profile JSON") },
            text = {
                OutlinedTextField(value = pasteText, onValueChange = { pasteText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp))
            },
            confirmButton = { TextButton(onClick = { pasteOpen = false; importText(pasteText) }) { Text("Import") } },
            dismissButton = { TextButton(onClick = { pasteOpen = false }) { Text("Cancel") } }
        )
    }
}
