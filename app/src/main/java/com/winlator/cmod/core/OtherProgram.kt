package com.winlator.cmod.core

import android.content.Intent
import android.os.Environment
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.library.GameStatsLoader
import java.io.File
import java.io.IOException

/**
 * Runs another program (an update or translation patch, an installer, an uninstaller, a config tool) with a game's
 * own settings: its container, locale, environment and wrappers. Only settings changed while it runs ([GAME_SETTINGS]) reach the
 * shortcut.
 */
object OtherProgram {
    /** Shortcut extra of such a run: the app does not judge it like a game (start help, playtime status). */
    const val EXTRA = "helperRun"

    /** Shortcut extra of such a run: the game's shortcut file. */
    const val SOURCE = "helperFor"

    /** What the sidebar and the screen offer save; changes during such a run go to the game. */
    @JvmField
    val GAME_SETTINGS = listOf("screenSize", ScreenAdvisor.FIT_WINDOW, "fullscreenStretched", "displayMode", "hideCursor",
        "simTouchScreen", "hudMode", "frameGen", "frameGenEngine", "frameGenMultiplier", "frameGenTargetRate",
        "frameGenFlowScale", "graphicsFpsPreset", "graphicsFilterMode", "graphicsPostFXMode", "graphicsSharpness",
        "graphicsColorMode")

    private val EXTENSIONS = setOf("exe", "msi", "bat", "cmd")

    /** Extras of the game that must not apply to the other program. */
    private val GAME_ONLY = setOf("execArgs", "wmClass", EXTRA, SOURCE)

    /** Folders, then programs, each sorted by name; hidden entries left out. */
    fun list(dir: File): Pair<List<File>, List<File>> {
        val files = (dir.listFiles() ?: emptyArray()).filterNot { it.name.startsWith(".") }
            .sortedBy { it.name.lowercase() }
        return files.filter { it.isDirectory } to files.filter { it.isFile && it.extension.lowercase() in EXTENSIONS }
    }

    /**
     * The game's desktop entry made to start [program]. [locale] is written when the shortcut sets none, so that a
     * patcher of a Japanese game runs in the same code page as the game.
     */
    fun desktopEntry(shortcutText: String, winePrefix: String, program: String, locale: String?, source: String? = null): String {
        val extras = LinkedHashMap<String, String>()
        val entry = mutableListOf<String>()
        var section = ""
        for (line in shortcutText.lines()) {
            if (line.startsWith("[")) {
                section = line.trim()
                continue
            }
            if (line.isBlank() || line.startsWith("#")) continue
            if (section == "[Extra Data]") {
                val key = line.substringBefore('=')
                if (key !in GAME_ONLY) extras[key] = line.substringAfter('=', "")
            } else if (section == "[Desktop Entry]") {
                // Older files keep "container_id:N" here, without "=".
                if (listOf("Name=", "Exec=", "StartupWMClass=", "Type=").none { line.startsWith(it) }) entry.add(line)
            }
        }
        if (locale != null && extras["lc_all"].isNullOrEmpty()) extras["lc_all"] = locale
        extras[EXTRA] = "1"
        if (source != null) extras[SOURCE] = source
        return buildString {
            append("[Desktop Entry]\n")
            append("Name=").append(File(program).name).append('\n')
            append("Exec=env WINEPREFIX=\"").append(winePrefix).append("\" wine \"").append(program).append("\"\n")
            append("Type=Application\n")
            entry.forEach { append(it).append('\n') }
            append("\n[Extra Data]\n")
            extras.forEach { (key, value) -> append(key).append('=').append(value).append('\n') }
        }
    }

    /** A folder browser starting in the game's folder. */
    @JvmStatic
    fun show(activity: AppCompatActivity, shortcut: Shortcut) {
        val start = GameStatsLoader.gameFolder(shortcut) ?: Environment.getExternalStorageDirectory()
        browse(activity, shortcut, start)
    }

    private fun browse(activity: AppCompatActivity, shortcut: Shortcut, dir: File) {
        val (folders, programs) = list(dir)
        val items = mutableListOf<ThemedAlertHost.ActionItem>()
        for (program in programs)
            items.add(ThemedAlertHost.ActionItem(program.name, { run(activity, shortcut, program) }))
        for (folder in folders)
            items.add(ThemedAlertHost.ActionItem(folder.name + "/", { browse(activity, shortcut, folder) }))
        val parent = dir.parentFile
        if (parent != null && parent.canRead())
            items.add(ThemedAlertHost.ActionItem(activity.getString(R.string.vn_other_up), { browse(activity, shortcut, parent) }))
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir != downloads && downloads.isDirectory)
            items.add(ThemedAlertHost.ActionItem(activity.getString(R.string.vn_other_downloads), { browse(activity, shortcut, downloads) }))
        ThemedAlertHost.actions(activity, activity.getString(R.string.vn_other_title, dir.name), items)
    }

    /** One file per program, so that the running session can tell a second program from the one it runs. */
    fun entryName(shortcut: File, program: File): String =
        "${shortcut.nameWithoutExtension} (other program ${Integer.toHexString(program.absolutePath.hashCode())}).desktop"

    private fun run(activity: AppCompatActivity, shortcut: Shortcut, program: File) {
        val container = shortcut.container
        val windows = GameStatsLoader.windowsPath(container, program)
        // Z: is the system image; Android storage is only visible through a drive of the container.
        if (windows == null || windows.startsWith("Z:")) {
            ThemedAlertHost.info(activity, program.name, activity.getString(R.string.vn_other_no_drive))
            return
        }
        ThemedAlertHost.confirm(activity, program.name,
            activity.getString(R.string.vn_other_confirm, shortcut.name), activity.getString(R.string.run), {
                Thread {
                    val japanese = GameStatsLoader.resolveExeFile(shortcut)?.let { exe ->
                        !container.getLC_ALL().matches(Regex("(ja|zh|ko)_.*")) && (JapaneseGame.isJapanese(exe)
                            || JapaneseGame.isJapaneseFolder(exe) || JapaneseGame.isJapaneseArchive(exe)
                            || JapaneseGame.isJapaneseEngine(exe))
                    } == true
                    try {
                        val temp = File(activity.cacheDir, entryName(shortcut.file, program))
                        temp.writeText(desktopEntry(shortcut.file.readText(),
                            File(container.rootDir, ".wine").path, program.absolutePath,
                            if (japanese) JapaneseGame.LOCALE else null, shortcut.file.absolutePath))
                        activity.runOnUiThread {
                            activity.startActivity(Intent(activity, XServerDisplayActivity::class.java)
                                .putExtra("container_id", container.id)
                                .putExtra(EXTRA, true)
                                .putExtra("shortcut_path", temp.absolutePath))
                        }
                    } catch (e: IOException) {
                        activity.runOnUiThread { ThemedAlertHost.info(activity, program.name, e.message ?: "") }
                    }
                }.start()
            })
    }
}
