package com.winlator.cmod.testlab

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One HTTP answer; [body] is null unless [code] is 200 and the body was within the limit. */
class HttpAnswer(val code: Int, val etag: String = "", val body: ByteArray? = null)

/**
 * Keeps a copy of the public list (repository VNlator-Compatibility-list) in [dir]: tested.json and reports/. Everybody
 * reads it without login or token; only CompatPublisher writes it, with the owner's key.
 * Only fixed GitHub addresses are asked; names from the listing are checked before they are used.
 */
class CompatSync(private val dir: File, private val fetch: (url: String, etag: String, limit: Int) -> HttpAnswer = ::httpGet,
                 private val clock: () -> Long = System::currentTimeMillis) {

    companion object {
        const val REPO = "krulAfryki/VNlator-Compatibility-list"
        const val BRANCH = "main"
        private const val HOUR = 60L * 60 * 1000
        /** raw.githubusercontent.com serves the old file for some minutes after a commit. */
        private const val SETTLE = 10L * 60 * 1000
        private const val MAX_TESTED = 1 shl 20
        private const val MAX_LISTING = 2 shl 20
        private const val MAX_REPORT = 256 * 1024
        private const val MAX_REPORTS = 100
        /** Downloads per refresh: unauthenticated GitHub allows few requests an hour. */
        private const val MAX_NEW = 40
        private val NAME = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{0,120}\.json""")

        fun httpGet(url: String, etag: String, limit: Int): HttpAnswer {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "VNnlator")
                if (url.startsWith("https://api.github.com/")) connection.setRequestProperty("Accept", "application/vnd.github+json")
                if (etag.isNotEmpty()) connection.setRequestProperty("If-None-Match", etag)
                val code = connection.responseCode
                if (code != 200) return HttpAnswer(code)
                val out = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > limit) return HttpAnswer(code)
                        out.write(buffer, 0, n)
                    }
                }
                return HttpAnswer(code, connection.getHeaderField("ETag").orEmpty(), out.toByteArray())
            } finally {
                connection.disconnect()
            }
        }
    }

    val tested = File(dir, "tested.json")
    val reports = File(dir, "reports")
    private val state = File(dir, "sync.json")

    private fun readState(): MutableMap<String, Any?> {
        val map = try { state.takeIf { it.isFile }?.let { Json.parse(it.readText()) as? Map<*, *> } } catch (e: Exception) { null }
        return LinkedHashMap<String, Any?>().also { out -> map?.forEach { (k, v) -> out[k.toString()] = v } }
    }

    fun lastCheck(): Long = (readState()["checked"] as? Number)?.toLong() ?: 0L

    private fun put(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) throw IOException("cannot write ${file.name}")
    }

    /**
     * Downloads what changed; by itself at most once an hour, [force] for the refresh button. False when skipped.
     * Throws IOException with a short reason when the server cannot be asked; the old copy stays.
     */
    @Synchronized
    @Throws(IOException::class)
    fun refresh(force: Boolean = false): Boolean {
        val state = readState()
        val now = clock()
        val last = (state["checked"] as? Number)?.toLong() ?: 0L
        if (!force && now - last in 0 until HOUR) return false
        // Stored before the requests, so that an unreachable server is not asked again and again.
        state["checked"] = now
        dir.mkdirs()
        this.state.writeText(Json.write(state))
        try {
            fetchTested(state)
            fetchReports(state)
        } finally {
            this.state.writeText(Json.write(state))
        }
        return true
    }

    /** The owner wrote [bytes] as the new tested.json: it is the copy at once, and no older one replaces it. */
    @Synchronized
    fun written(bytes: ByteArray) {
        put(tested, bytes)
        val state = readState()
        state["testedTag"] = ""
        state["written"] = clock()
        this.state.writeText(Json.write(state))
    }

    private fun limited(code: Int) = IOException(
        if (code == 403 || code == 429) "GitHub allows only a few checks per hour from one address. Try again later." else "GitHub answered HTTP $code")

    private fun fetchTested(state: MutableMap<String, Any?>) {
        val written = (state["written"] as? Number)?.toLong() ?: 0L
        if (tested.isFile && clock() - written in 0 until SETTLE) return
        val etag = if (tested.isFile) state["testedTag"] as? String ?: "" else ""
        val answer = fetch("https://raw.githubusercontent.com/$REPO/$BRANCH/tested.json", etag, MAX_TESTED)
        when {
            answer.code == 304 -> {}
            answer.code == 200 && answer.body != null -> {
                // A broken file does not replace a good one.
                if (CompatData.parseTested(String(answer.body)).isNotEmpty()) {
                    put(tested, answer.body)
                    state["testedTag"] = answer.etag
                }
            }
            answer.code != 404 -> throw limited(answer.code)
        }
    }

    private fun fetchReports(state: MutableMap<String, Any?>) {
        val etag = state["listTag"] as? String ?: ""
        val answer = fetch("https://api.github.com/repos/$REPO/contents/reports?ref=$BRANCH", etag, MAX_LISTING)
        if (answer.code == 304 || answer.code == 404) return
        if (answer.code != 200 || answer.body == null) throw limited(answer.code)
        val list = try { Json.parse(String(answer.body)) as? List<*> } catch (e: Json.Error) { null }
            ?: throw IOException("Unreadable list of reports")
        // Names start with the date: the newest are last.
        val wanted = list.filterIsInstance<Map<*, *>>()
            .filter { it["type"] == "file" && NAME.matches(it["name"] as? String ?: "") && it.long("size") in 1..MAX_REPORT }
            .sortedByDescending { it["name"] as String }.take(MAX_REPORTS)
        val shas = state["shas"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val known = LinkedHashMap<String, Any?>()
        var fetched = 0
        var complete = true
        for (file in wanted) {
            val name = file["name"] as String
            val sha = file.str("sha", 64)
            val target = File(reports, name)
            if (target.isFile && shas[name] == sha) { known[name] = sha; continue }
            if (fetched >= MAX_NEW) { complete = false; continue }
            val report = fetch("https://raw.githubusercontent.com/$REPO/$BRANCH/reports/$name", "", MAX_REPORT)
            fetched++
            if (report.code == 200 && report.body != null) {
                put(target, report.body)
                known[name] = sha
            } else complete = false
        }
        reports.listFiles().orEmpty().filter { f -> wanted.none { it["name"] == f.name } }.forEach { it.delete() }
        state["shas"] = known
        // Ask for the full list again while something is still missing.
        state["listTag"] = if (complete) answer.etag else ""
    }

    /** Everything downloaded; [bundled] is the tested.json of the APK, used until one was downloaded. */
    fun entries(bundled: String, latest: String): List<CompatEntry> {
        val out = ArrayList<CompatEntry>()
        out.addAll(CompatData.parseTested(if (tested.isFile) tested.readText() else bundled, latest))
        for (file in reports.listFiles().orEmpty().sortedByDescending { it.name }) {
            if (file.length() > MAX_REPORT) continue
            val report = TestReport.fromJson(file.readText()) ?: continue
            out.addAll(CompatData.entries(report, CompatEntry.Source.SHARED, latest))
        }
        return out.take(CompatData.MAX_ENTRIES * 2)
    }
}
