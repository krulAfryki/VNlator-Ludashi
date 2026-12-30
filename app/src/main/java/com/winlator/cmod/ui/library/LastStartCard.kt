package com.winlator.cmod.ui.library

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.CrashWatch
import com.winlator.cmod.core.DDrawAdvisor
import com.winlator.cmod.core.ExeFile
import com.winlator.cmod.core.GameMessage
import com.winlator.cmod.core.LastStart
import com.winlator.cmod.core.LogShare
import com.winlator.cmod.core.MissingRuntime
import com.winlator.cmod.core.Protection
import com.winlator.cmod.core.StartFiles
import com.winlator.cmod.core.StartHelp
import com.winlator.cmod.core.VnMediaDebug
import com.winlator.cmod.ui.LogShareUi
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.hairlineColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Everything the card shows, read off the main thread. */
data class LastStartState(
    val report: LastStart.Report,
    val reasons: List<LastStart.Reason>,
    /** The next emulator setting and its name, when one may help and the settings are still those that failed. */
    val next: StartHelp.Setup?,
    val nextName: String,
    val settingsChanged: Boolean,
    val hasLogs: Boolean,
    val exe: ExeFile?
) {
    companion object {
        fun load(context: android.content.Context, shortcut: Shortcut): LastStartState? {
            val report = LastStart.read(shortcut) ?: return null
            val file = GameStatsLoader.resolveExeFile(shortcut)
            val exe = ExeFile.read(file)
            val folder = GameStatsLoader.gameFolder(shortcut)?.takeIf { !GameStatsLoader.isBroadFolder(shortcut, it) }
            val files = StartFiles.check(file, shortcut.path.orEmpty(), folder,
                folder?.let { GameStatsLoader.windowsPath(shortcut.container, it) },
                shortcut.container.rootDir?.takeIf { it.exists() }?.usableSpace ?: -1).toMutableList()
            Protection.of(file)?.let { files.add(LastStart.Reason(LastStart.Why.PROTECTION, it.name)) }
            val reasons = LastStart.reasons(report, files)
            var next: StartHelp.Setup? = null
            var changed = false
            if (mayOfferSetup(shortcut, report, reasons, exe)) {
                if (StartHelp.current(shortcut).key(exe?.kind == ExeFile.Kind.PE64) != report.facts.setup) changed = true
                else next = StartHelp.suggest(shortcut, exe)
            }
            return LastStartState(report, reasons, next, next?.let { StartHelp.describe(context, it, exe) }.orEmpty(), changed,
                LogShare.hasLogs(context, shortcut.name), exe)
        }

        private fun mayOfferSetup(shortcut: Shortcut, report: LastStart.Report, reasons: List<LastStart.Reason>, exe: ExeFile?): Boolean {
            if (report.end == LastStart.End.MESSAGE || report.end == LastStart.End.NO_PICTURE) return false
            if (exe?.kind == ExeFile.Kind.WIN16 || exe?.kind == ExeFile.Kind.DOS) return false
            // One crash after a long while changes nothing, as in the message after the session.
            if (report.end == LastStart.End.CRASH && report.facts.seconds >= 120 &&
                (shortcut.getExtra("crashes").toIntOrNull() ?: 0) < 2) return false
            return LastStart.mayTryNextSetup(report, reasons)
        }
    }
}

