package com.winlator.cmod.suite

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.AppUtils
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.VnLogSession
import com.winlator.cmod.core.VnMediaDebug
import com.winlator.cmod.core.VnUpdates
import com.winlator.cmod.testlab.CompatOwner
import com.winlator.cmod.testlab.ReportShare
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.widget.LogView
import java.io.File
import java.util.Locale

/** What the app offers the downloaded suite. [context] is the application's. */
class SuiteHostImpl(override val context: Context, override val suiteDir: File) : SuiteHost {
    override val dataDir: File get() = SuiteLoader.dataDir(context).apply { mkdirs() }

    override val app: AppFacts by lazy {
        val text = VnLogSession.buildText(try {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
                .metaData?.getString("com.winlator.cmod.ACTIONS_BUILD")
        } catch (e: PackageManager.NameNotFoundException) { null })
        fun field(pattern: String) = Regex(pattern).find(text)?.groupValues?.get(1).orEmpty()
        AppFacts(field("""build=#?(\S+)"""), field("""commit=(\S+)"""),
            try { VnUpdates.source(context).label() } catch (e: Exception) { "" },
            try { GPUInformation.getRenderer(null, context).orEmpty() } catch (e: Throwable) { "" })
    }

    override fun games(): List<HostGame> = ContainerManager(context).loadShortcuts()
        .sortedBy { it.name.lowercase(Locale.ROOT) }.map { HostGameImpl(context, it) }

    override fun game(shortcutPath: String, containerId: Int): HostGame? = find(context, shortcutPath, containerId)

    override fun launch(activity: Activity, game: HostGame, runId: String) {
        val shortcut = (game as HostGameImpl).shortcut
        activity.startActivity(Intent(activity, XServerDisplayActivity::class.java).apply {
            putExtra("container_id", shortcut.container.id)
            putExtra("shortcut_path", shortcut.file.path)
            putExtra("shortcut_name", shortcut.name)
            putExtra("disableXinput", shortcut.getExtra("disableXinput", "0"))
            putExtra("native_rendering", shortcut.rendererNative)
            putExtra(SuiteApi.EXTRA_RUN, runId)
        })
    }

    override fun restartApp() = AppUtils.restartApplication(context)

    override fun startWatchdog() = SuiteWatchService.start(context)

    override fun stopWatchdog() = SuiteWatchService.stop(context)

    override fun debugSwitches(): Map<String, Boolean?> {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        return SWITCHES.associateWith { if (preferences.contains(it)) preferences.getBoolean(it, false) else null }
    }

    override fun setDebugSwitches(values: Map<String, Boolean?>) {
        val editor = PreferenceManager.getDefaultSharedPreferences(context).edit()
        for ((key, value) in values) {
            if (key !in SWITCHES) continue
            if (value == null) editor.remove(key) else editor.putBoolean(key, value)
        }
        // The next thing may be a restart of the process.
        editor.commit()
    }

    override fun logs(gameName: String, since: Long): List<File> =
        File(LogView.getLogsRoot(context), LogView.folderFor(gameName))
            .listFiles { f -> f.isFile && f.lastModified() >= since - 1000 }.orEmpty().sortedBy { it.name }

    override fun info(activity: AppCompatActivity, title: String, message: String, done: (() -> Unit)?) =
        ThemedAlertHost.info(activity, title, message, done?.let { Runnable(it) })

    override fun confirm(activity: AppCompatActivity, title: String, message: String, yes: String, no: String, onYes: () -> Unit) =
        ThemedAlertHost.confirm(activity, title, message, yes, Runnable(onYes), cancelLabel = no)

    override fun swallowPopups(sink: ((title: String, message: String) -> Unit)?) { PopupGuard.sink = sink }

    override fun share(activity: Activity, file: File) = ReportShare.share(activity, file)

    override fun saveToDownloads(file: File): File? = ReportShare.saveToDownloads(context, file)

    override fun recordResults(results: List<CompatResult>) = CompatOwner.record(context, results)

    override val canPublish: Boolean get() = CompatOwner.canPublish(context)

    override fun publish(results: List<CompatResult>, done: (error: String?) -> Unit) = CompatOwner.publish(context, results, done)

    companion object {
        /** The log switches a run turns on. */
        private val SWITCHES = listOf(VnMediaDebug.FULL_PREF_KEY, "enable_winlator_logs")

        /** The shortcut of [shortcutPath] in that container, or null when either is gone. */
        fun find(context: Context, shortcutPath: String, containerId: Int): HostGameImpl? {
            val file = File(shortcutPath)
            val container = ContainerManager(context).getContainerById(containerId) ?: return null
            return if (file.isFile) HostGameImpl(context, Shortcut(container, file)) else null
        }
    }
}
