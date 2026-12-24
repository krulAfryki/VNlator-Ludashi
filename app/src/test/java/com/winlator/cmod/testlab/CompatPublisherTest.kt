package com.winlator.cmod.testlab

import com.winlator.cmod.suite.CompatResult
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64

private const val TOKEN = "github_pat_11TESTTESTTESTTEST_abcdefgh"
private const val TODAY = "2026-12-24"

/** A server that behaves like the parts of GitHub's API the publisher uses. */
private class FakeGitHub(var file: String) {
    class Request(val method: String, val path: String, val auth: String?, val body: String)

    val requests = ArrayList<Request>()
    val commits = ArrayList<String>()
    var push = true
    var writable = true
    /** Writes by somebody else that happen just before the next PUTs. */
    val others = ArrayList<(String) -> String>()
    var redirectTo: String? = null
    // A few lines of HTTP by hand: the unit tests have no HTTP server class.
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    val url get() = "http://127.0.0.1:${server.localPort}"

    init {
        Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { handle(it) }
                } catch (e: java.io.IOException) {
                    // Closed by stop().
                }
            }
        }.apply { isDaemon = true }.start()
    }

    fun stop() = server.close()

    private fun sha() = MessageDigest.getInstance("SHA-1").digest(file.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun send(x: Socket, code: Int, value: Any?, header: String = "") {
        val bytes = Json.write(value).toByteArray()
        x.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n$header\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun handle(x: Socket) {
        val input = x.getInputStream()
        fun line() = StringBuilder().apply {
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) append(c.toChar())
            }
        }.toString()
        val (method, path) = line().split(' ')
        val headers = generateSequence { line().ifEmpty { null } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = String(input.readNBytes(headers["content-length"]?.toInt() ?: 0))
        val auth = headers["authorization"]
        requests.add(Request(method, path, auth, body))
        fun answer(code: Int, value: Any?) = send(x, code, value)
        val repo = "/repos/krulAfryki/VNlator-Compatibility-list"
        redirectTo?.let { return send(x, 302, null, "Location: $it$path\r\n") }
        if (auth != "Bearer $TOKEN") return answer(401, mapOf("message" to "Bad credentials"))
        when {
            method == "GET" && path == repo -> answer(200, mapOf("permissions" to mapOf("push" to push)))
            method == "POST" && path == "$repo/git/blobs" -> answer(if (writable) 201 else 403, mapOf("sha" to "e69"))
            method == "GET" && path == "$repo/contents/tested.json?ref=main" -> answer(200,
                mapOf("sha" to sha(), "encoding" to "base64", "content" to Base64.getMimeEncoder().encodeToString(file.toByteArray())))
            method == "PUT" && path == "$repo/contents/tested.json" -> {
                if (others.isNotEmpty()) file = others.removeAt(0)(file)
                val sent = Json.parse(body) as Map<*, *>
                if (!writable) return answer(403, mapOf("message" to "Resource not accessible by personal access token"))
                if (sent["sha"] != sha()) return answer(409, mapOf("message" to "conflict"))
                assertEquals("main", sent["branch"])
                assertNull(sent["committer"])
                assertNull(sent["author"])
                file = String(Base64.getDecoder().decode(sent["content"] as String))
                commits.add(sent["message"] as String)
                answer(200, emptyMap<String, Any>())
            }
            else -> answer(404, mapOf("message" to "Not Found"))
        }
    }
}

class CompatPublisherTest {
    @get:Rule val folder = TemporaryFolder()

    /** The list as the repository has it (the copy bundled with the app). */
    private val original = File("src/main/assets/testlab/tested.json").readText()
    private lateinit var github: FakeGitHub
    private lateinit var queue: File

    @Before fun start() {
        github = FakeGitHub(original)
        queue = File(folder.root, "queue.json")
    }

    @After fun stop() = github.stop()

    private fun publisher(base: String = github.url) = CompatPublisher(queue, base) { TODAY }

