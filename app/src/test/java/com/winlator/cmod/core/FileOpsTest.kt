package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FileOpsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String, text: String = path): File =
        File(temp.root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun paste(source: File, dest: File, move: Boolean, cancelled: () -> Boolean = { false }) =
        FileOps.paste(source, dest, move, cancelled) {}

    @Test fun deleteLeavesWhatALinkPointsTo() {
        val kept = file("storage/Download/game.exe")
        val prefix = File(temp.root, "prefix").apply { mkdirs() }
        Files.createSymbolicLink(File(prefix, "d:").toPath(), File(temp.root, "storage").toPath())
        assertTrue(FileOps.delete(prefix))
        assertFalse(prefix.exists())
        assertTrue(kept.isFile)
    }

    @Test fun pasteOverItselfOrItsOwnFolderIsRefused() {
        val game = file("Games/Game/Game/a.dat").parentFile!!
        assertEquals(FileOps.Problem.SAME, FileOps.problem(game, game))
        assertEquals(FileOps.Problem.INTO_ITSELF, FileOps.problem(game, File(game, "Game")))
        // "Game/Game" pasted into "Games": replacing "Games/Game" would delete the source.
        assertEquals(FileOps.Problem.OVER_SOURCE, FileOps.problem(game, game.parentFile!!))
        for (move in listOf(false, true)) {
            for (dest in listOf(game, File(game, "x"), game.parentFile!!)) {
                try {
                    paste(game, dest, move)
                    throw AssertionError("pasted $dest")
                } catch (expected: IOException) {
                }
                assertTrue(File(game, "a.dat").isFile)
            }
        }
    }

    @Test fun cancelledReplaceKeepsTheOldFile() {
        val source = file("in/save.dat", "new")
        val dest = file("out/save.dat", "old")
        assertFalse(paste(source, dest, false) { true })
        assertEquals("old", dest.readText())
        assertEquals("new", source.readText())
        assertEquals(listOf("save.dat"), dest.parentFile!!.list()!!.toList())
    }

    @Test fun copyThenMoveReplacesTheFolder() {
        val folder = file("in/g/sub/a.dat", "a").parentFile!!.parentFile!!
        val old = file("out/g/b.dat").parentFile!!
        assertTrue(paste(folder, old, false))
        assertEquals("a", File(old, "sub/a.dat").readText())
        assertFalse(File(old, "b.dat").exists())
        assertTrue(File(folder, "sub/a.dat").isFile)
        assertTrue(paste(folder, old, true))
        assertFalse(folder.exists())
        assertEquals("a", File(old, "sub/a.dat").readText())
        assertEquals(listOf("g"), old.parentFile!!.list()!!.toList())
    }
}
