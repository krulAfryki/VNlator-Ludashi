package com.winlator.cmod.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OtherProgramTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun listsProgramsAndFolders() {
        for (name in listOf("patch_102.exe", "Setup.MSI", "en.bat", "readme.txt", ".hidden.exe", "data/x.dat"))
            File(temp.root, name).apply { parentFile!!.mkdirs(); writeText("x") }
        val (folders, programs) = OtherProgram.list(temp.root)
        assertEquals(listOf("data"), folders.map { it.name })
        assertEquals(listOf("en.bat", "patch_102.exe", "Setup.MSI"), programs.map { it.name })
    }

    @Test
    fun keepsTheGamesSettingsButNotItsArguments() {
        val shortcut = "[Desktop Entry]\nName=Game\nExec=env WINEPREFIX=\"/p\" wine \"/g/game.exe\"\nType=Application\n" +
            "Icon=Game\ncontainer_id:2\n\n[Extra Data]\nexecArgs=-window\ndxwrapper=wined3d\nenvVars=A=1 B=2\n"
        val entry = OtherProgram.desktopEntry(shortcut, "/p", "/g/patch dir/patch.exe", "ja_JP.UTF-8")
        assertTrue(entry.contains("Exec=env WINEPREFIX=\"/p\" wine \"/g/patch dir/patch.exe\"\n"))
        assertTrue(entry.contains("\ncontainer_id:2\n"))
        assertTrue(entry.contains("\ndxwrapper=wined3d\n"))
        assertTrue(entry.contains("\nenvVars=A=1 B=2\n"))
        assertTrue(entry.contains("\nlc_all=ja_JP.UTF-8\n"))
        assertTrue(entry.contains("\nhelperRun=1\n"))
        assertTrue(!entry.contains("execArgs") && !entry.contains("game.exe"))
        // A locale of the shortcut wins.
        assertTrue(OtherProgram.desktopEntry(shortcut + "lc_all=en_US.UTF-8\n", "/p", "/x.exe", "ja_JP.UTF-8")
            .contains("\nlc_all=en_US.UTF-8\n"))
    }
}
