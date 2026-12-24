package com.winlator.cmod.reading

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.settings.SettingMappedChoice
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.settings.SettingsDivider
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The reading controls of the whole app ([shortcut] null) or of one game. Saved as they are changed. */
@Composable
fun ReadingControlsSettings(shortcut: Shortcut?, initiallyOpen: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val engine by produceState<String?>(null, shortcut) {
        value = withContext(Dispatchers.IO) { ReadingConfig.engineOf(shortcut) }
    }

    var appGestures by remember { mutableStateOf(prefs.getBoolean(ReadingConfig.PREF_GESTURES, false)) }
    var appBar by remember { mutableStateOf(prefs.getBoolean(ReadingConfig.PREF_QUICK_BAR, false)) }
    var gameGestures by remember { mutableStateOf(shortcut?.getExtra(ReadingConfig.EXTRA_GESTURES).orEmpty()) }
    var gameBar by remember { mutableStateOf(shortcut?.getExtra(ReadingConfig.EXTRA_QUICK_BAR).orEmpty()) }
    var own by remember {
        mutableStateOf(ReadingConfig.parse(if (shortcut == null) prefs.getString(ReadingConfig.PREF_ACTIONS, null)
        else shortcut.getExtra(ReadingConfig.EXTRA_ACTIONS)))
    }
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }

    fun saveGame(key: String, value: String) {
        shortcut?.putExtra(key, value.ifEmpty { null })
        shortcut?.saveData()
    }

    // What applies when nothing is chosen here.
    val inherited = EngineKeys.defaults(engine) +
        if (shortcut == null) emptyMap() else ReadingConfig.parse(prefs.getString(ReadingConfig.PREF_ACTIONS, null))

    SettingsCard {
        if (shortcut == null) {
            SettingToggle(uiStr(R.string.reading_gestures), appGestures) {
                appGestures = it; prefs.edit().putBoolean(ReadingConfig.PREF_GESTURES, it).apply()
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.reading_quick_bar), appBar) {
                appBar = it; prefs.edit().putBoolean(ReadingConfig.PREF_QUICK_BAR, it).apply()
            }
        } else {
            fun choices(appOn: Boolean) = linkedMapOf(
                "" to uiStr(R.string.reading_follow_app, uiStr(if (appOn) R.string.reading_on else R.string.reading_off)),
                "1" to uiStr(R.string.reading_on), "0" to uiStr(R.string.reading_off),
            )
            SettingMappedChoice(uiStr(R.string.reading_gestures), gameGestures, choices(appGestures)) {
                gameGestures = it; saveGame(ReadingConfig.EXTRA_GESTURES, it)
            }
            SettingsDivider()
            SettingMappedChoice(uiStr(R.string.reading_quick_bar), gameBar, choices(appBar)) {
                gameBar = it; saveGame(ReadingConfig.EXTRA_QUICK_BAR, it)
            }
        }
        SettingsDivider()
        Text(uiStr(R.string.reading_about), Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsDivider()
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(uiStr(R.string.reading_choose_actions), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (open) Column {
            for (slot in ReadingSlot.entries) {
                val choices = linkedMapOf("" to uiStr(R.string.reading_default, actionName(inherited[slot] ?: ReadingAction.NONE)))
                val allowed = if (slot.engineKey) ReadingAction.entries else ReadingAction.forGestures
                for (action in allowed) choices[action.name] = actionName(action)
                SettingsDivider()
                SettingMappedChoice(uiStr(slotName(slot)), own[slot]?.name.orEmpty(), choices) { id ->
                    val action = ReadingAction.entries.firstOrNull { it.name == id }
                    own = if (action == null) own - slot else own + (slot to action)
                    val text = ReadingConfig.format(own)
                    if (shortcut == null) prefs.edit().putString(ReadingConfig.PREF_ACTIONS, text).apply()
                    else saveGame(ReadingConfig.EXTRA_ACTIONS, text.orEmpty())
                }
            }
        }
    }
}

internal fun actionName(action: ReadingAction): String = action.label ?: uiStr(
    when (action) {
        ReadingAction.LEFT_CLICK -> R.string.reading_left_click
        ReadingAction.RIGHT_CLICK -> R.string.reading_right_click
        ReadingAction.MIDDLE_CLICK -> R.string.reading_middle_click
        ReadingAction.WHEEL_UP -> R.string.reading_wheel_up
        ReadingAction.WHEEL_DOWN -> R.string.reading_wheel_down
        ReadingAction.CTRL_HOLD -> R.string.reading_ctrl_hold
        ReadingAction.CTRL_TOGGLE -> R.string.reading_ctrl_toggle
        else -> R.string.reading_nothing
    }
)

internal fun slotName(slot: ReadingSlot): Int = when (slot) {
    ReadingSlot.SWIPE_DOWN -> R.string.reading_slot_swipe_down
    ReadingSlot.SWIPE_UP -> R.string.reading_slot_swipe_up
    ReadingSlot.EDGE_DOWN -> R.string.reading_slot_edge_down
    ReadingSlot.EDGE_UP -> R.string.reading_slot_edge_up
    ReadingSlot.TWO_TAP -> R.string.reading_slot_two_tap
    ReadingSlot.TWO_SWIPE_DOWN -> R.string.reading_slot_two_down
    ReadingSlot.TWO_SWIPE_UP -> R.string.reading_slot_two_up
    ReadingSlot.LONG_PRESS -> R.string.reading_slot_long_press
    ReadingSlot.VOLUME_DOWN -> R.string.reading_slot_volume_down
    ReadingSlot.VOLUME_UP -> R.string.reading_slot_volume_up
    ReadingSlot.BAR_HIDE -> R.string.reading_slot_bar_hide
    ReadingSlot.BAR_AUTO -> R.string.reading_slot_bar_auto
    ReadingSlot.BAR_QUICK_SAVE -> R.string.reading_slot_bar_qsave
    ReadingSlot.BAR_QUICK_LOAD -> R.string.reading_slot_bar_qload
}
