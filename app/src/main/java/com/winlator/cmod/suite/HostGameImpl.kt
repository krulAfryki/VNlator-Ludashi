package com.winlator.cmod.suite

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.DDrawAdvisor
import com.winlator.cmod.core.ExeFile
import com.winlator.cmod.core.GameSaveManager
import com.winlator.cmod.core.Protection
import com.winlator.cmod.core.ScreenAdvisor
import com.winlator.cmod.core.StartHelp
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.testlab.MovieScan
import com.winlator.cmod.testlab.TestStatus
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.vndb.VndbLinks
import java.io.File

/**
 * A shortcut as the suite sees it. [shortcut] can be exchanged: inside a running game it is the activity's own
 * object, so that both write the same settings.
 */
class HostGameImpl(private val context: Context, var shortcut: Shortcut) : HostGame {
    override val shortcutPath: String get() = shortcut.file.path
    override val containerId: Int get() = shortcut.container.id
    override val containerName: String get() = shortcut.container.name
    override val name: String get() = shortcut.name
    override val exe: File? by lazy { GameStatsLoader.resolveExeFile(shortcut) }
    override val gameDir: File? by lazy { exe?.let { VnEngine.gameDirOf(it) } }
    private val engine by lazy { gameDir?.let { VnEngine.forFolder(it) } }
    override val engineId: String get() = engine?.id.orEmpty()
    override val engineName: String get() = engine?.name.orEmpty()
    override val vndb: String get() = VndbLinks.linkedId(shortcut).orEmpty()
    override val status: String
        get() = when (CompatDb.of(context).statusFor(CompatDb.ref(shortcut)).status) {
            TestStatus.WORKS -> "works"
            TestStatus.MINOR -> "minor"
            TestStatus.BROKEN -> "broken"
            TestStatus.NOT_TESTED -> "untested"
        }
    private val stoppedBy by lazy { exe?.let { Protection.of(it) } }
    override val protection: String? get() = stoppedBy?.let { context.getString(it.text, it.label) }

    override fun cover(): Bitmap? = shortcut.coverArt ?: shortcut.icon

    override fun movies(): MovieFacts {
        val dir = gameDir ?: return MovieFacts("UNKNOWN", 0, emptySet())
        val scan = MovieScan.forGame(dir, CompatDb.dir(context))
        return MovieFacts(scan.state.name, scan.movies.size,
            scan.movies.filter { it.archive == null }.mapTo(HashSet()) { File(dir, it.path).absolutePath })
    }

    override fun settings(): Map<String, String?> = SETTINGS.associateWith { shortcut.getExtra(it, null) }

    override fun restoreSettings(values: Map<String, String?>) {
        for ((key, value) in values) if (key in SETTINGS) shortcut.putExtra(key, value)
        shortcut.saveData()
    }

    override fun makePlayable(): String {
        var note = ""
        if (shortcut.useDisplayX) {
            shortcut.useDisplayX = false
            note = "Tested with the normal renderer instead of DisplayX, whose picture the test cannot read."
        }
        for (key in SWALLOWING_INPUT) shortcut.putExtra(key, "0")
        shortcut.saveData()
        return note
    }

    override fun describeSetup(): String {
        val parsed = exe?.let { ExeFile.read(it) }
        val wrapper = DDrawAdvisor.currentWrapper(shortcut)
        return listOfNotNull(StartHelp.describe(context, StartHelp.current(shortcut), parsed),
            shortcut.getExtra("screenSize").takeIf { it.isNotEmpty() }?.let { "screen $it" },
            wrapper.takeIf { it != DDrawAdvisor.NONE }?.let { "DirectDraw: $it" }).joinToString(", ")
    }

    /**
     * What to try on the next start, already stored in the shortcut (the run gives it back its own settings
     * afterwards): the larger screen the game asked for, another DirectDraw wrapper, then the next StartHelp step.
     */
    override fun nextSetup(hints: SetupHints): String? {
        // A copy protection does not go away with another setting.
        if (stoppedBy != null) return null
        val screen = hints.screen
        if (screen != null && screen != shortcut.getExtra("screenSize")) {
            val kind = ScreenAdvisor.Kind.values().firstOrNull { it.name == hints.screenKind } ?: ScreenAdvisor.Kind.MODE
            ScreenAdvisor.apply(shortcut, screen, kind)
            return "screen $screen"
        }
        if (hints.ddrawFailed) {
            val tried = shortcut.getExtra("ddrawAsked").split(' ').toSet() + DDrawAdvisor.currentWrapper(shortcut)
            val wrapper = DDrawAdvisor.WRAPPERS.firstOrNull { it !in tried }
            if (wrapper != null) {
                val config = shortcut.getExtra("dxwrapperConfig", shortcut.container.dxWrapperConfig)
                shortcut.putExtra("dxwrapperConfig", DDrawAdvisor.withWrapper(config, wrapper))
                shortcut.putExtra("ddrawAsked", tried.filter { it.isNotEmpty() }.joinToString(" "))
                shortcut.saveData()
                return "DirectDraw: $wrapper"
            }
        }
        if (!hints.tryEmulator) return null
        val parsed = exe?.let { ExeFile.read(it) }
        if (parsed?.kind == ExeFile.Kind.WIN16 || parsed?.kind == ExeFile.Kind.DOS) return null
        val next = StartHelp.suggest(shortcut, parsed) ?: return null
        StartHelp.apply(shortcut, next, parsed)
        return StartHelp.describe(context, next, parsed)
    }

    override fun backupSaves(): SavesBackup {
        val result = GameSaveManager.backupBeforeTest(shortcut)
        val kept = GameSaveManager.keptTestCopies(shortcut).firstOrNull()?.toString().orEmpty()
        return when {
            result.ok -> SavesBackup(HostSaves.BACKED_UP, result.path, keptCopy = kept)
            result.error in NOTHING -> SavesBackup(HostSaves.NOTHING_TO_SAVE, keptCopy = kept)
            else -> SavesBackup(HostSaves.FAILED, error = result.error.orEmpty(), keptCopy = kept)
        }
    }

    override fun restoreSaves(path: String): String? {
        val archive = File(path)
        val result = GameSaveManager.restoreAfterTest(shortcut, archive)
        if (result.ok) {
            archive.delete()
            return null
        }
        Log.e(TAG, "cannot restore saves of $name: ${result.error}")
        return result.error ?: "the saves could not be restored"
    }

    override fun saveFiles(): List<String> = GameSaveManager.saveFiles(shortcut).toList()

    override fun settingsFiles(): Map<String, String> {
        val texts = LinkedHashMap<String, String>()
        if (shortcut.file.isFile) texts["settings/shortcut.desktop"] = shortcut.file.readText()
        val config = File(shortcut.container.rootDir, ".container")
        if (config.isFile) texts["settings/container.json"] = config.readText()
        return texts
    }

    companion object {
        private const val TAG = "TestLab"

        /** Shortcut settings a run may change; all of them come back afterwards. */
        val SETTINGS = listOf("emulator", "fexcorePreset", "box64Preset", "box64Version", "dxwrapperConfig", "screenSize",
            "fitGameWindow", "startTried", "ddrawAsked", "screenAsked", "enableRelativeMouse", "disableMouse", "simTouchScreen",
            "useDisplayX", "lastRunAt")
        /** Input settings that would swallow the player's clicks. */
        private val SWALLOWING_INPUT = listOf("enableRelativeMouse", "disableMouse", "simTouchScreen")
        private val NOTHING = setOf("No per-game save location detected", "No save files to back up", "Wine profile not found")
    }
}
