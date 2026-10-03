package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bonus games differ from Jacks or Better in what four of a kind pays, so these check
 * the hands where that changes the right play. Expected values are worked out by hand.
 */
class BonusGameStrategyTest {

    private fun c(rank: Rank, suit: Suit) = Card(rank, suit)

    private val fourAcesWithKing = listOf(
        c(Rank.ACE, Suit.SPADES), c(Rank.ACE, Suit.HEARTS), c(Rank.ACE, Suit.DIAMONDS),
        c(Rank.ACE, Suit.CLUBS), c(Rank.KING, Suit.SPADES)
    )

    private val acesFullOfKings = listOf(
        c(Rank.ACE, Suit.SPADES), c(Rank.ACE, Suit.HEARTS), c(Rank.ACE, Suit.DIAMONDS),
        c(Rank.KING, Suit.CLUBS), c(Rank.KING, Suit.SPADES)
    )

    @Test
    fun `four of a kind pays by rank and kicker`() {
        fun quads(rank: Rank, kicker: Rank) =
            Suit.values().map { c(rank, it) } + c(kicker, Suit.SPADES)

        val jacks = PayoutTable.FULL_PAY_9_6
        val bonus = PayoutTable.BONUS_8_5
        val doubleDouble = PayoutTable.DOUBLE_DOUBLE_BONUS_9_6

        assertEquals(25, jacks.payoutFor(quads(Rank.ACE, Rank.THREE)))

        assertEquals(80, bonus.payoutFor(quads(Rank.ACE, Rank.THREE)))
        assertEquals(40, bonus.payoutFor(quads(Rank.FOUR, Rank.ACE)))
        assertEquals(25, bonus.payoutFor(quads(Rank.FIVE, Rank.ACE)))

        assertEquals(400, doubleDouble.payoutFor(quads(Rank.ACE, Rank.FOUR)))
        assertEquals(160, doubleDouble.payoutFor(quads(Rank.ACE, Rank.FIVE)))
        assertEquals(160, doubleDouble.payoutFor(quads(Rank.TWO, Rank.ACE)))
        assertEquals(160, doubleDouble.payoutFor(quads(Rank.THREE, Rank.FOUR)))
        assertEquals(80, doubleDouble.payoutFor(quads(Rank.THREE, Rank.FIVE)))
        assertEquals(50, doubleDouble.payoutFor(quads(Rank.KING, Rank.TWO)))
    }

    @Test
    fun `double double bonus discards a kicker that is not a 2, 3 or 4`() {
        // Standing pat pays 160. Drawing one from the 47 unseen: the twelve 2s, 3s and 4s
        // make it 400 and the other 35 leave it at 160.
        val recommendation = RecommendationEngine(PayoutTable.DOUBLE_DOUBLE_BONUS_9_6)
            .getRecommendation(fourAcesWithKing)

        assertEquals(setOf(0, 1, 2, 3), recommendation.optimalHold.holdPositions)
        assertEquals((12 * 400 + 35 * 160) / 47.0, recommendation.optimalHold.expectedValue, 1e-9)
    }

    @Test
    fun `double double bonus breaks aces full to draw for the fourth ace`() {
        // Holding the three aces and drawing two from 47 (1,081 ways):
        //   the last ace with a 2-4 kicker, 12 ways at 400; with any other card, 34 at 160;
        //   a pair for a full house, 11 ranks * 6 + the two kings = 67 at 9;
        //   the remaining 968 stay three of a kind at 3.
        val expected = (12 * 400 + 34 * 160 + 67 * 9 + 968 * 3) / 1081.0

        val doubleDouble = RecommendationEngine(PayoutTable.DOUBLE_DOUBLE_BONUS_9_6)
            .getRecommendation(acesFullOfKings)
        assertEquals(setOf(0, 1, 2), doubleDouble.optimalHold.holdPositions)
        assertEquals(expected, doubleDouble.optimalHold.expectedValue, 1e-9)

        // The same hand on a Jacks or Better machine is a pat full house.
        val jacks = RecommendationEngine(PayoutTable.FULL_PAY_9_6).getRecommendation(acesFullOfKings)
        assertEquals(setOf(0, 1, 2, 3, 4), jacks.optimalHold.holdPositions)
    }

    @Test
    fun `the explanation names the four of a kind this table pays for`() {
        val doubleDouble = RecommendationEngine(PayoutTable.DOUBLE_DOUBLE_BONUS_9_6)
            .getRecommendation(acesFullOfKings).getValueExplanation()
        assertTrue(doubleDouble, doubleDouble.contains("Four Aces with 2-4 kicker"))

        // Bonus Poker pays four aces the same with any kicker, so it is one outcome there.
        val bonus = ExpectedValueCalculator(PayoutTable.BONUS_8_5)
            .calculateDetailedEV(acesFullOfKings, setOf(0, 1, 2)).breakdown
            .filter { it.handType == HandRanking.FOUR_OF_A_KIND }
        assertEquals(listOf("Four Aces"), bonus.map { it.label })
        assertEquals(46.0 / 1081.0, bonus.single().probability, 1e-12)

        val jacks = ExpectedValueCalculator(PayoutTable.FULL_PAY_9_6)
            .calculateDetailedEV(acesFullOfKings, setOf(0, 1, 2)).breakdown
            .filter { it.handType == HandRanking.FOUR_OF_A_KIND }
        assertEquals(listOf("Four of a Kind"), jacks.map { it.label })
    }
}
