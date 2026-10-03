package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

data class HoldDiscardDecision(
    val holdCards: List<Card>,
    val discardCards: List<Card>,
    val holdPositions: Set<Int>,
    val discardPositions: Set<Int>,
    val expectedValue: Double
) {
    
    fun getDecisionSummary(): String {
        return when {
            holdPositions.size == 5 -> "Hold all cards"
            holdPositions.isEmpty() -> "Discard all cards"
            holdPositions.size == 1 -> "Hold ${holdCards.first()}, discard the rest"
            discardPositions.size == 1 -> "Discard ${discardCards.first()}, hold the rest"
            else -> "Hold ${holdCards.joinToString(", ")}"
        }
    }
    
    fun getDetailedRecommendation(): String {
        val summary = getDecisionSummary()
        val evText = "Expected value: ${String.format("%.2f", expectedValue)} coins"
        return "$summary\n$evText"
    }
    
    fun isHoldPosition(position: Int): Boolean {
        return holdPositions.contains(position)
    }
    
    fun isDiscardPosition(position: Int): Boolean {
        return discardPositions.contains(position)
    }
    
    companion object {
        fun fromHoldCombination(
            combination: HoldCombination, 
            originalCards: List<Card>
        ): HoldDiscardDecision {
            val discardPositions = combination.getDiscardPositions()
            
            return HoldDiscardDecision(
                holdCards = combination.getHoldCards(originalCards),
                discardCards = discardPositions.map { originalCards[it] },
                holdPositions = combination.holdPositions,
                discardPositions = discardPositions,
                expectedValue = combination.expectedValue
            )
        }
    }
}