    private fun result(title: String, status: String = "works", vndb: String = "", movies: String = "unknown", note: String = "",
                       date: String = TODAY) = CompatResult(title, vndb, status, movies, note, "90", date)

    private fun entry(title: String) = CompatData.parseTested(github.file).single { CompatData.matches(GameRef(title), it) }

    private fun kind(block: () -> Unit): CompatError.Kind = assertThrows(CompatError::class.java) { block() }.kind

    private fun publish(vararg results: CompatResult) {
        val p = publisher()
        p.add(results.toList())
        p.send(TOKEN)
    }

    @Test fun anUnchangedListIsWrittenByteForByte() {
        assertEquals(original, CompatList.parse(original).text())
        assertEquals(original + "\n", CompatList.parse(original + "\n").text())
    }

    @Test fun marksAreMergedByIdOrTitleAsOneCommit() {
        publish(result("サノバウィッチ", "broken", note = "crash in C:\\Users\\Maria\\x\\plugin.dll, maria@example.com"),
            result("Some other folder name", "minor", "v17", "works"), result("A @new game", "works", "v999"))
        assertEquals(listOf("Mark 3 games"), github.commits)
        val witch = entry("Sabbat of the Witch")
        assertEquals(TestStatus.BROKEN, witch.status)
        assertEquals(MovieState.WORKS, witch.movies)
        assertEquals("crash in plugin.dll, <email>", witch.note)
        assertEquals(TODAY, witch.date)
        assertEquals(TestStatus.MINOR, entry("Ever17").status)
        assertEquals("v999", entry("A @new game").vndb)
        assertEquals(42, CompatData.parseTested(github.file).size)
        assertTrue(publisher().pending().isEmpty())
        // For check.py of the list repository.
        File("build/compat-check").apply { mkdirs() }.resolve("tested.json").writeText(github.file)
        // Only the changed lines differ.
        val old = original.lines().toSet()
        assertTrue(github.file.lines().count { it !in old } < 30)
    }

    @Test fun aMessageNeverNotifiesAnybodyAndOlderResultsChangeNothing() {
        publish(result("Ask @someone", "broken"))
        assertEquals("Mark Ask ＠someone: broken", github.commits.single())
        publish(result("Grisaia no Kajitsu", "broken", date = "2026-12-01"))
        assertEquals(1, github.commits.size)
        assertTrue(publisher().pending().isEmpty())
    }

    @Test fun anotherVndbIdIsAnotherEntryWithItsOwnTitle() {
        publish(result("Majikoi", "broken", "v4242"))
        val all = CompatData.parseTested(github.file)
        assertEquals("v4242", all.single { it.title == "Majikoi (v4242)" }.vndb)
        assertEquals(TestStatus.WORKS, all.single { it.title == "Majikoi" }.status)
    }

    @Test fun aConflictIsReadAgainAndMerged() {
        github.others.add { it.replace("\"note\": \"Works perfectly\"", "\"note\": \"Changed elsewhere\"") }
        publish(result("Ever17", "broken"))
        assertEquals("Changed elsewhere", entry("Narcissu 2").note)
        assertEquals(TestStatus.BROKEN, entry("Ever17").status)
        assertEquals(2, github.requests.count { it.method == "PUT" })
    }

    @Test fun threeConflictsGiveUpAndKeepTheMark() {
        repeat(3) { n -> github.others.add { "$it${" ".repeat(n + 1)}" } }
        assertEquals(CompatError.Kind.CONFLICT, kind { publish(result("Ever17", "broken")) })
        assertTrue(github.commits.isEmpty())
        assertEquals("Ever17", publisher().pending().single().title)
        publisher().send(TOKEN)
        assertEquals(TestStatus.BROKEN, entry("Ever17").status)
    }

