package com.winlator.cmod.core

import com.winlator.cmod.core.GameMessage.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameMessageTest {
    @Test fun namesTheCause() {
        assertEquals(Kind.FILE, GameMessage.kindOf("Cannot open the initialization file."))
        assertEquals(Kind.FILE, GameMessage.kindOf("The file data01.arc\nwas not found."))
        assertEquals(Kind.FILE, GameMessage.kindOf("ファイルが見つかりません。"))
        assertEquals(Kind.FILE, GameMessage.kindOf("[system.arc:sys:START]がオープンできません"))
        assertEquals(Kind.INSTALL, GameMessage.kindOf("The game is not correctly installed."))
        assertEquals(Kind.INSTALL, GameMessage.kindOf("レジストリの読み込みに失敗しました"))
        assertEquals(Kind.INSTALL, GameMessage.kindOf("Registry error"))
        assertEquals(Kind.DISC, GameMessage.kindOf("Please insert the game disc."))
        assertEquals(Kind.DISC, GameMessage.kindOf("ゲームディスクをドライブに挿入してください"))
        assertEquals(Kind.DISC, GameMessage.kindOf("DVD-ROMを入れてください"))
        assertEquals(Kind.RTP, GameMessage.kindOf("RPGVX RTP is not found."))
        assertEquals(Kind.RTP, GameMessage.kindOf("RPGVXAce RTP is required to run this game."))
        assertEquals(Kind.RTP, GameMessage.kindOf("RGSS-RTP Standard が見つかりません。"))
    }

    @Test fun leavesOtherMessagesAlone() {
        assertNull(GameMessage.kindOf("Do you want to quit the game?"))
        assertNull(GameMessage.kindOf("ゲームを終了しますか？"))
        assertNull(GameMessage.kindOf("Start in full screen?"))
        assertNull(GameMessage.kindOf("Failed to load d3dx9_43.dll"))
        assertNull(GameMessage.kindOf("Cannot open DirectSound"))
        assertNull(GameMessage.kindOf("指定されたフォントが見つかりません"))
        assertNull(GameMessage.kindOf("There is not enough disk space"))
    }

    @Test fun findsJapaneseShownAsWesternCharacters() {
        // What a program under code page 1252 makes of its Shift-JIS bytes; the five bytes without a character stay.
        fun western(text: String) = text.toByteArray(charset("windows-31j")).map { b ->
            val code = b.toInt() and 0xFF
            if (code in listOf(0x81, 0x8D, 0x8F, 0x90, 0x9D)) code.toChar() else String(byteArrayOf(b), charset("windows-1252"))[0]
        }.joinToString("")
        val message = "ファイルが見つかりません。\nscene.dat"
        assertTrue(western(message).startsWith("ƒtƒ@ƒCƒ‹"))
        assertEquals(message, GameMessage.readable(western(message)))
        assertEquals("ファイルが見つかりませ", GameMessage.readable(western("ファイルが見つかりません").dropLast(1)))
        assertNull(GameMessage.kindOf(western(message)))
        for (normal in listOf(message, "Cannot open the file", "Não foi possível abrir", "Größe ‚falsch‘", "f = ƒ(x)", ""))
            assertNull(normal, GameMessage.readable(normal))
        val watch = GameMessage { 0L }
        watch.call("0024:trace:msgbox:MSGBOX_OnInit L\"\\0192t\\0192@\\0192C\\0192\\2039\"")
        watch.call("0024:trace:msgbox:MSGBOX_OnInit L\"Quit?\"")
        assertEquals("ƒtƒ@ƒCƒ‹", watch.garbled())
        assertTrue(LastSession.isWorthTelling(3_600_000, null, null, watch.garbled()))
    }

    @Test fun readsTheLastMessageOfAShortSession() {
        var now = 1_000L
        val watch = GameMessage { now }
        assertNull(watch.atEnd(5_000))
        watch.call("0024:trace:msgbox:MSGBOX_OnInit L\"First\"")
        watch.call("0024:trace:msgbox:MSGBOX_OnInit L\"\\30d5\\30a1\\30a4\\30eb\"")
        watch.call("0024:trace:msgbox:MSGBOX_OnInit L\"\"")
        watch.call("0024:err:module:import_dll Library x.dll (which is needed by L\"a.exe\") not found")
        assertEquals("ファイル", watch.atEnd(5_000))
        assertNull(watch.atEnd(GameMessage.START_MS + 1))
        now += GameMessage.START_MS + 1
        assertNull(watch.atEnd(5_000))
    }

    @Test fun aKnownCauseIsToldAfterTheReaderTookTheirTime() {
        assertTrue(LastSession.isWorthTelling(60_000, null, null, "Cannot open the file"))
        assertFalse(LastSession.isWorthTelling(60_000, null, null, "Do you want to quit?"))
        assertFalse(LastSession.isWorthTelling(60_000, null, null, null))
    }
}
