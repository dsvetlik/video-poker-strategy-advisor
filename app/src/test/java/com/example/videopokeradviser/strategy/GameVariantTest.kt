package com.example.videopokeradviser.strategy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameVariantTest {

    @Test
    fun `recognises jacks or better however it is written`() {
        assertTrue(GameVariant.isJacksOrBetter("Jacks or Better"))
        assertTrue(GameVariant.isJacksOrBetter("JACKS OR BETTER"))
        assertTrue(GameVariant.isJacksOrBetter("9/6 Jacks-or-Better"))
    }

    @Test
    fun `other games are not jacks or better`() {
        assertFalse(GameVariant.isJacksOrBetter("Deuces Wild"))
        assertFalse(GameVariant.isJacksOrBetter("Double Double Bonus"))
        assertFalse(GameVariant.isJacksOrBetter("Bonus Poker (Jacks or Better)"))
        assertFalse(GameVariant.isJacksOrBetter("Tens or Better"))
    }

    @Test
    fun `missing label is not treated as supported`() {
        assertFalse(GameVariant.isJacksOrBetter(null))
        assertFalse(GameVariant.isJacksOrBetter("  "))
    }
}
