package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

data class StrategyRecommendation(
    val optimalHold: HoldCombination,
    val allCombinations: List<HoldCombination>,
    val currentHand: PokerHand,
    val originalCards: List<Card>,
    val payoutTable: PayoutTable
) {
    
    val decision: HoldDiscardDecision by lazy {
        HoldDiscardDecision.fromHoldCombination(optimalHold, originalCards)
    }
    
    private val evCalculator by lazy {
        ExpectedValueCalculator(payoutTable)
    }
    
    fun getDetailedEVForOptimal(): ExpectedValueCalculator.DetailedEV {
        return evCalculator.calculateDetailedEV(originalCards, optimalHold.holdPositions)
    }
    
    fun getDetailedEVForAllCombinations(): List<ExpectedValueCalculator.DetailedEV> {
        return allCombinations.map { combination ->
            evCalculator.calculateDetailedEV(originalCards, combination.holdPositions)
        }
    }
    
    fun getEVComparison(limit: Int = 5): List<ExpectedValueCalculator.DetailedEV> {
        return getDetailedEVForAllCombinations()
            .sortedByDescending { it.totalExpectedValue }
            .take(limit)
    }
    
    fun getHoldMessage(): String {
        return when (optimalHold.holdPositions.size) {
            0 -> "Discard all cards"
            5 -> "Hold all cards - you have ${currentHand.getDisplayString()}"
            else -> optimalHold.description
        }
    }
    
    fun getExpectedValueMessage(): String {
        return "Expected value: ${String.format("%.2f", optimalHold.expectedValue)} coins"
    }
    
    fun getAlternatives(limit: Int = 3): List<HoldCombination> {
        return allCombinations.drop(1).take(limit)
    }
    
    fun getCurrentPayoutMessage(payoutTable: PayoutTable): String {
        val payout = getHandPayout(currentHand, payoutTable)
        return if (payout > 0) {
            "Current hand pays: $payout coins (${currentHand.getDisplayString()})"
        } else {
            "Current hand: ${currentHand.getDisplayString()} (no payout)"
        }
    }
    
    private fun getHandPayout(hand: PokerHand, payoutTable: PayoutTable): Int {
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
}