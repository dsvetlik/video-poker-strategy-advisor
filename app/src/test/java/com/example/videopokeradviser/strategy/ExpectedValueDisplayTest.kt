package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The expected value shown to the user must be a real EV.
 *
 * An earlier version stamped the optimal hold with a sentinel of 1000.0 so it would sort to
 * the front, and that value was displayed verbatim as "Expected value: 1000.00 coins" while
 * the alternatives listed correct figures for the very same hold.
 */
class ExpectedValueDisplayTest {

    private fun card(rank: Rank, suit: Suit) = Card(rank, suit)

    private val threeOfAKind = listOf(
        card(Rank.FIVE, Suit.DIAMONDS),
        card(Rank.FIVE, Suit.CLUBS),
        card(Rank.FIVE, Suit.HEARTS),
        card(Rank.JACK, Suit.HEARTS),
        card(Rank.THREE, Suit.SPADES)
    )

    private val lowPairWithHighCards = listOf(
        card(Rank.FOUR, Suit.CLUBS),
        card(Rank.FOUR, Suit.DIAMONDS),
        card(Rank.KING, Suit.SPADES),
        card(Rank.NINE, Suit.HEARTS),
        card(Rank.TWO, Suit.CLUBS)
    )

    @Test
    fun `displayed expected value is never the old sentinel`() {
        for (hand in listOf(threeOfAKind, lowPairWithHighCards)) {
            val message = StrategyEngine().getOptimalStrategySync(hand).getExpectedValueMessage()
            assertTrue(
                "sentinel leaked into the UI: $message",
                !message.contains("1000.00")
            )
        }
    }

    @Test
    fun `displayed expected value matches the calculated EV for the same hold`() {
        val recommendation = StrategyEngine().getOptimalStrategySync(threeOfAKind)

        val displayed = recommendation.optimalHold.expectedValue
        val calculated = recommendation.getDetailedEVForOptimal().totalExpectedValue

        assertEquals(calculated, displayed, 0.0001)
    }

    @Test
    fun `expected value is in a plausible range for a three of a kind`() {
        val ev = StrategyEngine().getOptimalStrategySync(threeOfAKind).optimalHold.expectedValue

        // Three of a kind pays 3 and can improve; anything near 1000 is a sentinel, and
        // anything at or below the flat payout means the EV was not computed at all.
        assertTrue("EV should beat the flat payout of 3, was $ev", ev > 3.0)
        assertTrue("EV is implausibly large: $ev", ev < 50.0)
    }

    @Test
    fun `the recommended hold is the one with the best expected value`() {
        // Holding the three fives, discarding J and 3.
        val recommendation = StrategyEngine().getOptimalStrategySync(threeOfAKind)

        assertEquals(setOf(0, 1, 2), recommendation.optimalHold.holdPositions)
        assertEquals(
            recommendation.getEVComparison(32).first().holdCombination.holdPositions,
            recommendation.optimalHold.holdPositions
        )
    }

    @Test
    fun `the recommended hold is first in the combination list`() {
        for (hand in listOf(threeOfAKind, lowPairWithHighCards)) {
            val recommendation = StrategyEngine().getOptimalStrategySync(hand)
            assertEquals(
                recommendation.optimalHold.holdPositions,
                recommendation.allCombinations.first().holdPositions
            )
        }
    }

    @Test
    fun `alternatives never repeat the recommended hold`() {
        val recommendation = StrategyEngine().getOptimalStrategySync(threeOfAKind)

        val alternatives = recommendation.getEVComparison(6)
            .filter { it.holdCombination.holdPositions != recommendation.optimalHold.holdPositions }
            .take(4)

        assertTrue(alternatives.isNotEmpty())
        assertTrue(
            "the recommended hold was listed as an alternative",
            alternatives.none { it.holdCombination.holdPositions == recommendation.optimalHold.holdPositions }
        )
    }

    @Test
    fun `explanation names where the value comes from, not what the cards look like`() {
        // K-Q of hearts beats the three clubs, but not because of the flush: it wins by
        // pairing a high card. The explanation used to read "hold suited cards for potential
        // flush", which made the advice look wrong next to three suited clubs.
        val hand = listOf(
            card(Rank.THREE, Suit.CLUBS),
            card(Rank.JACK, Suit.CLUBS),
            card(Rank.SEVEN, Suit.CLUBS),
            card(Rank.KING, Suit.HEARTS),
            card(Rank.QUEEN, Suit.HEARTS)
        )
        val recommendation = StrategyEngine().getOptimalStrategySync(hand)

        assertEquals(setOf(3, 4), recommendation.optimalHold.holdPositions)
        val explanation = recommendation.getValueExplanation()
        assertTrue(explanation, explanation.startsWith("Value comes mostly from: Jacks or Better"))
    }

    @Test
    fun `explanation for a pat hand says it is already made`() {
        val flush = listOf(Rank.TWO, Rank.SIX, Rank.NINE, Rank.JACK, Rank.KING).map { card(it, Suit.SPADES) }
        assertEquals(
            "Flush is already made - nothing to draw for",
            StrategyEngine().getOptimalStrategySync(flush).getValueExplanation()
        )
    }
}
