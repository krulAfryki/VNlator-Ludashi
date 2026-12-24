package com.winlator.cmod.testlab

import com.winlator.cmod.suite.CompatResult
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Locale

/** Why the list could not be read or written. The message never holds anything that was sent. */
class CompatError(val kind: Kind, val code: Int = 0) : Exception("$kind $code") {
    enum class Kind { NO_KEY, BAD_KEY, NOT_ALLOWED, LIMIT, NETWORK, BAD_FILE, CONFLICT, GONE, LAST_ENTRY, SERVER }
}

/**
 * Writes the public compatibility list with the owner's key through GitHub's contents API: read with its sha, change,
 * write; when somebody else wrote in between, read again. Results that could not be sent wait in [queue].
 * Blocking, no Android code; one caller at a time (CompatOwner has one worker thread).
 */
class CompatPublisher(private val queue: File, private val base: String = "https://api.github.com",
                      private val today: () -> String) {
    private val repo = CompatSync.REPO
    private val branch = CompatSync.BRANCH

    private class Answer(val code: Int, val body: String)

    /**
     * The only place that sends the key. The address is [base] plus a fixed path, and redirects are not followed, so
     * that no other server ever gets it.
     */
    private fun call(token: String, method: String, path: String, body: Any? = null): Answer {
        try {
            val connection = URL(base + path).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.requestMethod = method
                connection.setRequestProperty("User-Agent", "VNnlator")
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(Json.write(body).toByteArray()) }
                }
                val code = connection.responseCode
                val stream = if (code < 400) connection.inputStream else connection.errorStream
                val out = ByteArrayOutputStream()
                stream?.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_ANSWER) throw CompatError(CompatError.Kind.BAD_FILE, code)
                        out.write(buffer, 0, n)
                    }
                }
                return Answer(code, out.toString("UTF-8"))
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            throw CompatError(CompatError.Kind.NETWORK)
        }
    }

    private fun failure(answer: Answer) = CompatError(when {
        answer.code == 401 -> CompatError.Kind.BAD_KEY
        answer.code == 429 || answer.code == 403 && answer.body.contains("rate limit", true) -> CompatError.Kind.LIMIT
        answer.code == 403 || answer.code == 404 -> CompatError.Kind.NOT_ALLOWED
        else -> CompatError.Kind.SERVER
    }, answer.code)

    private fun obj(text: String): Map<*, *>? = try { Json.parse(text) as? Map<*, *> } catch (e: Json.Error) { null }

    /**
     * Throws unless the key may write the list. The repository's "permissions" are those of the account, not of a
     * fine-grained token, so an empty git object is also stored: that needs "Contents: write" and changes nothing.
     */
    fun check(token: String) {
        if (!TOKEN.matches(token)) throw CompatError(CompatError.Kind.BAD_KEY)
        val answer = call(token, "GET", "/repos/$repo")
        if (answer.code != 200) throw failure(answer)
        if ((obj(answer.body)?.get("permissions") as? Map<*, *>)?.get("push") != true) throw CompatError(CompatError.Kind.NOT_ALLOWED)
        val blob = call(token, "POST", "/repos/$repo/git/blobs", mapOf("content" to "", "encoding" to "utf-8"))
        if (blob.code != 201) throw failure(blob)
    }

    /** The file as it is now, and its sha. */
    private fun read(token: String): Pair<String, String> {
        val answer = call(token, "GET", "/repos/$repo/contents/tested.json?ref=$branch")
        if (answer.code != 200) throw failure(answer)
        val file = obj(answer.body)
        val sha = file?.get("sha") as? String
        val content = file?.get("content") as? String
        if (sha == null || content == null || file["encoding"] != "base64") throw CompatError(CompatError.Kind.BAD_FILE)
        val text = try {
            // Refuses broken UTF-8 instead of replacing it, which would be written back.
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Base64.getMimeDecoder().decode(content))).toString()
        } catch (e: Exception) {
            throw CompatError(CompatError.Kind.BAD_FILE)
        }
        return text to sha
    }

    fun load(token: String): CompatList = CompatList.parse(read(token).first)

    /**
     * One commit: [edit] changes the freshly read list and returns the commit message, null when there is nothing to
     * change. Returns the file as it is afterwards.
     */
    private fun change(token: String, edit: (CompatList) -> String?): String {
        for (attempt in 1..3) {
            val (old, sha) = read(token)
            val list = CompatList.parse(old)
            val message = edit(list) ?: return old
            val text = list.text()
            val answer = call(token, "PUT", "/repos/$repo/contents/tested.json", linkedMapOf("message" to message,
                "content" to Base64.getEncoder().encodeToString(text.toByteArray()), "sha" to sha, "branch" to branch))
            if (answer.code == 200 || answer.code == 201) return text
            if (answer.code != 409 && answer.code != 422) throw failure(answer)
        }
        throw CompatError(CompatError.Kind.CONFLICT)
    }

    /** GitHub notifies whoever a commit message names with "@". */
    private fun message(text: String) = text.replace('@', '＠').take(240)

    fun edit(token: String, title: String, status: String, movies: String, note: String): String =
        change(token) { list -> list.edit(title, status, movies, note, today())?.let { message("Edit $it") } }

    fun delete(token: String, title: String): String = change(token) { list ->
        list.delete(title)
        message("Delete $title")
    }

    // ---- the queue ----

    fun pending(): List<CompatResult> {
        val root = try {
            queue.takeIf { it.isFile && it.length() < (4 shl 20) }?.let { Json.parse(it.readText()) as? Map<*, *> }
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return root.maps("pending", MAX_PENDING).map {
            CompatResult(it.str("title"), it.str("vndb", 12), it.str("status", 12), it.str("movies", 12), it.str("note", 300),
                it.str("build", 40), it.str("date", 30))
        }.filter { it.title.isNotEmpty() }
    }

    private fun store(results: List<CompatResult>) {
        if (results.isEmpty()) {
            queue.delete()
            return
        }
        queue.parentFile?.mkdirs()
        val temp = File(queue.path + ".tmp")
        temp.writeText(Json.write(mapOf("pending" to results.map {
            linkedMapOf("title" to it.title, "vndb" to it.vndb, "status" to it.status, "movies" to it.movies, "note" to it.note,
                "build" to it.build, "date" to it.date)
        })))
        if (!temp.renameTo(queue)) throw IOException("cannot write ${queue.name}")
    }

    /** A newer result of a waiting game replaces it, but keeps what it does not say itself. */
    fun add(results: List<CompatResult>) {
        val waiting = ArrayList(pending())
        for (result in results) {
            if (result.title.isBlank()) continue
            val at = waiting.indexOfFirst { sameGame(it, result) }
            if (at < 0) {
                waiting.add(result)
                continue
            }
            val old = waiting.removeAt(at)
            waiting.add(result.copy(movies = result.movies.takeIf { it != "unknown" } ?: old.movies,
                note = result.note.ifEmpty { old.note.takeIf { old.status == result.status }.orEmpty() }))
        }
        store(waiting.takeLast(MAX_PENDING))
    }

    private fun sameGame(a: CompatResult, b: CompatResult) =
        if (a.vndb.isNotEmpty() && b.vndb.isNotEmpty()) a.vndb == b.vndb
        else a.title.lowercase(Locale.ROOT) == b.title.lowercase(Locale.ROOT)

    /** Sends everything that waits as one commit. Null: nothing waited; else the sent results and the new file. */
    fun send(token: String): Pair<List<CompatResult>, String>? {
        val waiting = pending()
        if (waiting.isEmpty()) return null
        val text = change(token) { list ->
            val written = waiting.mapNotNull { list.apply(it, today()) }
            when (written.size) {
                0 -> null
                1 -> message("Mark ${written[0]}")
                else -> message("Mark ${written.size} games")
            }
        }
        store(pending() - waiting.toSet())
        return waiting to text
    }

    private companion object {
        const val MAX_ANSWER = 3 shl 20
        const val MAX_PENDING = 500
        /** Also keeps line breaks out of the request header. */
        val TOKEN = Regex("[A-Za-z0-9_]{20,255}")
    }
}