/** The "Last start" list of the game page: only there after a start that failed. */
@Composable
internal fun LastStartCard(shortcut: Shortcut, onArtwork: Boolean = false, state: LastStartState? = rememberLastStart(shortcut)) {
    var hidden by remember(state) { mutableStateOf(false) }
    if (state == null || hidden) return
    val context = LocalContext.current
    val activity = context as? AppCompatActivity
    var done by remember(state) { mutableStateOf(setOf<String>()) }
    Surface(
        Modifier.fillMaxWidth(), shape = WinZShapes.Medium,
        color = if (onArtwork) Color.Black.copy(.62f) else MaterialTheme.colorScheme.surface,
        contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.18f) else hairlineColor())
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.vn_ls_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(ending(state.report), style = MaterialTheme.typography.bodyMedium)
            state.reasons.forEach { reason ->
                Text("• " + text(reason, state.report), style = MaterialTheme.typography.bodySmall)
                when (reason.why) {
                    LastStart.Why.COMPONENT -> state.report.facts.missing?.let { missing ->
                        if (activity != null && "component" !in done && !MissingRuntime.isManual(missing.component) &&
                            !MissingRuntime.alreadyInstalled(activity, shortcut.container, missing.component))
                            Action(stringResource(R.string.vn_ls_install, missing.label), onArtwork) {
                                ThemedAlertHost.confirm(activity, activity.getString(R.string.vn_ls_install, missing.label),
                                    activity.getString(R.string.vn_ls_install_about, missing.neededBy, missing.dll),
                                    activity.getString(R.string.vn_ls_install_yes), {
                                        done = done + "component"
                                        MissingRuntime.installAfterExit(activity, shortcut.container, missing.component, missing.label)
                                    })
                            }
                    }
                    LastStart.Why.DDRAW -> if (activity != null) Action(stringResource(R.string.vn_ls_choose_wrapper), onArtwork) {
                        DDrawAdvisor.offer(activity, shortcut, activity.getString(R.string.vn_ls_ddraw_popup, shortcut.name),
                            activity.getString(R.string.vn_ddraw_use)) { toast(activity, R.string.vn_start_again) }
                    }
                    LastStart.Why.LOCALE, LastStart.Why.GARBLED -> if ("locale" !in done) {
                        val japanese = reason.why == LastStart.Why.GARBLED
                        Action(stringResource(if (japanese) R.string.vn_ls_use_japanese else R.string.vn_ls_use_english), onArtwork) {
                            shortcut.putExtra("lc_all", if (japanese) "ja_JP.UTF-8" else "en_US.UTF-8")
                            shortcut.saveData()
                            done = done + "locale"
                            toast(context, R.string.vn_start_again)
                        }
                    }
                    else -> {}
                }
            }
            val next = state.next
            if (next != null && "setup" !in done) Action(stringResource(R.string.vn_ls_try_setup, state.nextName), onArtwork) {
                StartHelp.apply(shortcut, next, state.exe)
                done = done + "setup"
                toast(context, R.string.vn_start_again)
            }
            if (state.settingsChanged || "setup" in done)
                Text(stringResource(R.string.vn_ls_changed), style = MaterialTheme.typography.bodySmall)
            FlowRowActions {
                val preferences = PreferenceManager.getDefaultSharedPreferences(context)
                if (state.hasLogs) Action(stringResource(R.string.vn_share_logs), onArtwork) {
                    (context as? android.app.Activity)?.let { LogShareUi.share(it, shortcut.name, shortcut.file) }
                }
                else if ("log" !in done && !VnMediaDebug.isFullEnabled(preferences))
                    Action(stringResource(R.string.vn_session_enable_log), onArtwork) {
                        preferences.edit().putBoolean(VnMediaDebug.FULL_PREF_KEY, true).apply()
                        done = done + "log"
                        toast(context, R.string.vn_session_log_enabled)
                    }
                Action(stringResource(R.string.vn_ls_hide), onArtwork) {
                    hidden = true
                    LastStart.store(shortcut, null)
                }
            }
        }
    }
}

private fun toast(context: android.content.Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowActions(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Action(label: String, onArtwork: Boolean, click: () -> Unit) {
    OutlinedButton(click, shape = WinZShapes.Medium, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.primary),
        border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.35f) else MaterialTheme.colorScheme.outlineVariant)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** Read again whenever the page comes back. */
@Composable
internal fun rememberLastStart(shortcut: Shortcut): LastStartState? {
    val context = LocalContext.current
    var serial by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) serial++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val state by produceState<LastStartState?>(null, shortcut.file.path, serial) {
        value = withContext(Dispatchers.IO) { LastStartState.load(context, shortcut) }
    }
    return state
}

