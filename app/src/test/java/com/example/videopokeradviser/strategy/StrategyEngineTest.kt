package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import org.junit.Test
import org.junit.Assert.*
import org.junit.Before

class StrategyEngineTest {
    
    private lateinit var strategyEngine: StrategyEngine
    private lateinit var recommendationEngine: RecommendationEngine
    
    @Before
    fun setup() {
        strategyEngine = StrategyEngine()
        recommendationEngine = RecommendationEngine(PayoutTable.FULL_PAY_9_6)
    }
    
    // Helper function to create cards easily
    private fun card(rank: String, suit: String): Card {
        val r = when (rank) {
            "A" -> Rank.ACE
            "K" -> Rank.KING
            "Q" -> Rank.QUEEN
            "J" -> Rank.JACK
            "10" -> Rank.TEN
            "9" -> Rank.NINE
            "8" -> Rank.EIGHT
            "7" -> Rank.SEVEN
            "6" -> Rank.SIX
            "5" -> Rank.FIVE
            "4" -> Rank.FOUR
            "3" -> Rank.THREE
            "2" -> Rank.TWO
            else -> throw IllegalArgumentException("Invalid rank: $rank")
        }
        
        val s = when (suit.lowercase()) {
            "h", "hearts" -> Suit.HEARTS
            "d", "diamonds" -> Suit.DIAMONDS
            "c", "clubs" -> Suit.CLUBS
            "s", "spades" -> Suit.SPADES
            else -> throw IllegalArgumentException("Invalid suit: $suit")
        }
        
        return Card(r, s)
    }
    
    // Helper to create a hand from string notation like "Ah Ks Qd Jc 10h"
    private fun hand(vararg cards: String): List<Card> {
        return cards.map { cardStr ->
            val rank = if (cardStr.startsWith("10")) cardStr.substring(0, 2) else cardStr.substring(0, 1)
            val suit = cardStr.substring(rank.length)
            card(rank, suit)
        }
    }
    
    // Helper to assert optimal hold positions
    private fun assertOptimalHold(cards: List<Card>, expectedHoldPositions: Set<Int>, description: String) {
        val recommendation = strategyEngine.getOptimalStrategySync(cards)
        val actualHoldPositions = recommendation.optimalHold.holdPositions
        
        assertEquals(
            "For hand $description: ${cards.joinToString { it.toString() }}\n" +
            "Expected to hold positions $expectedHoldPositions (${expectedHoldPositions.map { cards[it] }})\n" +
            "But recommended positions $actualHoldPositions (${actualHoldPositions.map { cards[it] }})",
            expectedHoldPositions,
            actualHoldPositions
        )
    }
    
    @Test
    fun testPairs() {
        // High pairs (Jacks or Better) - always hold the pair
        assertOptimalHold(
            hand("Ah", "As", "7d", "3c", "2h"),
            setOf(0, 1),
            "Pair of Aces"
        )
        
        assertOptimalHold(
            hand("Kh", "Ks", "9d", "4c", "2h"),
            setOf(0, 1),
            "Pair of Kings"
        )
        
        assertOptimalHold(
            hand("Qh", "Qs", "8d", "5c", "3h"),
            setOf(0, 1),
            "Pair of Queens"
        )
        
        assertOptimalHold(
            hand("Jh", "Js", "7d", "4c", "2h"),
            setOf(0, 1),
            "Pair of Jacks"
        )
        
        // Low pairs - hold the pair (not high cards)
        assertOptimalHold(
            hand("2d", "8s", "4s", "4d", "3s"),
            setOf(2, 3),
            "Pair of 4s with mixed cards"
        )
        
        assertOptimalHold(
            hand("10h", "10s", "7d", "4c", "2h"),
            setOf(0, 1),
            "Pair of 10s"
        )
        
        assertOptimalHold(
            hand("5h", "5s", "Kd", "Ac", "Qh"),
            setOf(0, 1),
            "Pair of 5s vs three high cards"
        )
    }
    
    @Test
    fun testTwoPair() {
        // Two pair - hold both pairs
        assertOptimalHold(
            hand("Ah", "As", "7d", "7c", "2h"),
            setOf(0, 1, 2, 3),
            "Two pair: Aces and 7s"
        )
        
        assertOptimalHold(
            hand("Kh", "Ks", "3d", "3c", "9h"),
            setOf(0, 1, 2, 3),
            "Two pair: Kings and 3s"
        )
    }
    
    @Test
    fun testThreeOfAKind() {
        // Three of a kind - hold the trips
        assertOptimalHold(
            hand("Ah", "As", "Ad", "7c", "2h"),
            setOf(0, 1, 2),
            "Three Aces"
        )
        
        assertOptimalHold(
            hand("7h", "7s", "7d", "Kc", "2h"),
            setOf(0, 1, 2),
            "Three 7s"
        )
    }
    
    @Test
    fun testStraights() {
        // Made straights - hold all 5 cards
        assertOptimalHold(
            hand("Ah", "2s", "3d", "4c", "5h"),
            setOf(0, 1, 2, 3, 4),
            "A-2-3-4-5 straight (wheel)"
        )
        
        assertOptimalHold(
            hand("10h", "Js", "Qd", "Kc", "Ah"),
            setOf(0, 1, 2, 3, 4),
            "10-J-Q-K-A straight"
        )
        
        assertOptimalHold(
            hand("6h", "7s", "8d", "9c", "10h"),
            setOf(0, 1, 2, 3, 4),
            "6-7-8-9-10 straight"
        )
    }
    