    @Test fun marksWaitWhileOfflineAndTheNewerOneReplacesTheOlder() {
        val offline = publisher("http://127.0.0.1:1")
        offline.add(listOf(result("Ever17", "broken", movies = "broken")))
        assertEquals(CompatError.Kind.NETWORK, kind { offline.send(TOKEN) })
        offline.add(listOf(result("ever17", "minor"), result("Kanon", "works")))
        assertEquals(2, publisher().pending().size)
        publisher().send(TOKEN)
        assertEquals(TestStatus.MINOR, entry("Ever17").status)
        assertEquals(MovieState.BROKEN, entry("Ever17").movies)
        assertNull(publisher().send(TOKEN))
    }

    @Test fun aBrokenOrPartlyReadableFileIsNeverWritten() {
        val broken = listOf("<html>", original.dropLast(20), """{"schema":2,"games":[{"title":"A"}]}""",
            """{"schema":1,"games":[]}""", """{"schema":1,"games":[{"title":"A"},7]}""", """{"schema":1,"games":[{"note":"x"}]}""",
            """{"schema":1,"games":[{"title":"A"}],"games":[{"title":"B"}]}""")
        for (text in broken) {
            github.file = text
            assertEquals(text.take(60), CompatError.Kind.BAD_FILE, kind { publish(result("Ever17", "broken")) })
            assertEquals(text, github.file)
        }
        assertTrue(github.commits.isEmpty())
    }

    @Test fun unknownFieldsStay() {
        github.file = """{"schema":1,"games":[{"title":"A","status":"works","later":{"x":[1,2]}}],"extra":true}"""
        publish(result("A", "broken"))
        assertTrue(github.file.startsWith("""{"schema":1,"games":[{"title":"A","status":"broken","later":{"x":[1,2]}"""))
        assertTrue(github.file.endsWith("""],"extra":true}"""))
    }

    @Test fun editorChangesAndDeletesOneEntry() {
        publisher().edit(TOKEN, "Ever17 -the out of infinity-", "minor", "none", "Only a note")
        assertEquals("Only a note", entry("Ever17").note)
        assertEquals(MovieState.NONE, entry("Ever17").movies)
        publisher().delete(TOKEN, "Narcissu 2")
        assertEquals(40, CompatData.parseTested(github.file).size)
        assertEquals(listOf("Edit Ever17 -the out of infinity-: minor", "Delete Narcissu 2"), github.commits)
        assertEquals(CompatError.Kind.GONE, kind { publisher().delete(TOKEN, "Narcissu 2") })
        assertEquals(40, publisher().load(TOKEN).rows().size)
        github.file = """{"schema":1,"games":[{"title":"A"}]}"""
        assertEquals(CompatError.Kind.LAST_ENTRY, kind { publisher().delete(TOKEN, "A") })
    }

    @Test fun theKeyMustBeAbleToWrite() {
        publisher().check(TOKEN)
        assertTrue(github.commits.isEmpty())
        github.writable = false
        assertEquals(CompatError.Kind.NOT_ALLOWED, kind { publisher().check(TOKEN) })
        github.writable = true
        github.push = false
        assertEquals(CompatError.Kind.NOT_ALLOWED, kind { publisher().check(TOKEN) })
        assertEquals(CompatError.Kind.BAD_KEY, kind { publisher().check(TOKEN.reversed()) })
        val asked = github.requests.size
        assertEquals(CompatError.Kind.BAD_KEY, kind { publisher().check("abc\r\nHost: elsewhere.example") })
        assertEquals(asked, github.requests.size)
    }

    @Test fun theKeyStaysWithTheApiHost() {
        val elsewhere = FakeGitHub(original)
        try {
            github.redirectTo = elsewhere.url
            assertEquals(CompatError.Kind.SERVER, kind { publisher().check(TOKEN) })
            assertEquals(CompatError.Kind.SERVER, kind { publish(result("Ever17", "broken")) })
            assertEquals(CompatError.Kind.SERVER, kind { publisher().delete(TOKEN, "Ever17") })
            assertTrue(elsewhere.requests.isEmpty())
        } finally {
            elsewhere.stop()
        }
        // Neither the queue on disk nor an error holds it.
        assertFalse(queue.readText().contains(TOKEN))
        assertFalse(github.requests.any { TOKEN in it.body || TOKEN in it.path })
    }
}
