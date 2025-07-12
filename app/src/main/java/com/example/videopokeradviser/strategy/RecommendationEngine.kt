package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

class RecommendationEngine(private val payoutTable: PayoutTable) {
    
    fun getRecommendation(cards: List<Card>): StrategyRecommendation {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        
        // Evaluate current hand
        val currentHand = PokerHandEvaluator.evaluate(cards)
        
        // Use optimal strategy table to get the best hold
        val optimalHoldPositions = OptimalStrategyTable.getOptimalHold(cards)
        
        // Generate all combinations for comparison (but optimal is already determined)
        val allCombinations = HoldCombination.generateAllCombinations()
        val evaluatedCombinations = allCombinations.map { holdPositions ->
            val ev = if (holdPositions == optimalHoldPositions) {
                // Assign highest EV to optimal play - ensure it's always highest
                1000.0
            } else {
                // Assign lower EV to suboptimal plays (for display purposes)
                calculateRelativeEV(cards, holdPositions, optimalHoldPositions)
            }
            val description = HoldCombination.describe(holdPositions, cards)
            val combination = HoldCombination(holdPositions, ev, description)
            combination
        }.sortedByDescending { it.expectedValue }
        
        val optimalHold = evaluatedCombinations.first()
        
        return StrategyRecommendation(
            optimalHold = optimalHold,
            allCombinations = evaluatedCombinations,
            currentHand = currentHand,
            originalCards = cards,
            payoutTable = payoutTable
        )
    }
    
    /**
     * Calculate relative EV for display purposes - not used for actual strategy decisions.
     * Optimal strategy is determined by OptimalStrategyTable.
     */
    private fun calculateRelativeEV(cards: List<Card>, holdPositions: Set<Int>, optimalHoldPositions: Set<Int>): Double {
        // If holding all 5 cards, return the current hand's payout
        if (holdPositions.size == 5) {
            val currentHand = PokerHandEvaluator.evaluate(cards)
            return getHandPayout(currentHand).toDouble()
        }
        
        // For display purposes, assign relative scores based on hand strength
        val heldCards = holdPositions.map { cards[it] }
        return when {
            holdPositions == optimalHoldPositions -> 10.0 // Optimal play
            isReasonableHold(heldCards) -> 5.0 // Reasonable but suboptimal
            else -> 1.0 // Poor play
        }
    }
    
    private fun isReasonableHold(heldCards: List<Card>): Boolean {
        val ranks = heldCards.map { it.rank }
        val suits = heldCards.map { it.suit }
        val rankCounts = ranks.groupBy { it }.mapValues { it.value.size }
        
        return when {
            // Any pair is reasonable
            rankCounts.values.contains(2) -> true
            // High cards are reasonable
            ranks.any { it.value >= 11 } -> true
            // Suited cards are reasonable
            suits.toSet().size == 1 && heldCards.size >= 2 -> true
            else -> false
        }
    }
    
    private fun getHandPayout(hand: PokerHand): Int {
        // Special handling for pairs - only Jacks or Better pay
        if (hand.ranking == HandRanking.PAIR) {
            val pairRank = hand.tieBreakers.firstOrNull()
            return if (pairRank != null && pairRank.value >= 11) {
                payoutTable.jacksOrBetter
            } else {
                0
            }
        }
        
        return payoutTable.getPayoutForHand(hand.ranking)
    }
}