package com.winlator.cmod.reading

import android.content.Context
import androidx.preference.PreferenceManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.xserver.XKeycode

/** What a gesture, a volume key or a quick bar button does in the game. */
enum class ReadingAction(val key: XKeycode? = null, val label: String? = null) {
    NONE, LEFT_CLICK, RIGHT_CLICK, MIDDLE_CLICK, WHEEL_UP, WHEEL_DOWN,
    ENTER(XKeycode.KEY_ENTER, "Enter"), SPACE(XKeycode.KEY_SPACE, "Space"),
    CTRL_HOLD(XKeycode.KEY_CTRL_L), CTRL_TOGGLE(XKeycode.KEY_CTRL_L),
    ESC(XKeycode.KEY_ESC, "Esc"), PAGE_UP(XKeycode.KEY_PRIOR, "Page Up"), PAGE_DOWN(XKeycode.KEY_NEXT, "Page Down"),
    // Engine keys, only offered for the quick bar buttons.
    KEY_A(XKeycode.KEY_A, "A"), KEY_S(XKeycode.KEY_S, "S"), KEY_L(XKeycode.KEY_L, "L"), KEY_Q(XKeycode.KEY_Q, "Q"),
    F1(XKeycode.KEY_F1, "F1"), F2(XKeycode.KEY_F2, "F2"), F3(XKeycode.KEY_F3, "F3"), F4(XKeycode.KEY_F4, "F4"),
    F5(XKeycode.KEY_F5, "F5"), F6(XKeycode.KEY_F6, "F6"), F7(XKeycode.KEY_F7, "F7"), F8(XKeycode.KEY_F8, "F8"),
    F9(XKeycode.KEY_F9, "F9"), F10(XKeycode.KEY_F10, "F10"), F11(XKeycode.KEY_F11, "F11"), F12(XKeycode.KEY_F12, "F12");

    companion object {
        val forGestures: List<ReadingAction> = entries.takeWhile { it != KEY_A }
    }
}

/** Everything that can be given an action. [engineKey] slots are the quick bar's buttons. */
enum class ReadingSlot(val engineKey: Boolean = false) {
    SWIPE_DOWN, SWIPE_UP, EDGE_DOWN, EDGE_UP, TWO_TAP, TWO_SWIPE_DOWN, TWO_SWIPE_UP, LONG_PRESS,
    VOLUME_DOWN, VOLUME_UP,
    BAR_HIDE(true), BAR_AUTO(true), BAR_QUICK_SAVE(true), BAR_QUICK_LOAD(true)
}

/**
 * Default keys of the engines, where a source is known. Everything else follows the usual Windows visual novel
 * conventions: Ctrl skips, wheel up opens the backlog, Space hides the text window.
 *  - KiriKiri: KAG3 data/system/MainWindow.tjs (right click hides the text, wheel up history, A auto mode). Games
 *    can change all of it.
 *  - NScripter: ONScripter's ONScripter_event.cpp (right click/Esc menu, A auto mode).
 *  - Ren'Py: renpy.org/doc/html/keymap.html (middle click hides the interface).
 */
object EngineKeys {
    fun defaults(engine: String?): Map<ReadingSlot, ReadingAction> {
        val hide = when (engine) {
            "kirikiri", "nscripter" -> ReadingAction.RIGHT_CLICK
            "renpy" -> ReadingAction.MIDDLE_CLICK
            else -> ReadingAction.SPACE
        }
        val auto = when (engine) {
            "kirikiri", "nscripter" -> ReadingAction.KEY_A
            else -> ReadingAction.NONE
        }
        return mapOf(
            ReadingSlot.SWIPE_DOWN to ReadingAction.WHEEL_UP,
            ReadingSlot.SWIPE_UP to ReadingAction.WHEEL_DOWN,
            ReadingSlot.EDGE_DOWN to ReadingAction.NONE,
            ReadingSlot.EDGE_UP to ReadingAction.NONE,
            ReadingSlot.TWO_TAP to ReadingAction.RIGHT_CLICK,
            ReadingSlot.TWO_SWIPE_DOWN to hide,
            ReadingSlot.TWO_SWIPE_UP to ReadingAction.NONE,
            ReadingSlot.LONG_PRESS to ReadingAction.CTRL_HOLD,
            ReadingSlot.VOLUME_DOWN to ReadingAction.ENTER,
            ReadingSlot.VOLUME_UP to ReadingAction.WHEEL_UP,
            ReadingSlot.BAR_HIDE to hide,
            ReadingSlot.BAR_AUTO to auto,
            ReadingSlot.BAR_QUICK_SAVE to ReadingAction.NONE,
            ReadingSlot.BAR_QUICK_LOAD to ReadingAction.NONE,
        )
    }
}

/** The settings in force for a game: its own choice, else the app's, else the engine's default. */
data class ReadingConfig(
    val gestures: Boolean,
    val quickBar: Boolean,
    val actions: Map<ReadingSlot, ReadingAction>,
) {
    fun action(slot: ReadingSlot): ReadingAction = actions[slot] ?: ReadingAction.NONE

    companion object {
        const val PREF_GESTURES = "reading_gestures"
        const val PREF_QUICK_BAR = "reading_quick_bar"
        const val PREF_ACTIONS = "reading_actions"
        /** Shortcut extras: "1"/"0", absent follows the app setting. */
        const val EXTRA_GESTURES = "readingGestures"
        const val EXTRA_QUICK_BAR = "quickBar"
        const val EXTRA_ACTIONS = "readingActions"

        /** "SLOT=ACTION;…"; unknown names (another version) are left out. */
        fun parse(text: String?): Map<ReadingSlot, ReadingAction> = text.orEmpty().split(';').mapNotNull { pair ->
            val slot = ReadingSlot.entries.firstOrNull { it.name == pair.substringBefore('=') }
            val action = ReadingAction.entries.firstOrNull { it.name == pair.substringAfter('=', "") }
            if (slot != null && action != null) slot to action else null
        }.toMap()

        fun format(map: Map<ReadingSlot, ReadingAction>): String? =
            map.entries.sortedBy { it.key.ordinal }.joinToString(";") { "${it.key.name}=${it.value.name}" }.ifEmpty { null }

        fun resolve(
            appGestures: Boolean, appQuickBar: Boolean, appActions: String?,
            gameGestures: String, gameQuickBar: String, gameActions: String, engine: String?,
        ) = ReadingConfig(
            gestures = if (gameGestures.isEmpty()) appGestures else gameGestures == "1",
            quickBar = if (gameQuickBar.isEmpty()) appQuickBar else gameQuickBar == "1",
            actions = EngineKeys.defaults(engine) + parse(appActions) + parse(gameActions),
        )

        fun load(context: Context, shortcut: Shortcut?, engine: String?): ReadingConfig {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            return resolve(
                prefs.getBoolean(PREF_GESTURES, false), prefs.getBoolean(PREF_QUICK_BAR, false),
                prefs.getString(PREF_ACTIONS, null),
                shortcut?.getExtra(EXTRA_GESTURES).orEmpty(), shortcut?.getExtra(EXTRA_QUICK_BAR).orEmpty(),
                shortcut?.getExtra(EXTRA_ACTIONS).orEmpty(), engine,
            )
        }

        /** The engine id of a game, or null. Reads folders: not for the UI thread. */
        fun engineOf(shortcut: Shortcut?): String? {
            val exe = shortcut?.let { GameStatsLoader.resolveExeFile(it) } ?: return null
            val dir = VnEngine.gameDirOf(exe) ?: return null
            return VnEngine.forFolder(dir)?.id
        }
    }
}
