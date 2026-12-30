package com.winlator.cmod.vndb

import com.winlator.cmod.core.NameGuess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VndbMatchTest {
    @Test fun aSequelIsNotTheFirstGame() {
        assertFalse(NameGuess.strong("Kara no Shoujo 2", listOf("Kara no Shoujo")))
        assertFalse(NameGuess.strong("Kara no Shoujo", listOf("Kara no Shoujo 2")))
        assertTrue(NameGuess.strong("Ever17", listOf("Ever17 -the out of infinity-", "Ever17")))
        assertFalse(VndbLinks.isConfidentMatch("Kara no Shoujo 2", VndbVn("v1", "Kara no Shoujo")))
    }

    @Test fun theBestFitIsLinkedNotTheFirstResult() {
        val results = listOf(VndbVn("v1", "Little Busters! EX"), VndbVn("v2", "Little Busters!"))
        assertEquals("v2", VndbLinks.pickMatch("Little Busters", results)?.id)
    }

    @Test fun onlyAnIdOrALinkIsAnId() {
        assertEquals("v17", VndbApi.parseVnId(" v17 "))
        assertEquals("v17", VndbApi.parseVnId("17"))
        assertEquals("v17", VndbApi.parseVnId("https://vndb.org/v17"))
        assertEquals("v17", VndbApi.parseVnId("vndb.org/v17/chars#main"))
        assertNull(VndbApi.parseVnId("Steins;Gate 0"))
        assertNull(VndbApi.parseVnId("https://vndb.org/r123"))
    }
}
