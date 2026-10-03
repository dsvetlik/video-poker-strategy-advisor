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
    
    /**
     * Says where the recommended hold's value comes from, read off the same outcome counts
     * that produced its expected value.
     *
     * This replaced rules of thumb keyed on what the held cards look like, which gave wrong
     * reasons: K-Q of hearts was explained as "hold suited cards for potential flush" when
     * nearly all of its value is pairing the king or queen.
     */
    fun getValueExplanation(): String {
        val paying = getDetailedEVForOptimal().breakdown
            .filter { it.contribution > 0 }
            .sortedByDescending { it.contribution }
        if (paying.isEmpty()) return "No draw from this hold can pay"
        
        if (optimalHold.holdPositions.size == 5) {
            return "${outcomeName(paying.first())} is already made - nothing to draw for"
        }
        
        val outcomes = paying.take(3).joinToString(", ") {
            "${outcomeName(it)} (${formatChance(it.probability)})"
        }
        return "Value comes mostly from: $outcomes"
    }
    
    // The only pair that pays is jacks or better, so call it that.
    private fun outcomeName(outcome: ExpectedValueCalculator.EVBreakdown): String =
        if (outcome.handType == HandRanking.PAIR) "Jacks or Better" else outcome.handType.displayName
    
    private fun formatChance(probability: Double): String {
        val percent = probability * 100
        return when {
            percent >= 10 -> String.format("%.0f%%", percent)
            percent >= 1 -> String.format("%.1f%%", percent)
            else -> String.format("%.2f%%", percent)
        }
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