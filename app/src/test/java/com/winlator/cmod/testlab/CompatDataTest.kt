package com.winlator.cmod.testlab

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.zip.ZipFile
import java.io.File

class CompatDataTest {
    @get:Rule val folder = TemporaryFolder()

    private fun game(title: String, outcome: Outcome = Outcome.PLAYS, vndb: String = "", movies: List<MovieResult> = emptyList()) =
        GameReport(title, vndb, "KiriKiri", "D:\\Users\\Maria\\Games\\$title\\game.exe", "box", outcome,
            if (outcome == Outcome.PLAYS) "" else "crash in C:\\Users\\Maria\\My Games\\x\\plugin.dll, mail maria@example.com",
            "FEXCore", 2, 600, Stage.STORY, 3, 40, MoviesInFiles.YES, movies, 58.4, 30.0, listOf("err: /storage/emulated/0/Maria Games/a.wmv"),
            listOf(TimelineEvent(1.5, "start")))

    private val movie = MovieResult("movie/op.wmv", "WMV", "wine", MovieVerdict.PLAYED, 90.0, 29.9, Stage.INTRO, 5000)

    private fun report(vararg games: GameReport, date: String = "2026-12-24T13:00:00Z") =
        TestReport(DeviceInfo("Phone X", "SM8550", "Adreno 740", "14"), AppBuild("90", "abcdef123", "set 70"), date, date, games.toList())

    @Test fun reportKeepsEverythingThroughJson() {
        val report = report(game("Muv \"Luv\"\nΩ", movies = listOf(movie)), game("B", Outcome.CRASHED))
        val back = TestReport.fromJson(report.toJson())!!
        assertEquals("Muv \"Luv\" Ω", back.games[0].title)
        assertEquals(report.games[1], back.games[1])
        assertEquals(report.device, back.device)
        assertEquals(report.games[0].movies, back.games[0].movies)
        assertNull(TestReport.fromJson("{\"schema\":2,\"games\":[]}"))
        assertNull(TestReport.fromJson("[1,2"))
        assertNull(GameReport.fromJson("{}"))
        assertNull(TestReport.fromJson("[".repeat(100_000)))
    }

    @Test fun textAndSummaryNameTheBrokenFirst() {
        val report = report(game("Works", movies = listOf(movie)), game("Dies", Outcome.CRASHED),
            game("Black", movies = listOf(movie.copy(verdict = MovieVerdict.BLACK))))
        val text = report.text()
        assertTrue(text.indexOf("BROKEN     Dies") in 0 until text.indexOf("PROBLEM    Black"))
        assertTrue(text.indexOf("PROBLEM    Black") < text.indexOf("OK         Works"))
        assertFalse(text.contains("maria@example.com"))
        assertTrue(report.summary().startsWith("3 games: 1 work, 1 with problems, 1 broken"))
    }

    @Test fun matching() {
        fun entry(title: String, vndb: String = "", vararg aliases: String) = CompatEntry(title, aliases.toList(), vndb)
        fun m(ref: GameRef, e: CompatEntry) = CompatData.matches(ref, e)
        assertTrue(m(GameRef("Ｓａｂｂａｔ　ｏｆ　ｔｈｅ　Ｗｉｔｃｈ"), entry("Sabbat of the Witch")))
        assertTrue(m(GameRef("WHITE ALBUM2 体験版"), entry("White Album 2")))
        assertTrue(m(GameRef("Sharin_no_Kuni (Trial Version)"), entry("Sharin no Kuni")))
        assertTrue(m(GameRef("サノバウィッチ"), entry("Sabbat of the Witch", "", "サノバウィッチ")))
        assertTrue(m(GameRef("Anything", "v1"), entry("Other name", "v1")))
        assertFalse(m(GameRef("Ever17", "v17"), entry("Ever17", "v18")))
        assertFalse(m(GameRef("Muv-Luv"), entry("Muv-Luv Alternative")))
        assertFalse(m(GameRef("ReLord 2"), entry("ReLord 3")))
        // The folder or exe name alone is not enough.
        assertFalse(m(GameRef("My game", exe = "Ever17.exe", folder = "Ever17"), entry("Ever17")))
        assertTrue(m(GameRef("Ever17 the out of infinity", folder = "Ever17"), entry("Ever17")))
    }

