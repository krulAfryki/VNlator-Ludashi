package com.winlator.cmod

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.OtherProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** "Run program" uses a temporary entry: what the player changes while it runs belongs to the game. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class,
    shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
class HelperRunSettingsTest {
    @Test fun sidebarChangesReachTheGameAndNothingElse() {
        val folder = File(RuntimeEnvironment.getApplication().filesDir, "helper").apply { deleteRecursively(); mkdirs() }
        val container = Container(1).apply { rootDir = folder }
        val game = File(folder, "Game.desktop")
        game.writeText("[Desktop Entry]\nName=Game\nExec=wine D:\\g.exe\n\n[Extra Data]\ndxwrapper=dxvk\nhideCursor=1\n")
        val temp = File(folder, "temp.desktop")
        temp.writeText(OtherProgram.desktopEntry(game.readText(), "/p", "/x/patch.exe", "ja_JP.UTF-8", game.absolutePath))

        val running = Shortcut(container, temp)
        running.saveData()
        val untouched = Shortcut(container, game)
        assertEquals("", untouched.getExtra("lc_all"))
        assertEquals("wine D:\\g.exe", game.readLines().first { it.startsWith("Exec=") }.substringAfter('='))

        running.putExtra("screenSize", "1600x900")
        running.putExtra("hideCursor", null)
        running.putExtra("startTried", "x")
        running.saveData()
        val after = Shortcut(container, game)
        assertEquals("1600x900", after.getExtra("screenSize"))
        assertEquals("", after.getExtra("hideCursor"))
        assertEquals("", after.getExtra("startTried"))
        assertEquals("", after.getExtra(OtherProgram.EXTRA))
        assertEquals("dxvk", after.getExtra("dxwrapper"))
    }

    @Test fun eachProgramHasItsOwnEntry() {
        val game = File("/s/Game.desktop")
        assertNotEquals(OtherProgram.entryName(game, File("/a/patch.exe")), OtherProgram.entryName(game, File("/a/config.exe")))
        assertEquals(OtherProgram.entryName(game, File("/a/patch.exe")), OtherProgram.entryName(game, File("/a/patch.exe")))
    }
}
