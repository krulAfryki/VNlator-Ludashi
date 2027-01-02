package com.winlator.cmod.cli

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.preference.PreferenceManager
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.AppUtils
import com.winlator.cmod.core.Protection
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.core.VnUpdates
import com.winlator.cmod.core.VnWowBox64
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.suite.SuiteActivity
import com.winlator.cmod.suite.SuiteLoader
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.testlab.MovieState
import com.winlator.cmod.testlab.TestStatus
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.vndb.VndbLinks
import com.winlator.cmod.widget.LogView
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files

/** Result of one command; [afterResponse] runs after the HTTP response was flushed and the socket closed. */
data class CommandResult(val result: Any?, val afterResponse: (() -> Unit)? = null)

/**
 * Implements the CLI commands on top of the app's own code (ContainerManager/Shortcut, SuiteLoader,
 * VnUpdates/VnWowBox64, LogView, CompatDb, Protection...). Mutating commands are serialised with
 * [LOCK]; read/status commands (and ping) do not take it, so updates and pulls do not block them.
 */
object TermuxCliCommands {
    private const val TAG = "TermuxCli"
    private val LOCK = Any()

    fun execute(context: Context, cmd: String, args: Map<String, Any?>): CommandResult {
        val app = context.applicationContext
        return when (cmd) {
            "ping" -> CommandResult(ping(app))
            "help" -> CommandResult(help())
            "settings.get" -> CommandResult(settingsGet(app, args))
            "settings.set" -> settingsSet(app, args)
            "updates.wine" -> synchronized(LOCK) { CommandResult(VnUpdates.updateWinePatches(app)) }
            "updates.wowbox" -> synchronized(LOCK) { CommandResult(VnWowBox64.updateNow(app)) }
            "updates.all" -> synchronized(LOCK) { CommandResult(VnUpdates.update(app)) }
            "games.list" -> CommandResult(gamesList(app, args))
            "games.get" -> CommandResult(gamesGet(app, args))
            "games.set" -> gamesSet(app, args)
            "containers.list" -> CommandResult(containersList(app))
            "containers.get" -> CommandResult(containersGet(app, args))
            "containers.set" -> containersSet(app, args)
            "suite.status" -> CommandResult(suiteStatus(app))
            "suite.start" -> suiteStart(app, args)
            "suite.stop" -> suiteStop(app)
            "suite.runs" -> CommandResult(suiteRuns(app, args))
            "suite.pull" -> CommandResult(suitePull(app, args))
            "logs.list" -> CommandResult(logsList(app, args))
            "logs.pull" -> CommandResult(logsPull(app, args))
            "game.launch" -> CommandResult(gameLaunch(app, args))
            "app.restart" -> appRestart(app)
            else -> throw CliError("unknown command: $cmd (try help)")
        }
    }

    private fun help(): Map<String, Any?> = linkedMapOf(
        "service" to TermuxCliCore.SERVICE_ID,
        "protocol" to TermuxCliCore.PROTOCOL,
        "commands" to TermuxCliCore.HELP
    )

    // ---- ping / settings ----

    private fun ping(app: Context): Map<String, Any?> {
        val facts = TermuxCli.appFacts(app)
        val installed = try { SuiteLoader.install(app).installed() } catch (e: Exception) { null }
        val manifest = installed?.second
        val suite = if (manifest != null) linkedMapOf(
            "api" to manifest.api,
            "run" to manifest.run,
            "commit" to manifest.commit
        ) else null
        return linkedMapOf(
            "service" to TermuxCliCore.SERVICE_ID,
            "protocol" to TermuxCliCore.PROTOCOL,
            "build" to facts.build,
            "commit" to facts.commit,
            "patches" to facts.patches,
            "wowbox" to facts.wowbox,
            "suiteEnabled" to SuiteLoader.isEnabled(app),
            "suiteInstalled" to (manifest != null),
            "suite" to suite,
            "termuxCli" to TermuxCli.isEnabled(app),
            "port" to TermuxCli.port(app),
            "package" to app.packageName,
            "versionName" to TermuxCli.versionName(app),
            "versionCode" to TermuxCli.versionCode(app)
        )
    }