    @Test fun newestWinsAndMoviesKeepTheirLastAnswer() {
        val old = CompatEntry("A", status = TestStatus.WORKS, movies = MovieState.WORKS, date = "2026-12-01", note = "old")
        val new = CompatEntry("A", status = TestStatus.BROKEN, date = "2026-12-20T10:00:00Z", note = "new")
        val merged = CompatData.merge(GameRef("a"), listOf(old, new, CompatEntry("A", date = "2026-12-30")))
        assertEquals(GameStatus(TestStatus.BROKEN, MovieState.WORKS, "new", "2026-12-20T10:00:00Z"), merged)
        val manual = old.copy(date = new.date, source = CompatEntry.Source.MANUAL)
        assertEquals(TestStatus.WORKS, CompatData.merge(GameRef("A"), listOf(new, manual)).status)
        assertEquals(TestStatus.NOT_TESTED, CompatData.merge(GameRef("Z"), listOf(old)).status)
    }

    /** A result of this phone is only a difference to the list; it never changes what the list says. */
    @Test fun phoneResultsAreComparedWithTheList() {
        fun phone(title: String, status: TestStatus, movies: MovieState = MovieState.UNKNOWN, date: String = "2026-12-24") =
            CompatEntry(title, status = status, movies = movies, date = date, source = CompatEntry.Source.LOCAL)
        val list = listOf(CompatEntry("Same", status = TestStatus.WORKS, movies = MovieState.WORKS, date = "2026-12-01"),
            CompatEntry("Broken there", status = TestStatus.BROKEN), CompatEntry("Movies", status = TestStatus.WORKS, movies = MovieState.WORKS))
        val mine = listOf(phone("same (Trial)", TestStatus.WORKS), phone("New game", TestStatus.WORKS), phone("Broken there", TestStatus.WORKS),
            phone("Movies", TestStatus.WORKS, MovieState.BROKEN), phone("New game", TestStatus.BROKEN, date = "2026-12-20"),
            phone("Nothing", TestStatus.NOT_TESTED))
        val found = CompatData.differences(mine, list)
        assertEquals(listOf("Broken there", "Movies", "New game"), found.map { it.phone.title })
        assertEquals(TestStatus.NOT_TESTED, found[2].list.status)
        assertEquals(TestStatus.WORKS, found[2].phone.status)
        assertEquals(TestStatus.BROKEN, found[0].list.status)
        assertNull(CompatData.phoneResult(GameRef("Elsewhere"), mine))
    }

    @Test fun theBundledListIsReadCompletely() {
        val text = File("src/main/assets/testlab/tested.json").readText()
        val entries = CompatData.parseTested(text, "2099-01-01")
        assertEquals((Json.parse(text) as Map<*, *>).maps("games", 9999).size, entries.size)
        assertTrue(entries.size > 30)
        assertEquals(TestStatus.WORKS, CompatData.merge(GameRef("サノバウィッチ"), entries).status)
    }

    @Test fun testedJsonIsReadStrictly() {
        val json = """{"schema":1,"games":[{"title":"A\u202Eevil","status":"works","movies":"none","vndb":"v12","date":"2999-01-01","note":"x\ny"},
            {"title":""},{"title":"B","status":"great","vndb":"javascript:alert(1)","movies":5},7]}"""
        val entries = CompatData.parseTested(json, latest = "2026-12-26")
        assertEquals(2, entries.size)
        assertEquals(CompatEntry("Aevil", vndb = "v12", status = TestStatus.WORKS, movies = MovieState.NONE, note = "x y"), entries[0])
        assertEquals("", entries[1].vndb)
        assertEquals(TestStatus.NOT_TESTED, entries[1].status)
        assertEquals(entries, CompatData.parseTested(CompatData.writeTested(entries)))
        assertTrue(CompatData.parseTested("<html>").isEmpty())
    }

