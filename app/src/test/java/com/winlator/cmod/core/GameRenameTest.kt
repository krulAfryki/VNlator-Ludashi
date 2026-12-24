package com.winlator.cmod.core

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GameRenameTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun statisticsFollowTheNewName() {
        val context: Context = RuntimeEnvironment.getApplication()
        val playtime = context.getSharedPreferences("p", Context.MODE_PRIVATE)
        val reading = context.getSharedPreferences("r", Context.MODE_PRIVATE)
        playtime.edit().putLong("game_playtime", 500L).putInt("game_play_count", 2).putLong("Ever17_playtime", 1L)
            .putLong("game 2_playtime", 9L).apply()
        reading.edit().putLong("d|2026-12-24|game", 300L).putLong("d|2026-12-24|Ever17", 1L).apply()
        GameRename.moveStats(playtime, reading, "game", "Ever17")
        assertEquals(501L, playtime.getLong("Ever17_playtime", 0L))
        assertEquals(2, playtime.getInt("Ever17_play_count", 0))
        assertEquals(9L, playtime.getLong("game 2_playtime", 0L))
        assertFalse(playtime.contains("game_playtime"))
        assertEquals(301L, reading.getLong("d|2026-12-24|Ever17", 0L))
        assertFalse(reading.contains("d|2026-12-24|game"))
    }

    @Test fun backupsMoveButNeverOverAnotherFolder() {
        val old = temporary.newFolder("game")
        File(old, ".owner").writeText("/old.desktop")
        File(old, "auto-latest.zip").writeText("x")
        val taken = temporary.newFolder("taken")
        GameRename.moveFolder(old, taken, File("/new.desktop"))
        assertTrue(File(old, "auto-latest.zip").isFile)
        val free = File(temporary.root, "Ever17")
        GameRename.moveFolder(old, free, File("/new.desktop"))
        assertTrue(File(free, "auto-latest.zip").isFile)
        assertEquals("/new.desktop", File(free, ".owner").readText())
    }
}