    private fun settingsGet(app: Context, args: Map<String, Any?>): Map<String, Any?> {
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val result = LinkedHashMap<String, Any?>()
        for (key in TermuxCliCore.settingsKeys(args)) result[key] = prefs.getBoolean(key, false)
        return result
    }

    private fun settingsSet(app: Context, args: Map<String, Any?>): CommandResult {
        val changes = TermuxCliCore.settingsChanges(args)
        var stopAfter = false
        synchronized(LOCK) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(app)
            val editor = prefs.edit()
            for ((key, value) in changes) {
                if (value == null) editor.remove(key) else editor.putBoolean(key, value)
                if (key == TermuxCliCore.PREF && value != true) stopAfter = true
            }
            editor.commit()
        }
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val result = LinkedHashMap<String, Any?>()
        for (key in TermuxCliCore.SETTINGS) result[key] = prefs.getBoolean(key, false)
        val after: (() -> Unit)? = if (stopAfter) ({ TermuxCli.stop(app) }) else null
        return CommandResult(result, after)
    }

    // ---- shortcuts ----

    private fun allShortcuts(app: Context): List<Shortcut> = ContainerManager(app).loadShortcuts()

    /**
     * Resolves a selector among [shortcuts]. Returns null when not found; throws [CliError] when a
     * name matches more than one shortcut (different containers).
     */
    private fun findShortcut(shortcuts: List<Shortcut>, selector: GameSelector): Shortcut? = when (selector) {
        is GameSelector.ByName -> {
            val exact = shortcuts.filter { it.name == selector.name }
            val matches = if (exact.isNotEmpty()) exact else shortcuts.filter { it.name.equals(selector.name, ignoreCase = true) }
            when {
                matches.isEmpty() -> null
                matches.size > 1 -> throw CliError(
                    "several games are named \"${selector.name}\" (containers " +
                        matches.joinToString(", ") { it.container.id.toString() } + "); use shortcutPath and containerId"
                )
                else -> matches[0]
            }
        }
        is GameSelector.ByPath -> {
            val wanted = canonicalPath(selector.shortcutPath)
            shortcuts.firstOrNull { it.container.id == selector.containerId && canonicalPath(it.file.path) == wanted }
        }
    }

    private fun canonicalPath(path: String): String = try {
        File(path).canonicalPath
    } catch (e: Exception) {
        File(path).absolutePath
    }

    private fun resolveShortcut(app: Context, selector: GameSelector): Shortcut {
        val shortcuts = allShortcuts(app)
        return findShortcut(shortcuts, selector) ?: when (selector) {
            is GameSelector.ByName -> throw CliError("game not found: ${selector.name}")
            is GameSelector.ByPath -> throw CliError("game not found: ${selector.shortcutPath} (container ${selector.containerId})")
        }
    }

    private fun gameObject(app: Context, shortcut: Shortcut): Map<String, Any?> {
        val exe = try { GameStatsLoader.resolveExeFile(shortcut) } catch (e: Exception) { null }
        val gameDir = try { exe?.let { VnEngine.gameDirOf(it) } } catch (e: Exception) { null }
        val engine = try { gameDir?.let { VnEngine.forFolder(it) } } catch (e: Exception) { null }
        val compat = try { CompatDb.of(app).statusFor(CompatDb.ref(shortcut)) } catch (e: Exception) { null }
        val protection = try { exe?.let { Protection.of(it) }?.label } catch (e: Exception) { null }
        val extras = LinkedHashMap<String, Any?>()
        val extraJson = shortcut.getExtras()
        val keys = extraJson.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            extras[key] = extraJson.optString(key, "")
        }
        return linkedMapOf(
            "name" to shortcut.name,
            "shortcutPath" to shortcut.file.path,
            "containerId" to shortcut.container.id,
            "containerName" to shortcut.container.name,
            "exe" to exe?.path,
            "gameDir" to gameDir?.path,
            "engineId" to (engine?.id ?: ""),
            "engineName" to (engine?.name ?: ""),
            "vndb" to VndbLinks.linkedId(shortcut),
            "status" to statusText(compat?.status ?: TestStatus.NOT_TESTED),
            "movies" to moviesText(compat?.movies ?: MovieState.UNKNOWN),
            "protection" to protection,
            "extras" to extras
        )
    }

    private fun statusText(status: TestStatus): String = when (status) {
        TestStatus.WORKS -> "works"
        TestStatus.MINOR -> "minor"
        TestStatus.BROKEN -> "broken"
        TestStatus.NOT_TESTED -> "untested"
    }

    private fun moviesText(state: MovieState): String = when (state) {
        MovieState.WORKS -> "works"
        MovieState.BROKEN -> "broken"
        MovieState.NONE -> "none"
        MovieState.UNKNOWN -> "unknown"
    }

    private fun gamesList(app: Context, args: Map<String, Any?>): List<Map<String, Any?>> {
        val filter = TermuxCliCore.optionalString(args, "name")
        val shortcuts = allShortcuts(app)
        val selected = if (filter == null) shortcuts
        else shortcuts.filter { it.name == filter || it.name.equals(filter, ignoreCase = true) }
        return selected.map { gameObject(app, it) }
    }

    private fun gamesGet(app: Context, args: Map<String, Any?>): Map<String, Any?> {
        val selector = TermuxCliCore.parseGameSelector(args)
        return gameObject(app, resolveShortcut(app, selector))
    }

    private fun gamesSet(app: Context, args: Map<String, Any?>): CommandResult {
        val selector = TermuxCliCore.parseGameSelector(args)
        val rawExtras = args["extras"] as? Map<*, *> ?: throw CliError("extras object is required")
        if (rawExtras.isEmpty()) throw CliError("extras must not be empty")
        synchronized(LOCK) {
            val shortcut = resolveShortcut(app, selector)
            for ((rawKey, rawValue) in rawExtras) {
                val key = rawKey as? String ?: throw CliError("extra keys must be strings")
                if (key.isBlank() || '=' in key || '\n' in key || '\r' in key)
                    throw CliError("invalid extra key: $key")
                val value: String? = when (rawValue) {
                    null -> null
                    is String -> rawValue
                    is Boolean -> if (rawValue) "1" else "0"
                    is Number -> rawValue.toString()
                    else -> throw CliError("extra $key must be a string or null")
                }
                if (value != null && ('\n' in value || '\r' in value))
                    throw CliError("extra $key must not contain a newline")
                shortcut.putExtra(key, value)
            }
            shortcut.saveData()
            return CommandResult(gameObject(app, shortcut))
        }
    }

    // ---- containers ----

    private fun containerObject(container: Container): Map<String, Any?> = linkedMapOf(
        "id" to container.id,
        "name" to container.getName(),
        "rootDir" to container.getRootDir()?.path,
        "screenSize" to container.getScreenSize(),
        "envVars" to container.getEnvVars(),
        "graphicsDriver" to container.getGraphicsDriver(),
        "graphicsDriverConfig" to container.getGraphicsDriverConfig(),
        "dxwrapper" to container.getDXWrapper(),
        "dxwrapperConfig" to container.getDXWrapperConfig(),
        "audioDriver" to container.getAudioDriver(),
        "wincomponents" to container.getWinComponents(),
        "drives" to container.getDrives(),
        "wineVersion" to container.getWineVersion(),
        "lcAll" to container.getLC_ALL(),
        "emulator" to container.getEmulator(),
        "box64Preset" to container.getBox64Preset(),
        "box64Version" to container.getBox64Version(),
        "fexcorePreset" to container.getFEXCorePreset(),
        "fexcoreVersion" to container.getFEXCoreVersion(),
        "cpuList" to container.getCPUList(),
        "cpuListWoW64" to container.getCPUListWoW64(),
        "syncCpuTopology" to container.isSyncCpuTopology(),
        "showFPS" to container.isShowFPS(),
        "fullscreenStretched" to container.isFullscreenStretched(),
        "inputType" to container.getInputType(),
        "startupSelection" to container.getStartupSelection().toInt(),
        "rendererNative" to container.isRendererNative(),
        "useDisplayX" to container.getUseDisplayX(),
        "trueDisplayX" to container.getTrueDisplayX(),
        "surfaceFormat" to container.getSurfaceFormat(),
        "rendererPresentMode" to container.getRendererPresentMode(),
        "rendererDriverId" to container.getRendererDriverId(),
        "rendererFilterMode" to container.getRendererFilterMode(),
        "rendererSwapRB" to container.getRendererSwapRB(),
        "displayXPresentMode" to container.getDisplayXPresentMode(),
        "displayXDynamicRange" to container.getDisplayXDynamicRange(),
        "desktopTheme" to container.getDesktopTheme(),
        "midiSoundFont" to container.getMIDISoundFont()
    )

    private fun resolveContainer(app: Context, args: Map<String, Any?>): Container {
        val manager = ContainerManager(app)
        val rawId = args["id"]
        if (rawId != null) {
            val id = TermuxCliCore.toIntValue(rawId, "id")
            return manager.getContainerById(id) ?: throw CliError("container not found: $id")
        }
        val rawName = args["name"] ?: throw CliError("id or name is required")
        val name = (rawName as? String)?.trim() ?: throw CliError("name must be a string")
        if (name.isEmpty()) throw CliError("name must not be empty")
        val matches = manager.getContainers().filter { it.getName() == name }
            .ifEmpty { manager.getContainers().filter { it.getName().equals(name, ignoreCase = true) } }
        return when (matches.size) {
            0 -> throw CliError("container not found: $name")
            1 -> matches[0]
            else -> throw CliError("several containers are named \"$name\"; use id")
        }
    }

    private fun containersList(app: Context): List<Map<String, Any?>> =
        ContainerManager(app).getContainers().sortedBy { it.id }.map { containerObject(it) }

    private fun containersGet(app: Context, args: Map<String, Any?>): Map<String, Any?> =
        containerObject(resolveContainer(app, args))

    private fun containersSet(app: Context, args: Map<String, Any?>): CommandResult {
        val rawValues = args["values"] as? Map<*, *> ?: throw CliError("values object is required")
        if (rawValues.isEmpty()) throw CliError("values must not be empty")
        synchronized(LOCK) {
            val container = resolveContainer(app, args)
            for ((rawKey, value) in rawValues) {
                val key = rawKey as? String ?: throw CliError("setting names must be strings")
                if (value == null) throw CliError("null is not supported for $key")
                applyContainerValue(app, container, key, value)
            }
            container.saveData()
            return CommandResult(containerObject(container))
        }
    }

    private fun containerString(value: Any?, key: String): String = when (value) {
        is String -> value
        is Number -> value.toString()
        else -> throw CliError("$key must be a string")
    }

    private fun containerBool(value: Any?, key: String): Boolean = when (value) {
        is Boolean -> value
        is String -> when (value.trim().lowercase()) {
            "1", "true", "yes", "on" -> true
            "0", "false", "no", "off" -> false
            else -> throw CliError("$key must be true or false")
        }
        is Number -> when (value.toInt()) {
            0 -> false
            1 -> true
            else -> throw CliError("$key must be true or false")
        }
        else -> throw CliError("$key must be true or false")
    }

    private fun applyContainerValue(app: Context, container: Container, key: String, value: Any?) {
        when (key) {
            "screenSize" -> {
                val text = containerString(value, key)
                if (!Regex("""\d{2,5}x\d{2,5}""").matches(text))
                    throw CliError("screenSize must look like 1280x720")
                container.setScreenSize(text)
            }
            "envVars" -> container.setEnvVars(containerString(value, key))
            "graphicsDriver" -> container.setGraphicsDriver(containerString(value, key))
            "graphicsDriverConfig" -> container.setGraphicsDriverConfig(containerString(value, key))
            "dxwrapper" -> container.setDXWrapper(containerString(value, key))
            "dxwrapperConfig" -> container.setDXWrapperConfig(containerString(value, key))
            "audioDriver" -> container.setAudioDriver(containerString(value, key))
            "wincomponents" -> container.setWinComponents(containerString(value, key))
            "lcAll", "lc_all" -> container.setLC_ALL(containerString(value, key))
            "emulator" -> {
                val text = containerString(value, key)
                container.setEmulator(
                    when {
                        text.equals("FEXCore", ignoreCase = true) -> "FEXCore"
                        text.equals("Box64", ignoreCase = true) || text.equals("WOWBox64", ignoreCase = true) -> "Box64"
                        else -> throw CliError("emulator must be Box64, WOWBox64 or FEXCore")
                    }
                )
            }
            "box64Preset" -> {
                val text = containerString(value, key)
                if (Box64PresetManager.getPreset("box64", app, text) == null)
                    throw CliError("unknown box64Preset: $text")
                container.setBox64Preset(text)
            }
            "fexcorePreset" -> {
                val text = containerString(value, key)
                if (FEXCorePresetManager.getPreset(app, text) == null)
                    throw CliError("unknown fexcorePreset: $text")
                container.setFEXCorePreset(text)
            }
            "showFPS" -> container.setShowFPS(containerBool(value, key))
            "fullscreenStretched" -> container.setFullscreenStretched(containerBool(value, key))
            "rendererNative" -> container.setRendererNative(containerBool(value, key))
            "useDisplayX" -> container.setUseDisplayX(containerBool(value, key))
            "trueDisplayX" -> container.setTrueDisplayX(containerBool(value, key))
            "surfaceFormat" -> {
                val text = containerString(value, key).lowercase()
                if (text != "rgba8" && text != "bgra8") throw CliError("surfaceFormat must be rgba8 or bgra8")
                container.setSurfaceFormat(text)
            }
            "rendererPresentMode" -> container.setRendererPresentMode(containerString(value, key))
            "rendererDriverId" -> container.setRendererDriverId(containerString(value, key))
            "rendererFilterMode" -> container.setRendererFilterMode(TermuxCliCore.toIntValue(value, key))
            "rendererSwapRB" -> container.setRendererSwapRB(containerBool(value, key))
            "displayXPresentMode" -> {
                val text = containerString(value, key).lowercase()
                if (text != "auto" && text != "fifo" && text != "mailbox")
                    throw CliError("displayXPresentMode must be auto, fifo or mailbox")
                container.setDisplayXPresentMode(text)
            }
            "displayXDynamicRange" -> {
                val text = containerString(value, key).lowercase()
                if (text != "sdr" && text != "hdr") throw CliError("displayXDynamicRange must be sdr or hdr")
                container.setDisplayXDynamicRange(text)
            }
            "cpuList" -> container.setCPUList(containerString(value, key))
            "cpuListWoW64" -> container.setCPUListWoW64(containerString(value, key))
            "syncCpuTopology" -> container.setSyncCpuTopology(containerBool(value, key))
            "midiSoundFont" -> container.setMidiSoundFont(containerString(value, key))
            "desktopTheme" -> container.setDesktopTheme(containerString(value, key))
            "inputType" -> container.setInputType(TermuxCliCore.toIntValue(value, key))
            "startupSelection" -> {
                val selection = TermuxCliCore.toIntValue(value, key)
                if (selection !in 0..2) throw CliError("startupSelection must be 0, 1 or 2")
                container.setStartupSelection(selection.toByte())
            }
            else -> throw CliError("unsupported container setting: $key")
        }
    }

    // ---- suite ----

    private fun suiteStatus(app: Context): Map<String, Any?> {
        val dataDir = SuiteLoader.dataDir(app)
        val runFile = File(dataDir, "run.json")
        val run = if (runFile.isFile) {
            val text = try { runFile.readText() } catch (e: IOException) {
                throw CliError("cannot read run.json: ${e.message}")
            }
            TermuxCliCore.summarizeRun(text)
        } else null
        return linkedMapOf(
            "run" to run,
            "cliRequest" to TermuxCliCore.cliRequestInfo(dataDir)
        )
    }

    private fun suiteStart(app: Context, args: Map<String, Any?>): CommandResult {
        val selectors = TermuxCliCore.parseStartGames(args)
        val options = TermuxCliCore.parseRunOptions(args)
        synchronized(LOCK) {
            if (!SuiteLoader.isEnabled(app))
                throw CliError("Compatibility test mode (test_lab) is off; enable it with settings.set")
            val installed = SuiteLoader.install(app).installed()
                ?: throw CliError("the test suite is not installed; download it in Settings -> Compatibility test mode")

            val shortcuts = allShortcuts(app)
            val resolved = ArrayList<SuiteGame>()
            val unknown = ArrayList<String>()
            for (selector in selectors) {
                val shortcut = findShortcut(shortcuts, selector)
                if (shortcut == null) {
                    when (selector) {
                        is GameSelector.ByName -> unknown.add(selector.name)
                        is GameSelector.ByPath -> unknown.add("${selector.shortcutPath} (container ${selector.containerId})")
                    }
                    continue
                }
                val game = SuiteGame(shortcut.name, shortcut.file.path, shortcut.container.id)
                if (resolved.none { it.shortcutPath == game.shortcutPath && it.containerId == game.containerId })
                    resolved.add(game)
            }
            if (unknown.isNotEmpty()) throw CliError("unknown game(s): " + unknown.joinToString(", "))
            if (resolved.isEmpty()) throw CliError("no games to test")

            val id = TermuxCliCore.requestId()
            val request = TermuxCliCore.buildSuiteRequest(id, resolved, options)
            val dataDir = SuiteLoader.dataDir(app)
            if (!dataDir.isDirectory && !dataDir.mkdirs()) throw CliError("cannot create ${dataDir.path}")
            // A new request replaces the markers of the previous one. The stop marker is left to
            // the suite: RunController.create/RunStore.delete clears it when a new run starts,
            // so a pending stop of an active run is not lost here.
            File(dataDir, TermuxCliCore.SUITE_ERROR).delete()
            File(dataDir, TermuxCliCore.SUITE_DONE).delete()
            val target = File(dataDir, TermuxCliCore.SUITE_REQUEST)
            val tmp = File(dataDir, "${TermuxCliCore.SUITE_REQUEST}.tmp")
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(request.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw IOException("cannot replace ${target.path}")
                }
            } catch (e: IOException) {
                tmp.delete()
                throw CliError("cannot write ${target.path}: ${e.message}")
            }

            // Android silently drops background activity starts; only claim success when one can work.
            // Otherwise the client opens the screen with `am start` (the MainActivity extra).
            var launched = false
            if (TermuxCli.canStartActivity(app)) try {
                app.startActivity(Intent(app, SuiteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                launched = true
            } catch (e: Exception) {
                launched = false
            }
            val result = linkedMapOf(
                "requestId" to id,
                "games" to resolved.map {
                    linkedMapOf("name" to it.name, "shortcutPath" to it.shortcutPath, "containerId" to it.containerId)
                },
                "options" to linkedMapOf(
                    "minutes" to options.minutes,
                    "tries" to options.tries,
                    "afterMovie" to options.afterMovie,
                    "dimScreen" to options.dimScreen
                ),
                "launched" to launched,
                "launchHint" to "am start -n ${app.packageName}/.MainActivity --ez vncli_open_suite true",
                "requestPath" to target.path
            )
            return CommandResult(result)
        }
    }

    private fun suiteStop(app: Context): CommandResult {
        val dataDir = SuiteLoader.dataDir(app)
        synchronized(LOCK) {
            try {
                if (!dataDir.isDirectory && !dataDir.mkdirs()) throw IOException("cannot create ${dataDir.path}")
                val marker = File(dataDir, TermuxCliCore.SUITE_STOP)
                if (!marker.exists() && !marker.createNewFile()) throw IOException("cannot create ${marker.path}")
            } catch (e: IOException) {
                throw CliError("cannot request stop: ${e.message}")
            }
        }
        return CommandResult(linkedMapOf("stopRequested" to true))
    }

    private fun runDirs(app: Context): List<File> =
        File(SuiteLoader.dataDir(app), "runs")
            .listFiles { file -> file.isDirectory }.orEmpty()
            .sortedByDescending { it.name }

    private fun suiteRuns(app: Context, args: Map<String, Any?>): List<Map<String, Any?>> {
        val id = TermuxCliCore.optionalString(args, "id")
        val dirs = runDirs(app)
        val selected = if (id == null) dirs else listOf(
            dirs.firstOrNull { it.name == id } ?: throw CliError("run not found: $id")
        )
        return selected.map {
            linkedMapOf(
                "id" to it.name,
                "path" to it.path,
                "report" to File(it, "report.json").isFile,
                "mtime" to it.lastModified()
            )
        }
    }

    private fun suitePull(app: Context, args: Map<String, Any?>): String {
        val id = TermuxCliCore.optionalString(args, "id")
        synchronized(LOCK) {
            val dirs = runDirs(app)
            val source = if (id != null) {
                dirs.firstOrNull { it.name == id } ?: throw CliError("run not found: $id")
            } else {
                dirs.firstOrNull() ?: throw CliError("no test runs found")
            }
            val destination = File(TermuxCli.cliOutputDir("runs"), source.name)
            copyDirectoryAtomically(source, destination)
            return destination.path
        }
    }

    // ---- logs ----

    private fun logsList(app: Context, args: Map<String, Any?>): Map<String, Any?> {
        val game = TermuxCliCore.optionalString(args, "game")
        val root = LogView.getLogsRoot(app)
        val folders: List<File> = if (game != null) {
            val folder = File(root, LogView.folderFor(game))
            if (folder.isDirectory) listOf(folder) else emptyList()
        } else {
            root.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }
        }
        val folderObjects = folders.map { folder ->
            val files = folder.listFiles { file -> file.isFile }.orEmpty().sortedBy { it.name }.map { file ->
                linkedMapOf(
                    "name" to file.name,
                    "size" to file.length(),
                    "mtime" to file.lastModified()
                )
            }
            linkedMapOf("name" to folder.name, "path" to folder.path, "files" to files)
        }
        return linkedMapOf("root" to root.path, "folders" to folderObjects)
    }

    private fun logsPull(app: Context, args: Map<String, Any?>): String {
        val game = TermuxCliCore.optionalString(args, "game")
        val root = LogView.getLogsRoot(app)
        val destRoot = TermuxCli.cliOutputDir("logs")
        synchronized(LOCK) {
            if (game != null) {
                val folder = File(root, LogView.folderFor(game))
                if (!folder.isDirectory) throw CliError("log folder not found: ${folder.name}")
                val destination = File(destRoot, folder.name)
                if (!samePath(folder, destination)) {
                    if (isUnder(destination, folder)) throw CliError("logs destination is inside its source")
                    copyDirectoryAtomically(folder, destination)
                }
                return destination.path
            }
            val folders = root.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }
            if (!destRoot.isDirectory && !destRoot.mkdirs()) throw CliError("cannot create ${destRoot.path}")
            for (folder in folders) {
                val destination = File(destRoot, folder.name)
                if (samePath(folder, destination)) continue
                if (isUnder(destination, folder)) throw CliError("logs destination is inside its source")
                copyDirectoryAtomically(folder, destination)
            }
            return destRoot.path
        }
    }

    // ---- game launch / app restart ----

    private fun gameLaunch(app: Context, args: Map<String, Any?>): Map<String, Any?> {
        val selector = TermuxCliCore.parseGameSelector(args)
        val shortcut = resolveShortcut(app, selector)
        val disableXinput = shortcut.getExtra("disableXinput", "0")
        val nativeRendering = shortcut.getRendererNative()
        val intent = Intent(app, XServerDisplayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("container_id", shortcut.container.id)
            putExtra("shortcut_path", shortcut.file.path)
            putExtra("shortcut_name", shortcut.name)
            putExtra("disableXinput", disableXinput)
            putExtra("native_rendering", nativeRendering)
        }
        var launched = false
        if (TermuxCli.canStartActivity(app)) try {
            app.startActivity(intent)
            launched = true
        } catch (e: Exception) {
            launched = false
        }
        val extras = linkedMapOf<String, Any?>(
            "container_id" to shortcut.container.id,
            "shortcut_path" to shortcut.file.path,
            "shortcut_name" to shortcut.name,
            "disableXinput" to disableXinput,
            "native_rendering" to nativeRendering
        )
        val command = amStartCommand(app, "com.winlator.cmod.XServerDisplayActivity", extras)
        val note = if (launched) "started; if the game did not open, run: $command"
        else "could not start from the background; run: $command"
        return linkedMapOf(
            "launched" to launched,
            "note" to note,
            "extras" to extras,
            "command" to command
        )
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun amStartCommand(app: Context, component: String, extras: Map<String, Any?>): String {
        val builder = StringBuilder("am start -n ").append(app.packageName).append("/").append(component)
        for ((key, value) in extras) {
            when (value) {
                is Boolean -> builder.append(" --ez ").append(key).append(' ').append(value)
                is Number -> builder.append(" --ei ").append(key).append(' ').append(value)
                else -> builder.append(" --es ").append(key).append(' ').append(shellQuote(value.toString()))
            }
        }
        return builder.toString()
    }

    private fun appRestart(app: Context): CommandResult {
        val after: () -> Unit = {
            Thread({
                try { Thread.sleep(300) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
                try {
                    AppUtils.restartApplication(app)
                } catch (e: Exception) {
                    Log.w(TAG, "restart failed: ${e.javaClass.simpleName}")
                }
            }, "TermuxCliRestart").apply { isDaemon = true }.start()
        }
        return CommandResult("restarting", after)
    }

    // ---- file copy helpers ----

    private fun isUnder(child: File, parent: File): Boolean = try {
        val c = child.canonicalPath
        val p = parent.canonicalPath
        c == p || c.startsWith(p + File.separator)
    } catch (e: IOException) {
        false
    }

    private fun samePath(a: File, b: File): Boolean = try {
        a.canonicalPath == b.canonicalPath
    } catch (e: IOException) {
        a.absolutePath == b.absolutePath
    }

    /** Copies [source] to [dest] through a temp sibling and replaces [dest] only on success. */
    private fun copyDirectoryAtomically(source: File, dest: File) {
        if (!source.isDirectory) throw CliError("not a directory: ${source.path}")
        val parent = dest.parentFile ?: throw CliError("bad destination: ${dest.path}")
        if (!parent.isDirectory && !parent.mkdirs()) throw CliError("cannot create ${parent.path}")
        val temp = File(parent, ".${dest.name}.tmp-${System.nanoTime()}")
        try {
            copyRecursive(source, temp)
            if (dest.exists() && !dest.deleteRecursively()) throw CliError("cannot replace ${dest.path}")
            if (!temp.renameTo(dest)) throw CliError("cannot move copy to ${dest.path}")
        } catch (e: CliError) {
            temp.deleteRecursively()
            throw e
        } catch (e: IOException) {
            temp.deleteRecursively()
            throw CliError("copy failed: ${e.message}")
        } catch (e: SecurityException) {
            temp.deleteRecursively()
            throw CliError("copy failed (permission): ${e.message}")
        }
    }

    @Throws(IOException::class)
    private fun copyRecursive(source: File, dest: File) {
        try {
            if (Files.isSymbolicLink(source.toPath())) return
        } catch (e: Exception) {
            // fall through and treat it like a regular file/directory
        }
        if (source.isDirectory) {
            if (!dest.isDirectory && !dest.mkdirs()) throw IOException("cannot create ${dest.path}")
            val children = source.listFiles() ?: throw IOException("cannot list ${source.path}")
            for (child in children) copyRecursive(child, File(dest, child.name))
        } else if (source.isFile) {
            dest.parentFile?.let { parent -> if (!parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create ${parent.path}") }
            source.inputStream().use { input ->
                dest.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                    }
                }
            }
        }
    }
}
