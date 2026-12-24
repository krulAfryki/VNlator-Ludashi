package com.winlator.cmod.testlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPlayerTest {
    @Test fun playsToTheStoryMovieWithoutReading() {
        val game = SyntheticGame()
        val player = AutoPlayer()
        val time = game.play(player)
        assertEquals("the first entry of the title", listOf(0), game.clickedTitle)
        assertFalse(game.saved)
        assertTrue("choice taken", game.choice >= 0)
        assertEquals(MovieVerdict.PLAYED, player.movies.single().verdict)
        assertEquals(Stage.STORY, player.movies.single().stage)
        assertTrue("text screens ${player.textScreens}", player.textScreens >= 10)
        assertTrue("took $time ms", time < 120_000)
    }

    @Test fun judgesAMovieOnTheWay() {
        val game = SyntheticGame(movieBeforeStory = true)
        val player = AutoPlayer(options = PlayerOptions(stopAfterStoryMovie = false))
        game.play(player, 90_000)
        assertEquals(MovieVerdict.PLAYED, player.movies.first().verdict)
    }

    @Test fun choosesByWords() {
        val game = SyntheticGame()
        val reader = object : TextReader {
            override fun read(frame: Frame): List<TextBox> = when (game.screen) {
                "title" -> listOf(
                    TextBox("つづきから", 0.42f, 0.45f, 0.58f, 0.53f, 1f),
                    TextBox("はじめから", 0.42f, 0.60f, 0.58f, 0.68f, 1f),
                    TextBox("終了", 0.45f, 0.75f, 0.55f, 0.83f, 1f)
                )
                else -> emptyList()
            }
        }
        // The entry in the middle is the new game here: the fake game calls it "load".
        val player = AutoPlayer(reader, ocrExecutor = java.util.concurrent.Executor { it.run() })
        game.play(player, 30_000)
        println("clicked ${game.clickedTitle}")
        assertEquals(1, game.clickedTitle.first())
    }

    @Test fun words() {
        assertEquals(2, PlayerWords.match("は じ め か ら", PlayerWords.normalize("はじめから")))
        assertEquals(2, PlayerWords.match("ＮＥＷ ＧＡＭＥ", PlayerWords.normalize("NEW GAME")))
        assertTrue(PlayerWords.match("NEW GAHE", PlayerWords.normalize("NEW GAME")) > 0)
        assertEquals(0, PlayerWords.match("Let us start again tomorrow, she said", PlayerWords.normalize("START")))
    }
}
