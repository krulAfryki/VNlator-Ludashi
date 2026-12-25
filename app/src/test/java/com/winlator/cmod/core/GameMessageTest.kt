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
