package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected values are enumerated, so they can be checked against figures worked out by hand
 * rather than against the implementation's own output.
 */
class ExpectedValueCalculatorTest {

    private val calculator = ExpectedValueCalculator(PayoutTable.FULL_PAY_9_6)

    private fun c(rank: Rank, suit: Suit) = Card(rank, suit)

    @Test
    fun `holding a made flush pays the flush payout exactly`() {
        val flush = listOf(
            c(Rank.TWO, Suit.HEARTS), c(Rank.FIVE, Suit.HEARTS), c(Rank.NINE, Suit.HEARTS),
            c(Rank.JACK, Suit.HEARTS), c(Rank.KING, Suit.HEARTS)
        )

        val ev = calculator.calculateDetailedEV(flush, setOf(0, 1, 2, 3, 4)).totalExpectedValue

        assertEquals(PayoutTable.FULL_PAY_9_6.flush.toDouble(), ev, 1e-9)
    }

    @Test
    fun `holding a made royal pays the royal payout exactly`() {
        val royal = listOf(
            c(Rank.TEN, Suit.SPADES), c(Rank.JACK, Suit.SPADES), c(Rank.QUEEN, Suit.SPADES),
            c(Rank.KING, Suit.SPADES), c(Rank.ACE, Suit.SPADES)
        )

        val ev = calculator.calculateDetailedEV(royal, setOf(0, 1, 2, 3, 4)).totalExpectedValue

        assertEquals(PayoutTable.FULL_PAY_9_6.royalFlush.toDouble(), ev, 1e-9)
    }

    @Test
    fun `four to a royal matches the hand-computed value`() {
        // T-J-Q-K of hearts, drawing one card from the 47 unseen:
        //   A-H royal 800, 9-H straight flush 50, 7 other hearts flush 7*6 = 42,
        //   three 9s and three aces off-suit straight 6*4 = 24,
        //   nine J/Q/K off-suit jacks or better 9*1 = 9.
        //   (800 + 50 + 42 + 24 + 9) / 47 = 925/47
        val hand = listOf(
            c(Rank.TEN, Suit.HEARTS), c(Rank.JACK, Suit.HEARTS), c(Rank.QUEEN, Suit.HEARTS),
            c(Rank.KING, Suit.HEARTS), c(Rank.TWO, Suit.CLUBS)
        )

        val ev = calculator.calculateDetailedEV(hand, setOf(0, 1, 2, 3)).totalExpectedValue

        assertEquals(925.0 / 47.0, ev, 1e-9)
    }

    @Test
    fun `three to a flush completes at the true rate`() {
        // Ten of the suit remain among 47 unseen; C(10,2)/C(47,2) = 45/1081.
        val hand = listOf(
            c(Rank.THREE, Suit.CLUBS), c(Rank.SEVEN, Suit.CLUBS), c(Rank.EIGHT, Suit.CLUBS),
            c(Rank.ACE, Suit.SPADES), c(Rank.JACK, Suit.DIAMONDS)
        )

        val flushProbability = calculator.calculateDetailedEV(hand, setOf(0, 1, 2))
            .breakdown.filter { it.handType == HandRanking.FLUSH }
            .sumOf { it.probability }

        // The old hard-coded constant was 0.191489 - off by a factor of about 4.6.
        assertEquals(45.0 / 1081.0, flushProbability, 1e-9)
    }

    @Test
    fun `probabilities sum to one`() {
        val hand = listOf(
            c(Rank.SEVEN, Suit.CLUBS), c(Rank.ACE, Suit.SPADES), c(Rank.JACK, Suit.DIAMONDS),
            c(Rank.THREE, Suit.CLUBS), c(Rank.EIGHT, Suit.CLUBS)
        )

        for (holdSize in 0..5) {
            val positions = (0 until holdSize).toSet()
            val total = calculator.calculateDetailedEV(hand, positions)
                .breakdown.sumOf { it.probability }
            assertEquals("hold size $holdSize", 1.0, total, 1e-9)
        }
    }

