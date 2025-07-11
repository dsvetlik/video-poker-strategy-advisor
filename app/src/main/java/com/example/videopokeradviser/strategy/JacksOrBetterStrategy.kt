package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

class JacksOrBetterStrategy(private val payoutTable: PayoutTable) {
    
    private val strategyCache = mutableMapOf<String, HoldCombination>()
    
    fun getOptimalPlay(cards: List<Card>): StrategyRecommendation {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        
        // Check cache first
        val handKey = createHandKey(cards)
        val cachedResult = strategyCache[handKey]
        if (cachedResult != null) {
            return StrategyRecommendation(
                optimalHold = cachedResult,
                allCombinations = listOf(cachedResult),
                currentHand = PokerHandEvaluator.evaluate(cards)
            )
        }
        
        // Calculate expected values for all hold combinations
        val allCombinations = HoldCombination.generateAllCombinations()
        val evaluatedCombinations = allCombinations.map { holdPositions ->
            val ev = calculateExpectedValue(cards, holdPositions)
            val description = HoldCombination.describe(holdPositions, cards)
            HoldCombination(holdPositions, ev, description)
        }.sortedByDescending { it.expectedValue }
        
        val optimal = evaluatedCombinations.first()
        
        // Cache the result
        strategyCache[handKey] = optimal
        
        return StrategyRecommendation(
            optimalHold = optimal,
            allCombinations = evaluatedCombinations,
            currentHand = PokerHandEvaluator.evaluate(cards)
        )
    }
    
    private fun calculateExpectedValue(cards: List<Card>, holdPositions: Set<Int>): Double {
        // If holding all 5 cards, return the payout for current hand
        if (holdPositions.size == 5) {
            val currentHand = PokerHandEvaluator.evaluate(cards)
            return getHandPayout(currentHand).toDouble()
        }
        
        // For partial holds, use strategic heuristics
        // This is a simplified approach - full calculation would require 
        // enumerating all possible draws from remaining deck
        return calculateHeuristicExpectedValue(cards, holdPositions)
    }
    
    private fun calculateHeuristicExpectedValue(cards: List<Card>, holdPositions: Set<Int>): Double {
        val heldCards = holdPositions.map { cards[it] }
        
        when (holdPositions.size) {
            0 -> return 0.0 // Discard all - random draw
            
            1 -> return evaluateSingleCardHold(heldCards[0])
            
            2 -> return evaluateTwoCardHold(heldCards)
            
            3 -> return evaluateThreeCardHold(heldCards)
            
            4 -> return evaluateFourCardHold(heldCards)
            
            else -> return 0.0
        }
    }
    
    private fun evaluateSingleCardHold(card: Card): Double {
        return when {
            card.rank.value >= 11 -> 0.8 // Jack or better
            else -> 0.2 // Low card
        }
    }
    
    private fun evaluateTwoCardHold(cards: List<Card>): Double {
        val ranks = cards.map { it.rank }
        val suits = cards.map { it.suit }
        
        return when {
            // Pair
            ranks[0] == ranks[1] -> {
                if (ranks[0].value >= 11) 6.0 // Jacks or better
                else 2.0 // Low pair
            }
            
            // Suited connectors
            suits[0] == suits[1] && isConnected(ranks[0], ranks[1]) -> 1.5
            
            // Same suit
            suits[0] == suits[1] -> 1.0
            
            // Connected ranks
            isConnected(ranks[0], ranks[1]) -> 0.8
            
            // Two high cards
            ranks.all { it.value >= 11 } -> 1.2
            
            else -> 0.3
        }
    }
    
    private fun evaluateThreeCardHold(cards: List<Card>): Double {
        val hand = PokerHandEvaluator.evaluate(cards + createDummyCards(2))
        return when (hand.ranking) {
            HandRanking.THREE_OF_A_KIND -> 12.0
            HandRanking.PAIR -> if (cards[0].rank.value >= 11) 8.0 else 3.0
            else -> {
                // Check for flush/straight draws
                val suits = cards.map { it.suit }
                if (suits.toSet().size == 1) 2.0 // Flush draw
                else 0.5
            }
        }
    }
    
    private fun evaluateFourCardHold(cards: List<Card>): Double {
        val hand = PokerHandEvaluator.evaluate(cards + createDummyCards(1))
        return when (hand.ranking) {
            HandRanking.FOUR_OF_A_KIND -> 120.0
            HandRanking.THREE_OF_A_KIND -> 15.0
            HandRanking.TWO_PAIR -> 8.0
            HandRanking.PAIR -> if (cards[0].rank.value >= 11) 10.0 else 4.0
            else -> {
                // Check for flush/straight draws
                val suits = cards.map { it.suit }
                if (suits.toSet().size == 1) 5.0 // Four to flush
                else if (isNearStraight(cards.map { it.rank })) 4.0 // Four to straight
                else 1.0
            }
        }
    }
    
    private fun getHandPayout(hand: PokerHand): Int {
        // Special handling for pairs - only Jacks or Better pay
        if (hand.ranking == HandRanking.PAIR) {
            val pairRank = hand.tieBreakers.firstOrNull()
            return if (pairRank != null && pairRank.value >= 11) {
                payoutTable.jacksOrBetter
            } else {
                0 // Low pairs don't pay
            }
        }
        
        return payoutTable.getPayoutForHand(hand.ranking)
    }
    
    private fun isConnected(rank1: Rank, rank2: Rank): Boolean {
        val diff = kotlin.math.abs(rank1.value - rank2.value)
        return diff == 1 || (rank1 == Rank.ACE && rank2 == Rank.TWO) || (rank1 == Rank.TWO && rank2 == Rank.ACE)
    }
    
    private fun isNearStraight(ranks: List<Rank>): Boolean {
        val sortedValues = ranks.map { it.value }.sorted()
        // Check if we can make a straight with one more card
        for (i in 0 until sortedValues.size - 1) {
            if (sortedValues[i + 1] - sortedValues[i] > 2) return false
        }
        return true
    }
    
    private fun createDummyCards(count: Int): List<Card> {
        return (1..count).map { Card(Rank.TWO, Suit.SPADES) }
    }
    
    private fun createHandKey(cards: List<Card>): String {
        return cards.sortedWith(compareBy({ it.rank.value }, { it.suit.ordinal }))
            .joinToString("") { "${it.rank.symbol}${it.suit.symbol}" }
    }
    
    fun clearCache() {
        strategyCache.clear()
    }
    
    fun getCacheSize(): Int {
        return strategyCache.size
    }
}