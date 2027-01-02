package com.winlator.cmod.cli

import com.winlator.cmod.testlab.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TermuxCliCoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun parsesCommandEnvelope() {
        val request = TermuxCliCore.parseCommand("""{"cmd":"games.set","args":{"name":"Game A","extras":{"locale":"ja_JP.UTF-8"}}}""")
        assertEquals("games.set", request.cmd)
        assertEquals("Game A", request.args["name"])
        @Suppress("UNCHECKED_CAST")
        val extras = request.args["extras"] as Map<String, Any?>
        assertEquals("ja_JP.UTF-8", extras["locale"])

        val noArgs = TermuxCliCore.parseCommand("""{"cmd":"ping"}""")
        assertTrue(noArgs.args.isEmpty())
    }

    @Test fun rejectsMalformedCommands() {
        fun expectError(body: String, part: String) {
            try {
                TermuxCliCore.parseCommand(body)
                fail("expected error for $body")
            } catch (e: CliError) {
                assertTrue(e.message.orEmpty().contains(part))
            }
        }
        expectError("not json", "bad JSON")
        expectError("[]", "object")
        expectError("""{"args":{}}""", "cmd")
        expectError("""{"cmd":"ping","args":[]}""", "args")
    }

    @Test fun envelopesAreJson() {
        assertEquals("""{"ok":true,"result":{"a":1}}""", TermuxCliCore.ok(linkedMapOf("a" to 1)))
        assertEquals("""{"ok":false,"error":"bad token"}""", TermuxCliCore.error("bad token"))
    }

    @Test fun settingsWhitelistIsStrict() {
        assertEquals(TermuxCliCore.SETTINGS, TermuxCliCore.settingsKeys(emptyMap()))
        assertEquals(TermuxCliCore.SETTINGS, TermuxCliCore.settingsKeys(mapOf("keys" to emptyList<String>())))
        assertEquals(listOf("termux_cli", "test_lab"), TermuxCliCore.settingsKeys(mapOf("keys" to listOf("termux_cli", "test_lab", "termux_cli"))))
        try {
            TermuxCliCore.settingsKeys(mapOf("keys" to listOf("layout")))
            fail("unknown key accepted")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("unknown setting: layout"))
        }

        val changes = TermuxCliCore.settingsChanges(mapOf("values" to mapOf("test_lab" to true, "termux_cli" to null)))
        assertEquals(true, changes["test_lab"])
        assertTrue(changes.containsKey("termux_cli"))
        assertNull(changes["termux_cli"])
        try {
            TermuxCliCore.settingsChanges(mapOf("values" to mapOf("test_lab" to "yes")))
            fail("string accepted for boolean setting")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("test_lab"))
        }
        try {
            TermuxCliCore.settingsChanges(emptyMap())
            fail("missing values accepted")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("values"))
        }
    }

    @Test fun parsesGameSelectorsAndSuiteGames() {
        assertEquals(GameSelector.ByName("Game A"), TermuxCliCore.parseGameSelector(mapOf("name" to "Game A")))
        assertEquals(
            GameSelector.ByPath("/x/Game A.desktop", 2, "Game A"),
            TermuxCliCore.parseGameSelector(mapOf("shortcutPath" to "/x/Game A.desktop", "containerId" to 2, "name" to "Game A"))
        )
        try {
            TermuxCliCore.parseGameSelector(mapOf("shortcutPath" to "/x/a.desktop"))
            fail("missing containerId accepted")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("containerId"))
        }
        val games = TermuxCliCore.parseStartGames(mapOf("games" to listOf(
            "Game A",
            mapOf("name" to "Game B", "shortcutPath" to "/x/Game B.desktop", "containerId" to 1)
        )))
        assertEquals(2, games.size)
        assertEquals(GameSelector.ByName("Game A"), games[0])
        assertEquals(GameSelector.ByPath("/x/Game B.desktop", 1, "Game B"), games[1])
        try {
            TermuxCliCore.parseStartGames(emptyMap())
            fail("missing games accepted")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("games"))
        }
    }

    @Test fun parsesRunOptions() {
        assertEquals(RunOptions(), TermuxCliCore.parseRunOptions(emptyMap()))
        assertEquals(
            RunOptions(15, 2, "GO_ON", true),
            TermuxCliCore.parseRunOptions(mapOf("options" to mapOf(
                "minutes" to 15, "tries" to 2, "afterMovie" to "go_on", "dimScreen" to true
            )))
        )
        for (bad in listOf(
            mapOf("options" to mapOf("tries" to 4)),
            mapOf("options" to mapOf("minutes" to 0)),
            mapOf("options" to mapOf("afterMovie" to "RETRY")),
            mapOf("options" to mapOf("dimScreen" to "yes"))
        )) {
            try {
                TermuxCliCore.parseRunOptions(bad)
                fail("accepted $bad")
            } catch (e: CliError) {
                // expected
            }
        }
    }

    @Test fun buildsExactSuiteRequestFile() {
        val id = TermuxCliCore.requestId(1700000000000L, 0xA)
        assertEquals("1700000000000-00000a", id)
        val text = TermuxCliCore.buildSuiteRequest(
            id,
            listOf(SuiteGame("Muv \"Luv\"", "/storage/emulated/0/Games/Muv Luv.desktop", 1)),
            RunOptions(10, 3, "NEXT_GAME", false)
        )
        assertEquals(
            """{"schema":1,"id":"1700000000000-00000a","games":[{"name":"Muv \"Luv\"","shortcutPath":"/storage/emulated/0/Games/Muv Luv.desktop","containerId":1}],"options":{"minutes":10,"tries":3,"afterMovie":"NEXT_GAME","dimScreen":false}}""",
            text
        )
        @Suppress("UNCHECKED_CAST")
        val parsed = Json.parse(text) as Map<String, Any?>
        assertEquals(1L, parsed["schema"])
        assertEquals("1700000000000-00000a", parsed["id"])
    }

    @Test fun summarizesRunJson() {
        val run = """{
          "id":"1700000000000-1","startedAt":1000,"endedAt":0,
          "options":{"minutes":10,"tries":3,"afterMovie":"NEXT_GAME","dim":true},
          "stopped":false,"stopReason":"","finished":false,"shown":false,"resumes":0,
          "games":[
            {"shortcut":"/a.desktop","container":1,"name":"Game A","state":"DONE","attempts":2,"setup":"",
             "best":{"outcome":"REACHES_TITLE","reason":"title"},"history":[],"saveState":"NOT_CHECKED","saveBackup":"","saveNote":""},
            {"shortcut":"/b.desktop","container":2,"name":"Game B","state":"RETRY","attempts":1,"setup":"FEXCore",
             "best":{"outcome":"STARTS","reason":"no title"},"history":[],"saveState":"NOT_CHECKED","saveBackup":"","saveNote":""},
            {"shortcut":"/c.desktop","container":1,"name":"Game C","state":"PENDING","attempts":0,"setup":"",
             "history":[],"saveState":"NOT_CHECKED","saveBackup":"","saveNote":""}
          ]
        }"""
        val summary = TermuxCliCore.summarizeRun(run)
        assertEquals("1700000000000-1", summary["id"])
        assertEquals(true, summary["active"])
        assertEquals(false, summary["finished"])
        assertEquals(false, summary["stopped"])
        assertEquals(1, summary["done"])
        assertEquals(3, summary["total"])
        assertNull(summary["current"])
        assertEquals("Game B", summary["next"])
        @Suppress("UNCHECKED_CAST")
        val options = summary["options"] as Map<String, Any?>
        assertEquals(10, options["minutes"])
        assertEquals("NEXT_GAME", options["afterMovie"])
        assertEquals(true, options["dimScreen"])
        @Suppress("UNCHECKED_CAST")
        val games = summary["games"] as List<Map<String, Any?>>
        assertEquals("/a.desktop", games[0]["shortcutPath"])
        assertEquals(1, games[0]["containerId"])
        assertEquals("REACHES_TITLE", games[0]["outcome"])
        assertEquals("title", games[0]["reason"])
        assertEquals("NOT_TESTED", games[2]["outcome"])
        assertEquals("", games[2]["reason"])

        val finished = TermuxCliCore.summarizeRun(run.replace("\"finished\":false", "\"finished\":true"))
        assertEquals(false, finished["active"])
        assertNull(finished["next"])
        assertEquals(3, finished["total"])

        try {
            TermuxCliCore.summarizeRun("{broken")
            fail("broken run accepted")
        } catch (e: CliError) {
            assertTrue(e.message!!.contains("run.json"))
        }
    }

    @Test fun readsCliRequestMarkers() {
        val dir = folder.newFolder()
        val empty = TermuxCliCore.cliRequestInfo(dir)
        assertNull(empty["error"])
        assertNull(empty["done"])

        assertEquals(false, empty["pending"])
        assertNull(empty["doneRunId"])

        val request = java.io.File(dir, TermuxCliCore.SUITE_REQUEST)
        request.writeText("{}")
        assertEquals(true, TermuxCliCore.cliRequestInfo(dir)["pending"])
        request.delete()

        val error = java.io.File(dir, TermuxCliCore.SUITE_ERROR)
        error.writeText("bad request: nope\n")
        val done = java.io.File(dir, TermuxCliCore.SUITE_DONE)
        done.writeText("{\"schema\":1,\"id\":\"r1\",\"runId\":\"run-42\",\"at\":1}")
        val info = TermuxCliCore.cliRequestInfo(dir)
        assertEquals("bad request: nope", info["error"])
        assertEquals("{\"schema\":1,\"id\":\"r1\",\"runId\":\"run-42\",\"at\":1}", info["done"])
        assertEquals("run-42", info["doneRunId"])
        assertTrue((info["errorAt"] as Long) > 0)
    }

    @Test fun buildsInfoFileJson() {
        val json = TermuxCliCore.buildInfoJson(47653, "00112233445566778899aabbccddeeff", "com.winlator.cmod",
            "123", "abcdef1", "app build #123", 1700000000000L)
        @Suppress("UNCHECKED_CAST")
        val parsed = Json.parse(json) as Map<String, Any?>
        assertEquals(1L, parsed["schema"])
        assertEquals(47653L, parsed["port"])
        assertEquals("com.winlator.cmod", parsed["package"])
        assertEquals("123", parsed["build"])
        assertEquals("abcdef1", parsed["commit"])
        assertEquals(1700000000000L, parsed["startedAt"])
        assertFalse(json.contains("branch"))
    }

    @Test fun helpListsEveryCommand() {
        val commands = TermuxCliCore.HELP.keys
        for (name in listOf("ping", "help", "settings.get", "settings.set", "updates.wine", "updates.wowbox",
            "updates.all", "games.list", "games.get", "games.set", "containers.list", "containers.get",
            "containers.set", "suite.status", "suite.start", "suite.stop", "suite.runs", "suite.pull",
            "logs.list", "logs.pull", "game.launch", "app.restart")) {
            assertTrue("missing $name", name in commands)
        }
    }
}
