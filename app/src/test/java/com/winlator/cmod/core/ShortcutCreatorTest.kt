package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShortcutCreatorTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun namesKeepEveryScriptAndAreNeverEmpty() {
        assertEquals("Kanon", ShortcutCreator.smartName(File("/games/Kanon/game.exe")))
        assertEquals("車輪の国", ShortcutCreator.smartName(File("/games/車輪の国/setup.exe")))
        assertEquals("蛟の巫女体験版", ShortcutCreator.smartName(File("/games/x/蛟の巫女・体験版.exe")))
        assertEquals("Steins Gate", ShortcutCreator.smartName(File("/games/Steins_Gate/bin/game.exe")))
        assertEquals("a b c", ShortcutCreator.sanitizeName("a/b:c"))
        assertEquals("Game", ShortcutCreator.sanitizeName("..."))
        assertTrue(ShortcutCreator.sanitizeName("あ".repeat(200)).toByteArray().size <= 180)
    }

    @Test fun numbersTakenNames() {
        assertEquals("Kanon", ShortcutCreator.uniqueName("Kanon", emptyList()))
        assertEquals("Kanon (3)", ShortcutCreator.uniqueName("Kanon", listOf("kanon", "Kanon (2)")))
    }

    @Test fun neverOverwritesAnEntry() {
        val desktop = temporary.newFolder("Desktop")
        val first = temporary.newFile("game.exe")
        val second = temporary.newFile("other.exe")
        val added = ShortcutCreator.create(desktop, 1, "/home/u/.wine", first, "Kanon", emptyList(), emptyList())
        assertTrue(added is ShortcutCreator.Result.Added)
        val file = File(desktop, "Kanon.desktop")
        assertTrue(file.readText().contains("wine \"${first.absolutePath}\""))
        file.appendText("\n[Extra Data]\nlc_all=ja_JP.UTF-8\n")
        val configured = file.readText()
        val existing = listOf(ShortcutCreator.Existing(1, ShortcutCreator.exeKey(first), "Kanon"))

        val again = ShortcutCreator.create(desktop, 1, "/home/u/.wine", first, "Kanon", existing, emptyList())
        assertEquals(ShortcutCreator.Result.AlreadyAdded("Kanon"), again)

        val other = ShortcutCreator.create(desktop, 1, "/home/u/.wine", second, "Kanon", existing, emptyList())
        assertEquals("Kanon (2)", (other as ShortcutCreator.Result.Added).name)
        assertEquals(configured, file.readText())

        // The same exe in another container is a new entry, with a name of its own.
        val elsewhere = ShortcutCreator.create(temporary.newFolder("Desktop2"), 2, "/w", first, "Kanon", existing, listOf("Kanon"))
        assertEquals("Kanon (2)", (elsewhere as ShortcutCreator.Result.Added).name)
        assertTrue(desktop.list()!!.none { it.endsWith(".tmp") })
    }
}
