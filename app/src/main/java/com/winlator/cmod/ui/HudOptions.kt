package com.winlator.cmod.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.*
import com.winlator.cmod.widget.WinlatorHUD

private val presets = listOf(R.string.hud_preset_minimal, R.string.hud_preset_reading, R.string.hud_preset_normal, R.string.hud_preset_diagnose)
private val groups = listOf(
    R.string.hud_group_picture to listOf(
        R.string.hud_fps to WinlatorHUD.SHOW_FPS, R.string.hud_frame_time to WinlatorHUD.SHOW_FRAME_TIME,
        R.string.hud_frame_graph to WinlatorHUD.SHOW_FRAME_GRAPH, R.string.hud_sources to WinlatorHUD.SHOW_SOURCES,
        R.string.hud_movie to WinlatorHUD.SHOW_MOVIE, R.string.hud_screen to WinlatorHUD.SHOW_SCREEN),
    R.string.hud_group_processor to listOf(
        R.string.hud_cpu to WinlatorHUD.SHOW_CPU_USAGE, R.string.hud_cpu_temp to WinlatorHUD.SHOW_CPU_TEMP,
        R.string.hud_cores to WinlatorHUD.SHOW_CORES, R.string.hud_core_clocks to WinlatorHUD.SHOW_CORE_CLOCKS,
        R.string.hud_busy_thread to WinlatorHUD.SHOW_BUSY_THREAD, R.string.hud_setup to WinlatorHUD.SHOW_SETUP),
    R.string.hud_group_graphics to listOf(
        R.string.hud_gpu to WinlatorHUD.SHOW_GPU_USAGE, R.string.hud_gpu_clock to WinlatorHUD.SHOW_GPU_CLOCK,
        R.string.hud_renderer to WinlatorHUD.SHOW_RENDERER, R.string.hud_gpu_name to WinlatorHUD.SHOW_GPU_NAME,
        R.string.hud_ram to WinlatorHUD.SHOW_RAM, R.string.hud_game_ram to WinlatorHUD.SHOW_GAME_RAM),
    R.string.hud_group_phone to listOf(
        R.string.hud_power to WinlatorHUD.SHOW_POWER, R.string.hud_charging to WinlatorHUD.SHOW_CHARGE_STATE,
        R.string.hud_battery to WinlatorHUD.SHOW_BATTERY_LEVEL, R.string.hud_battery_temp to WinlatorHUD.SHOW_BATTERY_TEMP,
        R.string.hud_clock to WinlatorHUD.SHOW_CLOCK))

/** Which tab of the HUD panel and which groups are open; kept until the game is closed. */
internal var hudTab by mutableIntStateOf(0)
private val open = mutableStateMapOf<Int, Boolean>()

/** Calls [content] again whenever one of the HUD's preferences changed; the HUD listens to them as well. */
@Composable
private fun WithHudPreferences(content: @Composable (Context, SharedPreferences) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(WinlatorHUD.PREFS, Context.MODE_PRIVATE) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    key(revision) { content(context, prefs) }
}

@Composable
internal fun HudTabs() = TabRow(hudTab, containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
    divider = { HorizontalDivider(color = dividerColor()) }) {
    for ((i, title) in listOf(R.string.hud_tab_general, R.string.hud_tab_values).withIndex())
        Tab(hudTab == i, { hudTab = i }, Modifier.height(40.dp), unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            text = { Text(uiStr(title), maxLines = 1, style = MaterialTheme.typography.labelLarge) })
}

/** First tab: a ready-made selection, line or panel, lock. */
@Composable
internal fun HudOptions() = WithHudPreferences { context, prefs ->
    Column(Modifier.fillMaxWidth()) {
        Heading(R.string.hud_preset)
        Chips(presets, WinlatorHUD.currentPreset(context)) { WinlatorHUD.applyPreset(context, it) }
        Heading(R.string.hud_layout)
        Chips(listOf(R.string.hud_layout_line, R.string.hud_layout_panel), if (prefs.getBoolean(WinlatorHUD.KEY_VERT, false)) 1 else 0) {
            prefs.edit().putBoolean(WinlatorHUD.KEY_VERT, it == 1).apply()
        }
        Toggle(prefs, R.string.hud_lock, WinlatorHUD.KEY_LOCK)
    }
}

/** Second tab: every value of the HUD, in groups that fold. */
@Composable
internal fun HudValues() = WithHudPreferences { context, prefs ->
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((title, options) in groups) {
            val unfolded = open[title] == true
            Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp)
                        .clickable(role = Role.Button, onClickLabel = uiStr(if (unfolded) R.string.hud_fold else R.string.hud_unfold)) { open[title] = !unfolded }
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(uiStr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("${options.count { (_, bit) -> WinlatorHUD.isOptionEnabled(context, bit) }}/${options.size}",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Icon(if (unfolded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.padding(start = 6.dp).size(20.dp))
                    }
                    if (unfolded) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)) {
                        for (pair in options.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((label, bit) in pair) Option(uiStr(label), WinlatorHUD.isOptionEnabled(context, bit), Modifier.weight(1f)) {
                                WinlatorHUD.setOptionPreference(context, bit, it)
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                        if (title == R.string.hud_group_phone) Toggle(prefs, R.string.hud_dual_cell, WinlatorHUD.KEY_DUAL_CELL)
                    }
                }
            }
        }
    }
}

@Composable
private fun Toggle(prefs: SharedPreferences, label: Int, name: String) {
    val on = prefs.getBoolean(name, false)
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
        .toggleable(on, role = Role.Switch, onValueChange = { prefs.edit().putBoolean(name, it).apply() }),
        verticalAlignment = Alignment.CenterVertically) {
        Label(uiStr(label), Modifier.weight(1f))
        // Only the track is smaller; the whole row takes the tap.
        Switch(on, null, Modifier.graphicsLayer { scaleX = .75f; scaleY = .75f })
    }
}

@Composable
private fun Heading(title: Int) = Text(uiStr(title), Modifier.padding(top = 6.dp, bottom = 2.dp),
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Chips(labels: List<Int>, selected: Int, pick: (Int) -> Unit) {
    for (row in labels.indices.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in row) FilterChip(selected == i, { pick(i) }, { Text(uiStr(labels[i]), maxLines = 1, style = MaterialTheme.typography.labelSmall) }, Modifier.weight(1f))
    }
}

@Composable
private fun Option(label: String, checked: Boolean, modifier: Modifier, change: (Boolean) -> Unit) {
    Row(modifier.heightIn(min = 42.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Checkbox(checked, null, Modifier.size(20.dp), colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.onSurface,
            checkmarkColor = MaterialTheme.colorScheme.surface, uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant))
        Label(label, Modifier.weight(1f))
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) = Text(text, modifier,
    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 15.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