    @Test
    fun testFlushes() {
        // Made flushes - hold all 5 cards
        assertOptimalHold(
            hand("Ah", "7h", "3h", "9h", "Jh"),
            setOf(0, 1, 2, 3, 4),
            "Ace-high flush"
        )
        
        assertOptimalHold(
            hand("2s", "5s", "8s", "Js", "Ks"),
            setOf(0, 1, 2, 3, 4),
            "King-high flush"
        )
    }
    
    @Test
    fun testFullHouse() {
        // Full house - hold all 5 cards
        assertOptimalHold(
            hand("Ah", "As", "Ad", "7c", "7h"),
            setOf(0, 1, 2, 3, 4),
            "Aces full of 7s"
        )
        
        assertOptimalHold(
            hand("3h", "3s", "3d", "Kc", "Kh"),
            setOf(0, 1, 2, 3, 4),
            "3s full of Kings"
        )
    }
    
    @Test
    fun testFourOfAKind() {
        // Four of a kind - hold all four (discard kicker)
        assertOptimalHold(
            hand("Ah", "As", "Ad", "Ac", "7h"),
            setOf(0, 1, 2, 3),
            "Four Aces"
        )
        
        assertOptimalHold(
            hand("7h", "7s", "7d", "7c", "Kh"),
            setOf(0, 1, 2, 3),
            "Four 7s"
        )
    }
    
    @Test
    fun testHighCards() {
        // Single high cards - hold the highest
        assertOptimalHold(
            hand("Ah", "8s", "5d", "3c", "2h"),
            setOf(0),
            "Ace high with low cards"
        )
        
        assertOptimalHold(
            hand("Kh", "9s", "6d", "4c", "2h"),
            setOf(0),
            "King high with low cards"
        )
        
        // Two high cards unsuited
        assertOptimalHold(
            hand("Ah", "Ks", "7d", "4c", "2h"),
            setOf(0, 1),
            "Ace-King unsuited"
        )
        
        assertOptimalHold(
            hand("Qh", "Js", "8d", "5c", "3h"),
            setOf(0, 1),
            "Queen-Jack unsuited"
        )
    }
    
    @Test
    fun testSuitedCards() {
        // Two high cards suited - better than unsuited
        assertOptimalHold(
            hand("Ah", "Kh", "7d", "4c", "2s"),
            setOf(0, 1),
            "Ace-King suited"
        )
        
        // Suited connectors
        assertOptimalHold(
            hand("Jh", "10h", "7d", "4c", "2s"),
            setOf(0, 1),
            "Jack-10 suited"
        )
    }
    
    @Test
    fun testDrawingHands() {
        // Four to flush - keep the four suited cards
        assertOptimalHold(
            hand("Ah", "Kh", "9h", "7h", "2s"),
            setOf(0, 1, 2, 3),
            "Four hearts to flush"
        )
        
        // Open-ended straight draw
        assertOptimalHold(
            hand("8h", "9s", "10d", "Jc", "2h"),
            setOf(0, 1, 2, 3),
            "Open-ended straight draw 8-9-10-J"
        )
        
        // Inside straight draw (less favorable) - should prefer high cards
        // Hold the two LOWEST unsuited high cards, not all three. The ace is discarded
        // because it can only end a straight, so J-Q has more ways to improve.
        // Exact EV: J-Q 0.4884, J-Q-A 0.4681. Matches the published rule, "2 unsuited high
        // cards - if more than 2, pick the lowest 2". The old lookup table held all three.
        assertOptimalHold(
            hand("8h", "9s", "Jd", "Qc", "Ah"),
            setOf(2, 3),
            "Three unsuited high cards - hold the lowest two"
        )
    }
    
    @Test
    fun testComplexDecisions() {
        // Three to a royal beats four to a flush, which in turn beats the low pair.
        // Exact EV: A-K-Q suited 1.3867, four to the flush 1.3404, the pair of sevens 0.8237.
        // That ordering matches the published strategy; the old lookup table picked the
        // four-flush, which cost 0.046 coins here.
        assertOptimalHold(
            hand("7h", "7s", "Ah", "Kh", "Qh"),
            setOf(2, 3, 4),
            "Three to a royal beats four to a flush"
        )
        
        // Pair vs four-card straight draw
        assertOptimalHold(
            hand("7h", "7s", "8d", "9c", "10h"),
            setOf(0, 1), // Low pair usually beats inside straight draw
            "Low pair vs four-card straight draw"
        )
    }
    
    @Test
    fun testWorstHands() {
        // Complete junk - discard all
        assertOptimalHold(
            hand("2h", "5s", "7d", "9c", "Jh"),
            setOf(4), // Hold the Jack (high card)
            "Jack-high junk"
        )
        
        assertOptimalHold(
            hand("2h", "4s", "6d", "8c", "10h"),
            setOf(), // Discard all - no high cards
            "Complete junk - no high cards"
        )
    }
    
    @Test
    fun testRoyalFlush() {
        // Royal flush - hold all
        assertOptimalHold(
            hand("10h", "Jh", "Qh", "Kh", "Ah"),
            setOf(0, 1, 2, 3, 4),
            "Royal flush in hearts"
        )
        
        // Four to royal - very strong draw
        assertOptimalHold(
            hand("10h", "Jh", "Qh", "Kh", "2s"),
            setOf(0, 1, 2, 3),
            "Four to royal flush"
        )
    }
    
    @Test
    fun testStraightFlush() {
        // Straight flush - hold all
        assertOptimalHold(
            hand("5h", "6h", "7h", "8h", "9h"),
            setOf(0, 1, 2, 3, 4),
            "9-high straight flush"
        )
        
        // Four to straight flush
        assertOptimalHold(
            hand("5h", "6h", "7h", "8h", "2s"),
            setOf(0, 1, 2, 3),
            "Four to straight flush"
        )
    }
}