@Composable
private fun ending(report: LastStart.Report): String {
    val f = report.facts
    val time = if (f.seconds < 120) stringResource(R.string.vn_ls_seconds, f.seconds) else stringResource(R.string.vn_ls_minutes, f.seconds / 60)
    return when (report.end) {
        LastStart.End.CRASH -> stringResource(R.string.vn_ls_crash, time, stringResource(when (f.crash) {
            CrashWatch.Kind.MEMORY -> R.string.vn_crash_memory
            CrashWatch.Kind.INVALID_PARAMETER -> R.string.vn_crash_parameter
            CrashWatch.Kind.INSTRUCTION -> R.string.vn_crash_instruction
            CrashWatch.Kind.STACK -> R.string.vn_crash_stack
            else -> R.string.vn_crash_other
        }))
        LastStart.End.MESSAGE -> stringResource(if (f.byItself) R.string.vn_ls_message else R.string.vn_ls_message_left, time)
        LastStart.End.EARLY -> stringResource(R.string.vn_ls_early, time)
        LastStart.End.NO_WINDOW -> stringResource(if (f.byItself) R.string.vn_ls_no_window else R.string.vn_ls_no_window_left, time)
        LastStart.End.HUNG -> stringResource(R.string.vn_ls_hung, time)
        LastStart.End.NO_PICTURE -> stringResource(R.string.vn_ls_no_picture, time)
    }
}

@Composable
private fun text(reason: LastStart.Reason, report: LastStart.Report): String {
    val a = reason.a
    return when (reason.why) {
        LastStart.Why.EXE_GONE -> stringResource(R.string.vn_ls_exe_gone, a)
        LastStart.Why.UNREADABLE -> stringResource(R.string.vn_ls_unreadable, a)
        LastStart.Why.DAMAGED -> stringResource(R.string.vn_ls_damaged, a)
        LastStart.Why.DISK_FULL -> stringResource(R.string.vn_ls_disk_full, a)
        LastStart.Why.MESSAGE -> stringResource(R.string.vn_ls_said, a) +
            (GameMessage.kindOf(a)?.let { " " + stringResource(it.advice) } ?: "")
        LastStart.Why.COMPONENT -> report.facts.missing?.let {
            stringResource(if (MissingRuntime.isManual(it.component)) R.string.vn_ls_component_manual else R.string.vn_ls_component, a, reason.b)
        } ?: ""
        LastStart.Why.BAD_DLL -> stringResource(R.string.vn_ls_bad_dll, a)
        LastStart.Why.GAME_DLL -> stringResource(R.string.vn_ls_game_dll, a, reason.b)
        LastStart.Why.WINE_FUNCTION -> stringResource(R.string.vn_ls_wine_function, a)
        LastStart.Why.OLD_PROGRAM -> stringResource(R.string.vn_ls_old_program, a)
        LastStart.Why.PREFIX -> stringResource(R.string.vn_ls_prefix)
        LastStart.Why.NOT_STARTED -> stringResource(R.string.vn_ls_not_started, a)
        LastStart.Why.PROTECTION -> Protection.entries.firstOrNull { it.name == a }?.let { stringResource(it.text, it.label) } ?: ""
        LastStart.Why.TOOL -> stringResource(R.string.vn_ls_tool, a)
        LastStart.Why.PATCH_FOLDER -> stringResource(R.string.vn_ls_patch_folder, a, reason.b)
        LastStart.Why.NOT_UNPACKED -> stringResource(if (a.endsWith(".iso", true) || a.endsWith(".mdf", true))
            R.string.vn_ls_disc_image else R.string.vn_ls_not_unpacked, a)
        LastStart.Why.UNFINISHED -> stringResource(R.string.vn_ls_unfinished, a)
        LastStart.Why.EMPTY_FILES -> stringResource(R.string.vn_ls_empty_file, a)
        LastStart.Why.GARBLED -> stringResource(R.string.vn_ls_garbled, a)
        LastStart.Why.NAMES -> stringResource(R.string.vn_ls_names, a)
        LastStart.Why.LOCALE -> stringResource(R.string.vn_ls_locale)
        LastStart.Why.LOAD_FAILED -> stringResource(R.string.vn_ls_load_failed, a)
        LastStart.Why.DDRAW -> stringResource(R.string.vn_ls_ddraw)
        LastStart.Why.INSTALLER -> stringResource(R.string.vn_start_installer, a)
        LastStart.Why.LONG_PATH -> stringResource(R.string.vn_ls_long_path, a)
        LastStart.Why.NOEXEC -> stringResource(R.string.vn_ls_noexec)
        LastStart.Why.VULKAN -> stringResource(R.string.vn_ls_vulkan)
        LastStart.Why.COM -> stringResource(R.string.vn_ls_com)
        LastStart.Why.FONTS -> stringResource(R.string.vn_ls_fonts)
    }
}
