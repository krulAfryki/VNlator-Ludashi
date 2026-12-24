package com.winlator.cmod.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingConfigTest {
    private fun resolve(appActions: String? = null, game: String = "", gameActions: String = "", engine: String? = null) =
        ReadingConfig.resolve(false, false, appActions, game, "", gameActions, engine)

    @Test fun offByDefaultAndTheGameDecidesForItself() {
        assertFalse(resolve().gestures)
        assertTrue(resolve(game = "1").gestures)
        assertFalse(ReadingConfig.resolve(true, false, null, "0", "", "", null).gestures)
        assertTrue(ReadingConfig.resolve(true, true, null, "", "", "", null).quickBar)
    }

    @Test fun engineDefaultsThenAppThenGame() {
        assertEquals(ReadingAction.RIGHT_CLICK, resolve(engine = "kirikiri").action(ReadingSlot.TWO_SWIPE_DOWN))
        assertEquals(ReadingAction.SPACE, resolve(engine = "catsystem2").action(ReadingSlot.BAR_HIDE))
        assertEquals(ReadingAction.MIDDLE_CLICK, resolve(engine = "renpy").action(ReadingSlot.BAR_HIDE))
        assertEquals(ReadingAction.NONE, resolve(engine = "siglus").action(ReadingSlot.BAR_AUTO))
        assertEquals(ReadingAction.ENTER, resolve().action(ReadingSlot.VOLUME_DOWN))
        val config = resolve("VOLUME_DOWN=SPACE;LONG_PRESS=NONE", gameActions = "VOLUME_DOWN=LEFT_CLICK")
        assertEquals(ReadingAction.LEFT_CLICK, config.action(ReadingSlot.VOLUME_DOWN))
        assertEquals(ReadingAction.NONE, config.action(ReadingSlot.LONG_PRESS))
    }

    @Test fun storedTextSurvivesUnknownNames() {
        val map = ReadingConfig.parse("TWO_TAP=ESC;SHAKE=ENTER;SWIPE_UP=DANCE;junk;;BAR_AUTO=F5")
        assertEquals(mapOf(ReadingSlot.TWO_TAP to ReadingAction.ESC, ReadingSlot.BAR_AUTO to ReadingAction.F5), map)
        assertEquals("TWO_TAP=ESC;BAR_AUTO=F5", ReadingConfig.format(map))
        assertEquals(null, ReadingConfig.format(emptyMap()))
        assertFalse(ReadingAction.KEY_A in ReadingAction.forGestures)
    }
}
