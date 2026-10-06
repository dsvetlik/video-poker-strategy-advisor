package com.example.videopokeradviser.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `recognises the bonus games, most specific name first`() {
        assertEquals(Game.BONUS_POKER, GameVariant.fromLabel("Bonus Poker"))
        assertEquals(Game.BONUS_POKER, GameVariant.fromLabel("Bonus Poker (Jacks or Better)"))
        assertEquals(Game.BONUS_POKER_DELUXE, GameVariant.fromLabel("BONUS POKER DELUXE"))
        assertEquals(Game.DOUBLE_BONUS, GameVariant.fromLabel("Double Bonus Poker"))
        assertEquals(Game.DOUBLE_DOUBLE_BONUS, GameVariant.fromLabel("Double Double Bonus"))
        assertEquals(Game.TRIPLE_DOUBLE_BONUS, GameVariant.fromLabel("Triple Double Bonus Poker"))
        assertEquals(Game.JACKS_OR_BETTER, GameVariant.fromLabel("Triple Play Jacks or Better"))
        assertEquals(Game.DOUBLE_BONUS, GameVariant.fromLabel("10/7 DBL BONUS"))
    }

    @Test
    fun `games with their own scoring or pay table are not matched to a near neighbour`() {
        assertNull(GameVariant.fromLabel("Deuces Wild"))
        assertNull(GameVariant.fromLabel("Deuces Wild Bonus"))
        assertNull(GameVariant.fromLabel("Joker Poker"))
        assertNull(GameVariant.fromLabel("Super Double Bonus"))
        assertNull(GameVariant.fromLabel("SUPER DBL BONUS"))
        assertNull(GameVariant.fromLabel("Double Bonus Plus"))
        assertNull(GameVariant.fromLabel("Triple Bonus Poker"))
        assertNull(GameVariant.fromLabel("Aces and Faces"))
        assertNull(GameVariant.fromLabel("Video Poker"))
    }

    @Test
    fun `missing label is not treated as supported`() {
        assertFalse(GameVariant.isJacksOrBetter(null))
        assertFalse(GameVariant.isJacksOrBetter("  "))
    }
}
