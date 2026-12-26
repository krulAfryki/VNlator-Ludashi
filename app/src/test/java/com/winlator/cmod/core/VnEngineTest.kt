package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VnEngineTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun id(vararg paths: String) = VnEngine.detect(paths.toList())?.id

    @Test fun recognisesEnginesByFileNames() {
        assertEquals("kirikiri", id("game.exe", "data.xp3", "plugin/", "plugin/krmovie.dll"))
        assertEquals("siglus", id("SiglusEngine.exe", "Scene.pck", "Gameexe.dat"))
        assertEquals("reallive", id("RealLive.exe", "Seen.txt", "Gameexe.ini"))
        assertEquals("bgi", id("BGI.exe", "data01000.arc"))
        assertEquals("catsystem2", id("cs2.exe", "scene.int"))
        assertEquals("nscripter", id("nscript.dat", "arc.nsa"))
        assertEquals("renpy", id("renpy/", "game/", "game/archive.rpa", "The Question.exe"))
        assertEquals("unity", id("UnityPlayer.dll", "Novel_Data/", "Novel.exe"))
        assertEquals("tyrano", id("tyrano/", "data/", "index.html"))
        assertEquals("nwjs", id("nw.dll", "package.nw"))
        assertEquals("advhd", id("AdvHD.exe", "Rio.arc"))
        assertEquals("yuris", id("ysbin/", "pac/", "pac/cg.ypf"))
        assertEquals("artemis", id("root.pfs", "game.exe"))
        assertEquals("qlie", id("GameData/", "GameData/data0.pack"))
        assertEquals("cmvs", id("cmvs32.exe", "data/"))
        assertEquals("softpal", id("data.pac", "dll/", "dll/Pal.dll"))
        assertEquals("nexas", id("Script.pac", "System.pac", "game.exe"))
        assertEquals("ages", id("muvluv16.exe", "muvluv16.rio", "Ages3ResT.dll"))
        assertEquals("alicesoft", id("System40.exe", "Rance.ain"))
        assertEquals("rpgmaker", id("Game.exe", "Game.rgss3a"))
        assertEquals("malie", id("malie.exe", "data.dat"))
        assertEquals("fvp", id("Memoria.exe", "graph.bin", "Memoria.hcb"))
        assertEquals("eushully", id("AGE.EXE", "SYS4INI.BIN", "DATA1.ALF"))
        assertEquals("mware", id("slow_damage_en.exe", "Mware.dll"))
        assertEquals("flowers", id("Flowers.exe", "font/", "font/overlock_mod_font_installer.exe"))
        assertEquals("n2system", id("hanachirasu.exe", "nss.npa", "cg.npa", "movie/", "movie/op.mpg"))
        assertNull(id("game.exe", "readme.txt"))
    }

    @Test fun n2SystemOnlyByItsScriptArchive() {
        // .npa/.npk/.ngs alone say nothing for sure.
        assertNull(id("game.exe", "data.npa", "cg.npa"))
        assertNull(id("game.exe", "data.npk", "movie/", "movie/op.ngs"))
        assertNull(id("game.exe", "backup/", "backup/nss.npa"))
        assertEquals("mware", id("slow_damage_en.exe", "Mware.dll", "data.npk"))
        assertEquals("nscripter", id("nscript.dat", "arc.nsa", "nss.npa"))
    }

    @Test fun recognisesOldUnity() {
        for (old in listOf(listOf("Novel.exe", "Novel_Data/", "Novel_Data/mainData", "Novel_Data/Managed/"),
            listOf("Novel.exe", "Novel_Data/", "Novel_Data/resources.assets"),
            listOf("Novel.exe", "Novel_Data/", "Novel_Data/sharedassets0.assets"),
            listOf("Novel.exe", "Novel_Data/", "Novel_Data/Managed/"))) {
            val found = VnEngine.detect(old)!!
            assertEquals("unity", found.id)
            assertEquals(true, found.old)
        }
        for (new in listOf(listOf("UnityPlayer.dll", "Novel_Data/", "Novel_Data/resources.assets", "Novel_Data/Managed/"),
            listOf("Novel.exe", "Novel_Data/", "Novel_Data/globalgamemanagers", "Novel_Data/resources.assets"))) {
            assertEquals(false, VnEngine.detect(new)!!.old)
        }
        assertNull(id("game.exe", "data/", "data/resources.assets", "Managed/"))
    }

    @Test fun hintsOnlyWhereTheyApply() {
        assertEquals(emptyList<VnEngine.Hint>(), VnEngine.detect(listOf("AdvHD.exe"))!!.hints)
        assertEquals(listOf(VnEngine.Hint.ADVHD_STEAM), VnEngine.detect(listOf("AdvHD.exe", "steam_api.dll"))!!.hints)
        assertEquals(listOf(VnEngine.Hint.BGI_SETUP), VnEngine.detect(listOf("BGI.exe", "Setup.exe"))!!.hints)
        assertEquals(listOf(VnEngine.Hint.AGE_PATCH_FOLDER), VnEngine.detect(listOf("Kamidori English.exe", "agerc.dll"))!!.hints)
        assertEquals(emptyList<VnEngine.Hint>(), VnEngine.detect(listOf("agerc.dll", "SYS4INI.BIN"))!!.hints)
        assertEquals(listOf(VnEngine.Hint.FLOWERS_FONT), VnEngine.detect(listOf("font/", "font/overlock_mod_font_installer.exe"))!!.hints)
        assertEquals(listOf(VnEngine.Hint.QLIE_SCREEN_SIZE), VnEngine.detect(listOf("GameData/", "GameData/a.pack"))!!.hints)
    }

    @Test fun listsTwoLevels() {
        val game = temporary.newFolder("game")
        File(game, "GameData").mkdirs()
        File(game, "GameData/data0.pack").writeText("x")
        File(game, "a/b").mkdirs()
        File(game, "a/b/data.xp3").writeText("x")
        assertEquals("qlie", VnEngine.forFolder(game)?.id)
        // A folder of games is not a game itself.
        assertEquals(false, VnEngine.isGameFolder(game.parentFile!!))
        assertEquals(game, VnEngine.gameDirOf(File(game, "bin/x64/a.exe")))
    }
}
