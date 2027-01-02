package com.winlator.cmod.cli

import com.winlator.cmod.testlab.Json
import java.io.File
import java.security.SecureRandom
import java.util.Locale

/**
 * Pure helpers of the local Termux automation CLI (no Android classes, host-testable):
 * request parsing/validation, response envelopes, settings whitelist, suite request file,
 * run.json summary, cli.json builder and the command list. The protocol itself is described
 * in TermuxCliServer.kt.
 */

/** A handled command error: becomes `{"ok":false,"error":"..."}`. */
class CliError(message: String) : Exception(message)

data class CommandRequest(val cmd: String, val args: Map<String, Any?>)

/** A game shortcut resolved for a suite request. */
data class SuiteGame(val name: String, val shortcutPath: String, val containerId: Int)

/** Options of a suite run, in the same shape as cli-request.json / the CLI API. */
data class RunOptions(
    val minutes: Int = 10,
    val tries: Int = 3,
    val afterMovie: String = "NEXT_GAME",
    val dimScreen: Boolean = false
)

/** How a game is named in the CLI arguments: by shortcut name or by path + container. */
sealed interface GameSelector {
    data class ByName(val name: String) : GameSelector
    data class ByPath(val shortcutPath: String, val containerId: Int, val name: String?) : GameSelector
}

object TermuxCliCore {
    const val DEFAULT_PORT = 47653
    const val MAX_BODY = 64 * 1024

    const val PREF = "termux_cli"
    const val PREF_PORT = "termux_cli_port"
    const val PREF_TOKEN = "termux_cli_token"

    const val SERVICE_ID = "vnlator-termux-cli"
    const val PROTOCOL = 1

    /** Files of the suite protocol in files/testlab. */
    const val SUITE_REQUEST = "cli-request.json"
    const val SUITE_ERROR = "cli-request.error"
    const val SUITE_DONE = "cli-request.done"
    const val SUITE_STOP = "stop"

    /** The only preferences settings.get/settings.set can read or change (all booleans, default false). */
    val SETTINGS = listOf(
        "termux_cli",
        "test_lab",
        "enable_vn_full_debug",
        "enable_winlator_logs",
        "enable_box64_logs",
        "enable_wine_debug",
        "enable_vn_perf_log"
    )
    val SETTINGS_SET: Set<String> = SETTINGS.toSet()

    /** Command name to argument summary, also returned by `help`. */
    val HELP: Map<String, String> = linkedMapOf(
        "ping" to "no args: build/commit, patches, wowbox, suiteEnabled, suiteInstalled, termuxCli, port, package version",
        "help" to "no args: this command list",
        "settings.get" to """{"keys":[optional list of whitelisted switches]}""",
        "settings.set" to """{"values":{"switch":true|false|null}} (switches: ${SETTINGS.joinToString(", ")})""",
        "updates.wine" to "no args: download newest Wine patches + VN Probe (network, github.com)",
        "updates.wowbox" to "no args: download newest WoWBox64 (network, github.com)",
        "updates.all" to "no args: both of the above, like the Settings update button",
        "games.list" to """{"name":optional exact name filter} -> shortcuts""",
        "games.get" to """{"name":"..."} or {"shortcutPath":"...","containerId":1}""",
        "games.set" to """{"name":... or shortcutPath+containerId, "extras":{"key":"value"|null}} (null removes)""",
        "containers.list" to "no args -> containers",
        "containers.get" to """{"id":1} or {"name":"..."}""",
        "containers.set" to """{"id":1 or "name":..., "values":{"screenSize":"1600x900", ...}}""",
        "suite.status" to "no args: run.json summary and latest cli-request error/done",
        "suite.start" to """{"games":["Name"|{"name","shortcutPath","containerId"}],"options":{"minutes":10,"tries":3,"afterMovie":"NEXT_GAME"|"GO_ON","dimScreen":false}}""",
        "suite.stop" to "no args: writes the stop marker for the suite",
        "suite.runs" to """{"id":optional run id}: run folders, report.json and mtime""",
        "suite.pull" to """{"id":optional run id}: copy a run folder to Download/VNlator/cli/runs/<id>/""",
        "logs.list" to """{"game":optional game name}: log folders and files under the logs root""",
        "logs.pull" to """{"game":optional game name}: copy log folder(s) to Download/VNlator/cli/logs/""",
        "game.launch" to """{"name":...} or {"shortcutPath":...,"containerId":...}: start the game (am start fallback in result)""",
        "app.restart" to "no args: restart the app process"
    )

