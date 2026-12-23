package com.winlator.cmod.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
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

/** What the modern HUD shows and how: works on the HUD's preferences, the HUD listens to them. */
@Composable
internal fun HudOptions() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(WinlatorHUD.PREFS, Context.MODE_PRIVATE) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    key(revision) {
        Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                val active = WinlatorHUD.currentPreset(context)
                Heading(R.string.hud_preset)
                Chips(presets, active) { WinlatorHUD.applyPreset(context, it) }
                Heading(R.string.hud_layout)
                Chips(listOf(R.string.hud_layout_line, R.string.hud_layout_panel), if (prefs.getBoolean(WinlatorHUD.KEY_VERT, false)) 1 else 0) {
                    prefs.edit().putBoolean(WinlatorHUD.KEY_VERT, it == 1).apply()
                }
                for ((title, options) in groups) {
                    Heading(title)
                    for (pair in options.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((label, bit) in pair) Option(uiStr(label), WinlatorHUD.isOptionEnabled(context, bit), Modifier.weight(1f)) {
                            WinlatorHUD.setOptionPreference(context, bit, it)
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                HorizontalDivider(Modifier.padding(top = 6.dp, bottom = 2.dp), color = dividerColor())
                for ((label, name) in listOf(R.string.hud_lock to WinlatorHUD.KEY_LOCK, R.string.hud_dual_cell to WinlatorHUD.KEY_DUAL_CELL)) {
                    val on = prefs.getBoolean(name, false)
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .toggleable(on, role = Role.Switch, onValueChange = { prefs.edit().putBoolean(name, it).apply() }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Label(uiStr(label), Modifier.weight(1f))
                        // Only the track is smaller; the whole row takes the tap.
                        Switch(on, null, Modifier.graphicsLayer { scaleX = .75f; scaleY = .75f })
                    }
                }
            }
        }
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