    @Test fun syncUsesEtagsOncePerHourAndSafeNamesOnly() {
        var now = 1_000_000_000L
        val asked = ArrayList<Pair<String, String>>()
        var online = true
        val good = report(game("Remote", Outcome.CRASHED)).toJson().toByteArray()
        val sync = CompatSync(folder.newFolder("compat"), { url, etag, _ ->
            asked.add(url.substringAfter("VNlator-Compatibility-list") to etag)
            when {
                !online -> HttpAnswer(403)
                url.endsWith("tested.json") -> if (etag == "t1") HttpAnswer(304)
                    else HttpAnswer(200, "t1", """{"schema":1,"games":[{"title":"Listed","status":"works"}]}""".toByteArray())
                url.contains("api.github.com") -> if (etag == "l1") HttpAnswer(304) else HttpAnswer(200, "l1",
                    """[{"type":"file","name":"2026-12-24-a.json","sha":"1","size":100,"download_url":"http://evil/"},
                        {"type":"file","name":"../x.json","sha":"2","size":10},{"type":"file","name":".gitkeep","sha":"3","size":0},
                        {"type":"file","name":"huge.json","sha":"4","size":99999999}]""".toByteArray())
                else -> HttpAnswer(200, "", good)
            }
        }, { now })
        assertEquals("Bundled", sync.entries("""{"schema":1,"games":[{"title":"Bundled"}]}""", "2099-01-01").single().title)
        assertTrue(sync.refresh())
        assertEquals(listOf("/main/tested.json" to "", "/contents/reports?ref=main" to "", "/main/reports/2026-12-24-a.json" to ""), asked)
        assertEquals(listOf("Listed", "Remote"), sync.entries("", "2099-01-01").map { it.title })
        asked.clear()
        assertFalse(sync.refresh())
        now += 3_600_001
        assertTrue(sync.refresh())
        assertEquals(listOf("t1", "l1"), asked.map { it.second })
        online = false
        assertThrows(IOException::class.java) { sync.refresh(force = true) }
        assertEquals(2, sync.entries("", "2099-01-01").size)
        assertFalse(sync.refresh())
        // What the owner just wrote is the copy, and the address that still serves the old file is left alone.
        online = true
        sync.written("""{"schema":1,"games":[{"title":"Written","status":"broken"}]}""".toByteArray())
        asked.clear()
        assertTrue(sync.refresh(force = true))
        assertFalse(asked.any { it.first.endsWith("tested.json") })
        assertEquals("Written", sync.entries("", "2099-01-01").first().title)
        now += 600_001
        assertTrue(sync.refresh(force = true))
        assertEquals("Listed", sync.entries("", "2099-01-01").first().title)
    }

    @Test fun zipIsRedactedAndLimited() {
        val log = folder.newFile("game.txt")
        log.bufferedWriter().use { out -> repeat(200_000) { out.write("line $it TOKEN=abc123 someone@example.com\n") } }
        val shot = folder.newFile("title.png").apply { writeBytes(ByteArray(3000)) }
        val report = report(game("Works"), game("Dies", Outcome.CRASHED))
        val zip = File(folder.root, "out/" + ReportZip.fileName(report))
        assertEquals("VNlator-test-2026-12-24_13-00.zip", zip.name)
        ReportZip.write(zip, report, listOf(GameFiles("Works", listOf(log), listOf(shot)),
            GameFiles("Dies", listOf(log), emptyList(), mapOf("settings/shortcut.desktop" to "PASSWORD=hunter2"))),
            ReportZip.Limits(total = 3L shl 20, logMax = 1L shl 20, logMin = 1L shl 20))
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }
            assertEquals(listOf("report.json", "report.txt", "games/02_Dies/settings/shortcut.desktop", "games/01_Works/screenshots/title.png",
                "games/02_Dies/game.txt", "games/01_Works/game.txt"), names)
            fun read(name: String) = String(z.getInputStream(z.getEntry(name)).readBytes())
            val text = read("games/01_Works/game.txt")
            assertTrue(text.startsWith("line 0 TOKEN=<hidden> <email>\n"))
            assertTrue(text.contains("bytes left out"))
            assertTrue(text.endsWith("line 199999 TOKEN=<hidden> <email>\n"))
            assertTrue(text.length < 1_300_000)
            assertFalse(read("games/02_Dies/settings/shortcut.desktop").contains("hunter2"))
            assertFalse(read("report.json").contains("maria@"))
        }
        ReportZip.write(zip, report, listOf(GameFiles("Works", listOf(log))), ReportZip.Limits(total = 1000))
        ZipFile(zip).use { assertNotNull(it.getEntry("left-out.txt")) }
    }
}
