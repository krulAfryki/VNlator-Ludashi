package com.winlator.cmod.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.core.VnTextAssembler
import com.winlator.cmod.core.VnTextCapture
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.toast.WinToast
import java.lang.ref.WeakReference

private const val PREF_OVERLAY = "vn_text_overlay"
private const val PREF_JAPANESE = "vn_text_japanese_only"
/** Lines the panel shows; the backlog keeps more for saving. */
private const val SHOWN = 30

/** Connects the capture's reader thread to the panel and the one-line overlay over the game. */
object VnTextUi {
    var revision by mutableIntStateOf(0)
        private set
    private var activity = WeakReference<Activity>(null)
    private var overlay = WeakReference<TextView>(null)

    /** After [VnTextCapture.start], on the game screen. */
    @JvmStatic
    fun attach(game: Activity) {
        activity = WeakReference(game)
        VnTextCapture.japaneseOnly = PreferenceManager.getDefaultSharedPreferences(game).getBoolean(PREF_JAPANESE, true)
        VnTextCapture.onChange = Runnable { activity.get()?.runOnUiThread(::update) }
    }

    fun update() {
        revision++
        val game = activity.get() ?: return
        val show = PreferenceManager.getDefaultSharedPreferences(game).getBoolean(PREF_OVERLAY, false)
        val line = VnTextCapture.lines.lastOrNull()
        var view = overlay.get()?.takeIf { it.parent != null }
        if (!show || line == null) {
            view?.let { (it.parent as? ViewGroup)?.removeView(it) }
            return
        }
        if (view == null) {
            val pad = (6 * game.resources.displayMetrics.density).toInt()
            view = TextView(game).apply {
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.argb(170, 0, 0, 0))
                setPadding(pad * 2, pad, pad * 2, pad)
                maxLines = 3
                textSize = 14f
            }
            // Not clickable, so touches reach the game below.
            game.addContentView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            overlay = WeakReference(view)
        }
        view.text = VnTextCapture.format(line)
    }
}

/** Sidebar panel: the game's text, to copy, look up, translate in another app, or save. */
@Composable
internal fun TextPanel(state: ModernSidebarController) {
    val activity = state.activity
    val shortcut = activity.shortcut
    val preferences = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val revision = VnTextUi.revision
    var enabled by remember { mutableStateOf(shortcut?.getExtra(VnTextCapture.EXTRA) == "1") }
    var overlay by remember { mutableStateOf(preferences.getBoolean(PREF_OVERLAY, false)) }
    var japanese by remember { mutableStateOf(preferences.getBoolean(PREF_JAPANESE, true)) }
    val lines = remember(revision) { VnTextCapture.lines.takeLast(SHOWN) }

    TextPanelContent(
        hasShortcut = shortcut != null,
        enabled = enabled,
        running = VnTextCapture.running,
        incomplete = remember(revision) { VnTextCapture.incomplete },
        lines = lines,
        overlay = overlay,
        japaneseOnly = japanese,
        onEnabled = {
            enabled = it
            shortcut?.putExtra(VnTextCapture.EXTRA, if (it) "1" else null)
            shortcut?.saveData()
        },
        onOverlay = {
            overlay = it
            preferences.edit().putBoolean(PREF_OVERLAY, it).apply()
            VnTextUi.update()
        },
        onJapaneseOnly = {
            japanese = it
            preferences.edit().putBoolean(PREF_JAPANESE, it).apply()
            VnTextCapture.japaneseOnly = it
        },
        onCopy = { copy(activity, it) },
        onLookUp = { open(activity, VnTextCapture.lookUpIntent(it)) },
        onShare = { open(activity, VnTextCapture.shareIntent(it)) },
        onSave = {
            val message = try {
                activity.getString(R.string.vn_text_saved, VnTextCapture.save(activity, shortcut?.name))
            } catch (e: java.io.IOException) {
                activity.getString(R.string.vn_text_save_failed, e.message)
            }
            WinToast.show(activity, message, Toast.LENGTH_LONG)
        },
    )
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
    WinToast.show(context, context.getString(R.string.vn_text_copied), Toast.LENGTH_SHORT)
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        WinToast.show(context, context.getString(R.string.vn_text_no_app), Toast.LENGTH_LONG)
    }
}

@Composable
internal fun TextPanelContent(
    hasShortcut: Boolean, enabled: Boolean, running: Boolean, incomplete: Boolean, lines: List<VnTextAssembler.Line>,
    overlay: Boolean, japaneseOnly: Boolean, onEnabled: (Boolean) -> Unit, onOverlay: (Boolean) -> Unit,
    onJapaneseOnly: (Boolean) -> Unit, onCopy: (String) -> Unit, onLookUp: (String) -> Unit, onShare: (String) -> Unit,
    onSave: () -> Unit,
) {
    Text(stringResource(R.string.vn_text_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    if (!hasShortcut) {
        Note(stringResource(R.string.vn_text_no_shortcut))
        return
    }
    TextSwitch(stringResource(R.string.vn_text_capture), stringResource(R.string.vn_text_capture_note), enabled, onEnabled)
    if (enabled != running) {
        Note(stringResource(if (enabled) R.string.vn_text_restart_on else R.string.vn_text_restart_off))
    }
    if (!running) return
    TextSwitch(stringResource(R.string.vn_text_overlay), null, overlay, onOverlay)
    TextSwitch(stringResource(R.string.vn_text_japanese), null, japaneseOnly, onJapaneseOnly)
    if (incomplete) Note(stringResource(R.string.vn_text_incomplete), MaterialTheme.colorScheme.error)
    if (lines.isEmpty()) {
        Note(stringResource(R.string.vn_text_empty))
        return
    }

    // The actions work on the tapped line, or on the newest one.
    var chosen by remember { mutableStateOf<VnTextAssembler.Line?>(null) }
    val line = chosen?.takeIf { it in lines } ?: lines.last()
    val text = VnTextCapture.format(line)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Action(R.string.vn_text_copy, Modifier.weight(1f)) { onCopy(text) }
        Action(R.string.vn_text_look_up, Modifier.weight(1f)) { onLookUp(text) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Action(R.string.vn_text_share, Modifier.weight(1f)) { onShare(text) }
        Action(R.string.vn_text_save, Modifier.weight(1f), onSave)
    }
    // Newest first: it is what the reader is looking at.
    for (item in lines.asReversed()) {
        Surface(shape = WinZShapes.Medium,
            color = if (item === line) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.fillMaxWidth().clickable { chosen = item }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                item.speaker?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                Text(item.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Note(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
private fun Action(label: Int, modifier: Modifier, click: () -> Unit) {
    OutlinedButton(click, modifier, shape = WinZShapes.Medium) { Text(stringResource(label), maxLines = 1) }
}

@Composable
private fun TextSwitch(title: String, note: String?, checked: Boolean, change: (Boolean) -> Unit) {
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                note?.let { Note(it) }
            }
            Switch(checked, null)
        }
    }
}
