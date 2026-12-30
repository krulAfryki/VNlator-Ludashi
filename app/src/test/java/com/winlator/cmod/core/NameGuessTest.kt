package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NameGuessTest {
    private val root = "/storage/emulated/0/visualnovels"

    private fun best(path: String, product: String? = null, description: String? = null, vararg near: String) =
        NameGuess.guess(path, near.toList(), product, description).firstOrNull()

    private fun expect(vararg cases: Pair<String, String>) =
        cases.forEach { (path, title) -> assertEquals(path, title, best("$root/$path")) }

    @Test fun folderNamesTheGameWhenTheExeIsTheEngine() = expect(
        "If My Heart Had Wings/AdvHD.exe" to "If My Heart Had Wings",
        "If My Heart Had Wings/game/AdvHD.exe" to "If My Heart Had Wings",
        "Grisaia no Kajitsu/cs2.exe" to "Grisaia no Kajitsu",
        "Subarashiki Hibi/BGI.exe" to "Subarashiki Hibi",
        "Little Busters!/SiglusEngine.exe" to "Little Busters!",
        "Summer Pockets/SiglusEngine_Steam.exe" to "Summer Pockets",
        "Kanon/RealLive.exe" to "Kanon",
        "Muv-Luv Alternative/rio.exe" to "Muv-Luv Alternative",
        "Dies irae/malie.exe" to "Dies irae",
        "Sharin no Kuni/krkr.exe" to "Sharin no Kuni",
        "Fate stay night/tvpwin32.exe" to "Fate stay night",
        "Chrono Clock/cmvs32.exe" to "Chrono Clock",
        "Rance 7/System40.exe" to "Rance 7",
        "ef - a fairy tale of the two/main.exe" to "ef - a fairy tale of the two",
        "Ever17/game.exe" to "Ever17",
        "Narcissu 2/start.exe" to "Narcissu 2",
        "Saya no Uta/Launcher.exe" to "Saya no Uta",
        "ATRI/setup.exe" to "ATRI",
        "Steins;Gate/Launcher.exe" to "Steins;Gate",
        "Senren＊Banka/SenrenBanka.exe" to "Senren*Banka",
    )

    @Test fun cleansMarksAndVersions() = expect(
        "[240101][Brand] Sakura no Uta (DL版)/BGI.exe" to "Sakura no Uta",
        "Sakura no Toki DL版/BGI.exe" to "Sakura no Toki",
        "White Album 2 v1.02 ENG/WA2.exe" to "White Album 2",
        "Hoshizora no Memoria HD [English]/advhd.exe" to "Hoshizora no Memoria",
        "Kamidori_Alchemy_Meister_1_1_ENG/AGE.exe" to "Kamidori Alchemy Meister",
        "Majikoi.Love.Me.Seriously.18+/start.exe" to "Majikoi Love Me Seriously",
        "making lovers steam/game.exe" to "making lovers",
        "Tsukihime-CODEX/onscripter-en.exe" to "Tsukihime",
        "Island Complete Edition/game.exe" to "Island",
        "Nekopara Vol. 1/nekopara.exe" to "Nekopara Vol 1",
        "5-toubun no Hanayome/5toubun.exe" to "5-toubun no Hanayome",
        "Amizone_Revenger_Uncensored/game.exe" to "Amizone Revenger",
        "DaCapo/BGI.exe" to "Da Capo",
        "SummerPockets/SiglusEngine.exe" to "Summer Pockets",
        "if-my-heart-had-wings/AdvHD_EN.exe" to "if my heart had wings",
        "Ｋａｎｏｎ　（体験版）/RealLive.exe" to "Kanon",
        "【Clannad】/game.exe" to "Clannad",
        "Oretsuba FHD v2/BGI.exe" to "Oretsuba FHD",
        "Baldr Sky 1.0.2/game.exe" to "Baldr Sky",
    )

    @Test fun trialMarksLeaveNoFragments() = expect(
        "【天獄のヴィネア Trial Edition】/AdvHD.exe" to "天獄のヴィネア",
        "鍵を隠したカゴのトリ-TRIAL VERSION-/ExHIBIT.exe" to "鍵を隠したカゴのトリ",
        "x/tenkiame-trial.exe" to "tenkiame",
        "KindredSpiritsDemo/game.exe" to "Kindred Spirits",
        "蛟の巫女・体験版/game.exe" to "蛟の巫女",
        "ひぐらしのなく頃に お試し読み版/game.exe" to "ひぐらしのなく頃に",
        "ナマイキデレーション体験版WEB Ver/game.exe" to "ナマイキデレーション",
        "ヤキモチストリーム体験版WEBバージョン/game.exe" to "ヤキモチストリーム",
        "Demonbane/game.exe" to "Demonbane",
        "Trials of Mana/game.exe" to "Trials of Mana",
    )

    @Test fun japaneseTitlesStay() = expect(
        "素晴らしき日々/BGI.exe" to "素晴らしき日々",
        "[ensemble] 乙女が恋する花園 DL版/game.exe" to "乙女が恋する花園",
        "サクラノ詩 通常版/サクラノ詩.exe" to "サクラノ詩",
        "車輪の国、向日葵の少女/krkr.exe" to "車輪の国、向日葵の少女",
        "蛟の巫女/蛟の巫女.exe" to "蛟の巫女",
    )

    @Test fun plainFoldersAreSkipped() = expect(
        "Cross Channel/bin/x86/game.exe" to "Cross Channel",
        "Utawarerumono/English/Game/launcher.exe" to "Utawarerumono",
        "School Days HQ/disc 1/setup.exe" to "School Days HQ",
        "Maitetsu/Win32/1.0/main.exe" to "Maitetsu",
        "Sabbat of the Witch/data/SabbatOfTheWitch.exe" to "Sabbat of the Witch",
        "Fureraba/ENG patch/start.exe" to "Fureraba",
    )

    @Test fun otherLayouts() {
        assertEquals("Ever17", best("/storage/emulated/0/Download/Ever17.exe"))
        assertEquals("Rewrite", best("D:\\Games\\Rewrite\\SiglusEngine.exe"))
        assertEquals("Angel Beats", best("C:\\Program Files (x86)\\Key\\Angel Beats\\SiglusEngine.exe"))
        assertEquals("Hanachirasu", best("/storage/1A2B-3C4D/VN/Hanachirasu/Hanachirasu.exe"))
        assertEquals("Evenicle", best("/sdcard/Games/Evenicle/System40.exe"))
        assertEquals("Narcissu", best("/storage/emulated/0/Download/Narcissu.exe"))
        // Nothing above a collection folder is looked at.
        assertEquals(listOf("Planetarian"), NameGuess.guess("/storage/emulated/0/My Stuff/visualnovels/Planetarian/game.exe"))
    }

    @Test fun theExeAndItsVersionInfoHelp() {
        assertEquals("Narcissu", best("$root/new folder/Narcissu.exe"))
        assertEquals("Ever17 -the out of infinity-", best("$root/e17/game.exe", product = "Ever17 -the out of infinity-"))
        assertEquals("Planetarian", best("$root/x/x.exe", description = "Planetarian"))
        assertEquals("Ever17", best("/storage/emulated/0/Download/config_tool.exe", near = arrayOf("Ever17.exe", "unins000.exe")))
        // A short folder name gives way to a title.
        assertEquals("Kimi ga Nozomu Eien", best("$root/KGN/Kimi ga Nozomu Eien.exe"))
        // Engine names in the version info are not titles.
        for (product in listOf("TVP(KIRIKIRI) Z core", "AdvHD", "BGI", "Unity Player", "SiglusEngine", "CatSystem2")) {
            assertEquals(product, listOf("Nora to Oujo"), NameGuess.guess("$root/Nora to Oujo/game.exe", product = product))
        }
    }

    @Test fun otherGuessesAreKeptAndRanked() {
        val guesses = NameGuess.guess("$root/Key/Little Busters EX/LittleBustersEX.exe", product = "Little Busters! Ecstasy")
        assertEquals("Little Busters EX", guesses[0])
        assertTrue(guesses.toString(), "Little Busters! Ecstasy" in guesses && "Key" in guesses)
        assertEquals(guesses.size, guesses.distinct().size)
        assertTrue(guesses.size <= 5)
    }

    @Test fun neverEmptyForAnExe() {
        assertEquals(listOf("game"), NameGuess.guess("/storage/emulated/0/Download/game.exe"))
        assertEquals("", NameGuess.clean("[2024]"))
    }

    @Test fun fitsTitlesAndAliases() {
        assertEquals(1.0, NameGuess.similarity("senren banka", listOf("Senren * Banka", "千恋＊万花")), 0.0)
        assertEquals(1.0, NameGuess.similarity("千恋*万花", listOf("Senren * Banka", "千恋＊万花")), 0.0)
        assertTrue(NameGuess.strong("Grisaia no Kajitsu", listOf("Grisaia no Kajitsu")))
        assertFalse(NameGuess.strong("Grisaia", listOf("Grisaia no Meikyuu")))
        assertTrue(NameGuess.similarity("Grisaia no Kajitsu", listOf("Grisaia no Kajitsu -LE FRUIT DE LA GRISAIA-")) >
            NameGuess.similarity("Grisaia no Kajitsu", listOf("Grisaia no Meikyuu")))
        assertEquals(0.0, NameGuess.similarity("", listOf("x")), 0.0)
    }
}
