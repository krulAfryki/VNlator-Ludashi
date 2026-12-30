package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GameScannerTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun best(folder: String, vararg exes: Pair<String, Long>, dataDirs: Set<String> = emptySet()) =
        GameScanner.rank(folder, exes.map { GameScanner.Exe(it.first, it.second) }, dataDirs).firstOrNull()?.path

    @Test fun excludesToolsThatNeverStartTheGame() {
        for (name in listOf("unins000.exe", "Uninstall.exe", "アンインストール.exe", "設定.exe", "環境設定ツール.exe", "Setup.exe",
                "config.exe", "cs2conf.exe", "vcredist_x86.exe", "dxsetup.exe", "UnityCrashHandler64.exe", "BHVC.exe",
                "_CommonRedist/game.exe", "DirectX/foo.exe", "UNWISE.EXE", "wmfdist11.exe", "認証ツール.exe", "ユーザー登録.exe",
                "manual.exe", "オンラインマニュアル.exe", "ReadMe.exe", "BGIForInstalling.exe", "ESUforSHTK.exe",
                "ISESUforSHTK.exe", "PCInformationViewer.exe", "TraceLog.exe", "maliecfg.exe", "Filechk.exe", "Checking.exe")) {
            assertTrue(name, GameScanner.isExcluded(name))
        }
        for (name in listOf("game.exe", "SiglusEngine.exe", "BGI.exe", "蛟の巫女.exe", "bin/start.exe")) {
            assertFalse(name, GameScanner.isExcluded(name))
        }
    }

    @Test fun ranksByEngineThenFolderNameThenSize() {
        assertEquals("cs2.exe", best("Grisaia", "bootmenu.exe" to 9_000_000L, "cs2.exe" to 1_000L, "setup.exe" to 50_000_000L))
        assertEquals("Narcissu.exe", best("Narcissu", "tool.exe" to 9_000_000L, "Narcissu.exe" to 1_000L))
        assertEquals("big.exe", best("Folder", "small.exe" to 10L, "big.exe" to 1000L))
        assertEquals("run.exe", best("Folder", "sub/other.exe" to 1000L, "run.exe" to 10L))
        assertEquals("Novel.exe", best("x", "helper.exe" to 9000L, "Novel.exe" to 10L, dataDirs = setOf("novel_data")))
        assertEquals("game.exe", best("x", "game_patch.exe" to 9000L, "game.exe" to 10L))
    }

    @Test fun findsOneGamePerSubfolder() {
        val root = temporary.newFolder()
        fun exe(path: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText("MZ") }
        exe("Alpha/Alpha.exe")
        exe("Alpha/unins000.exe")
        exe("ベータ/bin/start.exe")
        exe("OnlyTools/setup.exe")
        exe("loose.exe")
        val games = GameScanner.scanFolder(root)
        assertEquals(listOf("Alpha", "ベータ"), games.map { it.name })
        assertEquals("Alpha.exe", games[0].candidates.single().name)
        assertEquals("start.exe", games[1].candidates.single().name)
    }

    @Test fun findsTheEngineOfAGameAFolderDown() {
        val folder = temporary.newFolder("Trial")
        File(folder, "game_trial").mkdirs()
        for (name in listOf("BGI.exe", "sysgrp.arc")) File(folder, "game_trial/$name").writeText("MZ")
        File(folder, "readme.txt").writeText("x")
        File(folder, "movie").mkdirs()
        assertEquals("bgi", GameScanner.scanGame(folder)!!.engine?.id)
    }
}