    /** Parses `{"cmd":"...","args":{...}}`; throws [CliError] for a malformed request. */
    fun parseCommand(body: String): CommandRequest {
        val value = try { Json.parse(body) } catch (e: Json.Error) { throw CliError("bad JSON: ${e.message}") }
        val map = value as? Map<*, *> ?: throw CliError("request must be a JSON object")
        val cmd = (map["cmd"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw CliError("cmd is required")
        val rawArgs = map["args"]
        val args: Map<String, Any?> = when (rawArgs) {
            null -> emptyMap()
            is Map<*, *> -> {
                val out = LinkedHashMap<String, Any?>()
                for ((key, item) in rawArgs) out[key.toString()] = item
                out
            }
            else -> throw CliError("args must be an object")
        }
        return CommandRequest(cmd, args)
    }

    fun ok(result: Any?): String = Json.write(linkedMapOf("ok" to true, "result" to result))

    fun error(message: String): String = Json.write(linkedMapOf("ok" to false, "error" to message))

    /** A non-blank string argument or [CliError]. */
    fun requireString(args: Map<String, Any?>, key: String): String {
        val value = args[key] as? String ?: throw CliError("$key is required (string)")
        if (value.isBlank()) throw CliError("$key must not be empty")
        return value
    }

    /** An optional non-blank string argument; null when absent, [CliError] for another type. */
    fun optionalString(args: Map<String, Any?>, key: String): String? {
        val value = args[key] ?: return null
        val text = value as? String ?: throw CliError("$key must be a string")
        if (text.isBlank()) throw CliError("$key must not be empty")
        return text
    }

    /** Converts a JSON number or numeric string to an integer; booleans and fractions are rejected. */
    fun toIntValue(value: Any?, key: String): Int {
        when (value) {
            is Boolean -> throw CliError("$key must be an integer")
            is Number -> {
                val d = value.toDouble()
                if (d.isNaN() || d.isInfinite() || d != Math.floor(d) || d < Int.MIN_VALUE || d > Int.MAX_VALUE)
                    throw CliError("$key must be an integer")
                return d.toInt()
            }
            is String -> return value.trim().toIntOrNull() ?: throw CliError("$key must be an integer")
            else -> throw CliError("$key must be an integer")
        }
    }

    /** Parses the optional `keys` argument of settings.get: requested whitelisted keys, or all. */
    fun settingsKeys(args: Map<String, Any?>): List<String> {
        val raw = args["keys"] ?: return SETTINGS
        val list = raw as? List<*> ?: throw CliError("keys must be an array of setting names")
        if (list.isEmpty()) return SETTINGS
        val out = ArrayList<String>()
        for (item in list) {
            val key = item as? String ?: throw CliError("keys must be strings")
            if (key !in SETTINGS_SET) throw CliError("unknown setting: $key")
            if (key !in out) out.add(key)
        }
        return out
    }

    /** Parses and validates the `values` argument of settings.set. A null value removes the preference. */
    fun settingsChanges(args: Map<String, Any?>): Map<String, Boolean?> {
        val raw = args["values"] as? Map<*, *> ?: throw CliError("values object is required")
        if (raw.isEmpty()) throw CliError("values must not be empty")
        val out = LinkedHashMap<String, Boolean?>()
        for ((rawKey, value) in raw) {
            val key = rawKey as? String ?: throw CliError("setting names must be strings")
            if (key !in SETTINGS_SET) throw CliError("unknown setting: $key")
            out[key] = when (value) {
                null -> null
                is Boolean -> value
                else -> throw CliError("setting $key must be true, false or null")
            }
        }
        return out
    }

    /** Parses a single-game selector (games.get/games.set/game.launch). */
    fun parseGameSelector(args: Map<String, Any?>): GameSelector {
        val rawPath = args["shortcutPath"]
        val rawContainer = args["containerId"]
        if (rawPath != null || rawContainer != null) {
            val path = rawPath as? String ?: throw CliError("shortcutPath must be a string")
            if (path.isBlank()) throw CliError("shortcutPath must not be empty")
            if (rawContainer == null) throw CliError("containerId is required with shortcutPath")
            val containerId = toIntValue(rawContainer, "containerId")
            val rawName = args["name"]
            if (rawName != null && rawName !is String) throw CliError("name must be a string")
            return GameSelector.ByPath(path, containerId, (rawName as? String)?.takeIf { it.isNotBlank() })
        }
        val rawName = args["name"] ?: throw CliError("name or shortcutPath+containerId is required")
        val name = (rawName as? String)?.trim() ?: throw CliError("name must be a string")
        if (name.isEmpty()) throw CliError("name must not be empty")
        return GameSelector.ByName(name)
    }

    /** Parses the `games` argument of suite.start: names and/or `{name, shortcutPath, containerId}` objects. */
    fun parseStartGames(args: Map<String, Any?>): List<GameSelector> {
        val raw = args["games"] as? List<*> ?: throw CliError("games array is required")
        if (raw.isEmpty()) throw CliError("games must not be empty")
        return raw.mapIndexed { index, item ->
            when (item) {
                is String -> {
                    val name = item.trim()
                    if (name.isEmpty()) throw CliError("games[$index] is empty")
                    GameSelector.ByName(name)
                }
                is Map<*, *> -> {
                    val map = LinkedHashMap<String, Any?>()
                    for ((key, value) in item) map[key.toString()] = value
                    try {
                        parseGameSelector(map)
                    } catch (e: CliError) {
                        throw CliError("games[$index]: ${e.message}")
                    }
                }
                else -> throw CliError("games[$index] must be a game name or an object with shortcutPath and containerId")
            }
        }
    }

    /** Parses the optional `options` argument of suite.start and validates the ranges the suite supports. */
    fun parseRunOptions(args: Map<String, Any?>): RunOptions {
        val raw = args["options"] ?: return RunOptions()
        val map = raw as? Map<*, *> ?: throw CliError("options must be an object")
        val minutes = map["minutes"]?.let { toIntValue(it, "options.minutes") } ?: 10
        val tries = map["tries"]?.let { toIntValue(it, "options.tries") } ?: 3
        if (minutes !in 1..240) throw CliError("options.minutes must be between 1 and 240")
        if (tries !in 1..3) throw CliError("options.tries must be between 1 and 3")
        val afterMovie = when (val value = map["afterMovie"]) {
            null -> "NEXT_GAME"
            is String -> value.trim().uppercase(Locale.ROOT).also {
                if (it != "NEXT_GAME" && it != "GO_ON") throw CliError("options.afterMovie must be NEXT_GAME or GO_ON")
            }
            else -> throw CliError("options.afterMovie must be NEXT_GAME or GO_ON")
        }
        val dim = map["dimScreen"]
        val dimScreen = when (dim) {
            null -> false
            is Boolean -> dim
            else -> throw CliError("options.dimScreen must be true or false")
        }
        return RunOptions(minutes, tries, afterMovie, dimScreen)
    }

    /** Request id: `<millis>-<6 hex digits>`. */
    fun requestId(now: Long = System.currentTimeMillis(), random: Int = SecureRandom().nextInt(0x1000000)): String =
        "$now-${(random and 0xFFFFFF).toString(16).padStart(6, '0')}"

    /**
     * The exact content of files/testlab/cli-request.json consumed by the suite's TestScreen:
     * `{"schema":1,"id":"...","games":[{"name":"...","shortcutPath":"...","containerId":1}],"options":{"minutes":10,"tries":3,"afterMovie":"NEXT_GAME","dimScreen":false}}`
     */
    fun buildSuiteRequest(id: String, games: List<SuiteGame>, options: RunOptions): String =
        Json.write(linkedMapOf(
            "schema" to 1,
            "id" to id,
            "games" to games.map {
                linkedMapOf("name" to it.name, "shortcutPath" to it.shortcutPath, "containerId" to it.containerId)
            },
            "options" to linkedMapOf(
                "minutes" to options.minutes,
                "tries" to options.tries,
                "afterMovie" to options.afterMovie,
                "dimScreen" to options.dimScreen
            )
        ))

    /**
     * Summarises files/testlab/run.json (format of the suite's TestRun.toJson) for suite.status.
     * Throws [CliError] when the file is not a run object.
     */
    fun summarizeRun(text: String): Map<String, Any?> {
        val root = try {
            Json.parse(text) as? Map<*, *>
        } catch (e: Json.Error) {
            throw CliError("cannot read run.json: ${e.message}")
        } ?: throw CliError("cannot read run.json: not an object")

        val optionsRaw = root["options"] as? Map<*, *>
        val gamesRaw = (root["games"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
        val games: List<Map<String, Any?>> = gamesRaw.map { game ->
            val best = game["best"] as? Map<*, *>
            linkedMapOf(
                "name" to ((game["name"] as? String) ?: ""),
                "shortcutPath" to ((game["shortcut"] as? String) ?: ""),
                "containerId" to ((game["container"] as? Number)?.toInt() ?: 0),
                "state" to ((game["state"] as? String) ?: ""),
                "attempts" to ((game["attempts"] as? Number)?.toInt() ?: 0),
                "setup" to ((game["setup"] as? String) ?: ""),
                "outcome" to ((best?.get("outcome") as? String) ?: "NOT_TESTED"),
                "reason" to ((best?.get("reason") as? String) ?: "")
            )
        }
        val finished = root["finished"] == true
        val stopped = root["stopped"] == true
        val active = !finished && !stopped
        val current = games.firstOrNull { it["state"] == "RUNNING" }?.get("name") as? String
        val next = if (!active) null else {
            (games.firstOrNull { it["state"] == "RETRY" } ?: games.firstOrNull { it["state"] == "PENDING" })?.get("name") as? String
        }
        val options = linkedMapOf(
            "minutes" to ((optionsRaw?.get("minutes") as? Number)?.toInt() ?: 10),
            "tries" to ((optionsRaw?.get("tries") as? Number)?.toInt() ?: 3),
            "afterMovie" to ((optionsRaw?.get("afterMovie") as? String) ?: "NEXT_GAME"),
            "dimScreen" to ((optionsRaw?.get("dimScreen") ?: optionsRaw?.get("dim")) == true)
        )
        return linkedMapOf(
            "id" to ((root["id"] as? String) ?: ""),
            "active" to active,
            "finished" to finished,
            "stopped" to stopped,
            "stopReason" to ((root["stopReason"] as? String) ?: ""),
            "startedAt" to ((root["startedAt"] as? Number)?.toLong() ?: 0L),
            "endedAt" to ((root["endedAt"] as? Number)?.toLong() ?: 0L),
            "options" to options,
            "done" to games.count { it["state"] == "DONE" },
            "total" to games.size,
            "current" to current,
            "next" to next,
            "games" to games
        )
    }

    /** Latest suite-consumption markers (`cli-request.error` / `cli-request.done`), if present. */
    fun cliRequestInfo(dir: File): Map<String, Any?> {
        fun read(name: String): Pair<String?, Long?> {
            val file = File(dir, name)
            if (!file.isFile) return Pair(null, null)
            val text = try {
                file.inputStream().use { input ->
                    val buf = ByteArray(4096)
                    val n = input.read(buf)
                    if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8).trim()
                }
            } catch (e: Exception) {
                ""
            }
            return Pair(text, file.lastModified())
        }
        val error = read(SUITE_ERROR)
        val done = read(SUITE_DONE)
        val doneRunId = done.first?.let { text ->
            try {
                ((Json.parse(text) as? Map<*, *>)?.get("runId") as? String)?.takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
        return linkedMapOf(
            "pending" to File(dir, SUITE_REQUEST).isFile,
            "error" to error.first,
            "errorAt" to error.second,
            "done" to done.first,
            "doneAt" to done.second,
            "doneRunId" to doneRunId
        )
    }

    /** The contents of Download/VNlator/cli.json written by the service on start. */
    fun buildInfoJson(
        port: Int,
        token: String,
        packageName: String,
        build: String,
        commit: String,
        patches: String,
        startedAt: Long
    ): String = Json.write(linkedMapOf(
        "schema" to 1,
        "port" to port,
        "token" to token,
        "package" to packageName,
        "build" to build,
        "commit" to commit,
        "patches" to patches,
        "startedAt" to startedAt
    ))
}
