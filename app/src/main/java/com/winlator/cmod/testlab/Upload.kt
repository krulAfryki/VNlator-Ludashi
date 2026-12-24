package com.winlator.cmod.testlab

import com.winlator.cmod.core.VnLogText
import java.net.URLEncoder

/**
 * The upload of a run: GitHub's "new file" page of the public data branch, filled in. Nothing is sent by this code:
 * the user opens the page in the browser and commits it there. No paths, user names or logs go into it.
 */
object Upload {
    /** Longer addresses are refused by GitHub and some browsers. */
    const val MAX_URL = 7000

    data class Part(val fileName: String, val json: String, val url: String)

    private val USER_DIR = Regex("""(?i)\b(users|home)[\\/][^\\/\s"']+""")
    private val PATH = Regex("""(?i)(?:[a-z]:[\\/]|/(?:storage|data|sdcard|mnt)/)(?:[^\\/:*?"<>|\n]*[\\/])*""")

    /** One line without paths (only the last name stays), e-mail addresses or secrets. */
    fun scrub(text: String, max: Int = 160): String =
        cleanText(VnLogText.redact(PATH.replace(USER_DIR.replace(text, "$1/x"), "")), max)

    private fun compact(game: GameReport, level: Int): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>("title" to scrub(game.title, 80), "vndb" to game.vndb, "engine" to scrub(game.engine, 40),
            "exe" to game.exe.substringAfterLast('/').substringAfterLast('\\').take(60), "outcome" to game.outcome.name,
            "reason" to scrub(game.reason, if (level == 0) 160 else 60), "stage" to game.stage.name,
            "starts" to game.starts, "seconds" to game.seconds, "moviesInFiles" to game.moviesInFiles.name)
        // Level 2 keeps only one movie, a bad one if there is one: that is what decides the movie answer.
        val movies = game.movies.sortedBy { it.verdict == MovieVerdict.PLAYED }.take(if (level == 0) 6 else if (level == 1) 2 else 1)
        out["movies"] = movies.map {
            linkedMapOf("name" to it.name.substringAfterLast('/').substringAfterLast('\\').take(40), "format" to it.format.take(20),
                "source" to it.source.take(12), "verdict" to it.verdict.name, "seconds" to Math.round(it.seconds))
        }
        if (level == 0) {
            out["setup"] = scrub(game.setup, 100)
            out["fps"] = linkedMapOf("avg" to Math.round(game.fpsAvg), "min" to Math.round(game.fpsMin))
            out["problems"] = game.problems.take(3).map { scrub(it, 100) }
        }
        return out
    }

    private fun body(report: TestReport, games: List<Map<String, Any?>>) = Json.write(linkedMapOf("schema" to TestReport.SCHEMA,
        "device" to linkedMapOf("model" to scrub(report.device.model, 40), "soc" to scrub(report.device.soc, 40),
            "gpu" to scrub(report.device.gpu, 40), "android" to scrub(report.device.android, 20)),
        "app" to linkedMapOf("build" to report.app.build, "commit" to report.app.commit.take(12), "patches" to report.app.patches.take(40)),
        "started" to report.started, "ended" to report.ended, "games" to games))

    private fun url(name: String, json: String) =
        "https://github.com/${CompatSync.REPO}/new/${CompatSync.BRANCH}/reports?filename=" + URLEncoder.encode(name, "UTF-8") +
            "&value=" + URLEncoder.encode(json, "UTF-8").replace("+", "%20")

    private fun fileName(report: TestReport, part: Int): String {
        val time = report.started.take(19).filter { it.isDigit() || it == '-' || it == 'T' }
        val device = report.device.model.filter { it.code < 128 && (it.isLetterOrDigit() || it == ' ' || it == '-') }
            .trim().replace(' ', '-').take(24).ifEmpty { "phone" }
        return "$time-$device${if (part > 0) "-$part" else ""}.json"
    }

    /** As few files as fit the address limit; games that were not tested are left out. */
    fun parts(report: TestReport): List<Part> {
        val games = report.games.filter { testStatus(it) != TestStatus.NOT_TESTED }
        val groups = ArrayList<List<Map<String, Any?>>>()
        var group = ArrayList<Map<String, Any?>>()
        fun fits(list: List<Map<String, Any?>>) = url(fileName(report, 99), body(report, list)).length <= MAX_URL
        for (game in games) {
            val entry = (0..2).asSequence().map { compact(game, it) }.firstOrNull { fits(listOf(it)) } ?: compact(game, 2)
            if (group.isNotEmpty() && !fits(group + entry)) {
                groups.add(group)
                group = ArrayList()
            }
            group.add(entry)
        }
        if (group.isNotEmpty()) groups.add(group)
        return groups.mapIndexed { i, list ->
            val name = fileName(report, if (groups.size > 1) i + 1 else 0)
            val json = body(report, list)
            Part(name, json, url(name, json))
        }
    }
}