    @Test
    fun `two high cards beat a bare three card flush draw`() {
        // The hand that exposed the old calculator: it valued the flush draw at 1.16 against
        // 0.19 for A-J, contradicting the strategy table's recommendation on the same screen.
        val hand = listOf(
            c(Rank.SEVEN, Suit.CLUBS), c(Rank.ACE, Suit.SPADES), c(Rank.JACK, Suit.DIAMONDS),
            c(Rank.THREE, Suit.CLUBS), c(Rank.EIGHT, Suit.CLUBS)
        )

        val highCards = calculator.calculateDetailedEV(hand, setOf(1, 2)).totalExpectedValue
        val flushDraw = calculator.calculateDetailedEV(hand, setOf(0, 3, 4)).totalExpectedValue

        assertTrue("A-J ($highCards) should beat the flush draw ($flushDraw)", highCards > flushDraw)
    }

    @Test
    fun `the recommended hold has the best expected value on this hand`() {
        val hand = listOf(
            c(Rank.SEVEN, Suit.CLUBS), c(Rank.ACE, Suit.SPADES), c(Rank.JACK, Suit.DIAMONDS),
            c(Rank.THREE, Suit.CLUBS), c(Rank.EIGHT, Suit.CLUBS)
        )

        val recommendation = StrategyEngine().getOptimalStrategySync(hand)
        val best = recommendation.getEVComparison(32).first()

        assertEquals(best.holdCombination.holdPositions, recommendation.optimalHold.holdPositions)
    }

    @Test
    fun `a low pair is worth more than nothing but does not pay directly`() {
        val hand = listOf(
            c(Rank.FOUR, Suit.CLUBS), c(Rank.FOUR, Suit.DIAMONDS), c(Rank.KING, Suit.SPADES),
            c(Rank.NINE, Suit.HEARTS), c(Rank.TWO, Suit.CLUBS)
        )

        val detailed = calculator.calculateDetailedEV(hand, setOf(0, 1))

        // Pairs below jacks pay nothing, so they contribute zero despite being likely.
        val lowPairRows = detailed.breakdown.filter { it.handType == HandRanking.PAIR && it.payout == 0 }
        assertTrue(lowPairRows.isNotEmpty())
        assertTrue(lowPairRows.all { it.contribution == 0.0 })

        // The hold still has value through trips, full houses and quads.
        assertTrue(detailed.totalExpectedValue > 0.4)
    }

    @Test
    fun `advice follows the machine's pay table`() {
        // Four to a flush against three to a royal. On 9/6 the flush is worth chasing; on
        // 6/5 it pays too little and the royal draw wins. A strategy hard-coded for 9/6
        // cannot express this, which is why the lookup table was replaced.
        val hand = listOf(
            c(Rank.KING, Suit.SPADES), c(Rank.ACE, Suit.SPADES), c(Rank.TEN, Suit.SPADES),
            c(Rank.QUEEN, Suit.HEARTS), c(Rank.SEVEN, Suit.SPADES)
        )

        val onFullPay = RecommendationEngine(PayoutTable.FULL_PAY_9_6)
            .getRecommendation(hand).optimalHold.holdPositions
        val onShortPay = RecommendationEngine(PayoutTable.SHORT_6_5)
            .getRecommendation(hand).optimalHold.holdPositions

        assertEquals(setOf(0, 1, 2, 4), onFullPay)   // four to the flush
        assertEquals(setOf(0, 1, 2), onShortPay)     // three to the royal
    }

    @Test
    fun `a tie is broken by drawing rather than standing pat`() {
        // Four aces plus a kicker: standing pat and discarding the kicker both return 25.
        // Drawing costs nothing here and is what pays off under kicker-bonus variants.
        val fourAces = listOf(
            c(Rank.ACE, Suit.HEARTS), c(Rank.ACE, Suit.SPADES), c(Rank.ACE, Suit.DIAMONDS),
            c(Rank.ACE, Suit.CLUBS), c(Rank.SEVEN, Suit.HEARTS)
        )

        val recommendation = StrategyEngine().getOptimalStrategySync(fourAces)

        assertEquals(setOf(0, 1, 2, 3), recommendation.optimalHold.holdPositions)
        assertEquals(25.0, recommendation.optimalHold.expectedValue, 1e-9)
    }
}
