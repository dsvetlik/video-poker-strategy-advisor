package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

data class HoldDiscardDecision(
    val holdCards: List<Card>,
    val discardCards: List<Card>,
    val holdPositions: Set<Int>,
    val discardPositions: Set<Int>,
    val expectedValue: Double,
    val reasoning: String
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
        return "$summary\n$evText\n$reasoning"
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
            originalCards: List<Card>,
            reasoning: String = ""
        ): HoldDiscardDecision {
            val holdCards = combination.getHoldCards(originalCards)
            val discardPositions = combination.getDiscardPositions()
            val discardCards = discardPositions.map { originalCards[it] }
            
            return HoldDiscardDecision(
                holdCards = holdCards,
                discardCards = discardCards,
                holdPositions = combination.holdPositions,
                discardPositions = discardPositions,
                expectedValue = combination.expectedValue,
                reasoning = reasoning.ifEmpty { generateReasoning(combination, originalCards) }
            )
        }
        
        private fun generateReasoning(combination: HoldCombination, cards: List<Card>): String {
            val heldCards = combination.getHoldCards(cards)
            val currentHand = if (cards.size == 5) PokerHandEvaluator.evaluate(cards) else null
            
            return when (combination.holdPositions.size) {
                0 -> "No valuable cards to hold - draw 5 new cards for best chance"
                
                1 -> {
                    val card = heldCards.first()
                    if (card.rank.value >= 11) {
                        "Hold high card (${card.rank.symbol}) for potential pair of Jacks or better"
                    } else {
                        "Hold ${card.rank.symbol} as best available option"
                    }
                }
                
                2 -> {
                    val ranks = heldCards.map { it.rank }
                    val suits = heldCards.map { it.suit }
                    when {
                        ranks[0] == ranks[1] -> {
                            if (ranks[0].value >= 11) {
                                "Hold pair of ${ranks[0].symbol}s - already pays 1:1"
                            } else {
                                "Hold low pair of ${ranks[0].symbol}s - can improve to two pair or better"
                            }
                        }
                        suits[0] == suits[1] -> "Hold suited cards for potential flush"
                        ranks.all { it.value >= 11 } -> "Hold two high cards for potential pairs"
                        else -> "Hold these cards for best drawing potential"
                    }
                }
                
                3 -> {
                    currentHand?.let { hand ->
                        when (hand.ranking) {
                            HandRanking.THREE_OF_A_KIND -> "Hold three of a kind - strong hand with potential for full house or four of a kind"
                            HandRanking.PAIR -> "Hold pair with kicker for potential improvement"
                            else -> "Hold three cards for flush or straight potential"
                        }
                    } ?: "Hold three cards for drawing potential"
                }
                
                4 -> {
                    val heldRanks = heldCards.map { it.rank }
                    val heldSuits = heldCards.map { it.suit }
                    val rankCounts = heldRanks.groupBy { it }.mapValues { it.value.size }
                    
                    when {
                        rankCounts.values.contains(4) -> "Hold four of a kind"
                        rankCounts.values.contains(3) -> "Hold three of a kind with kicker"
                        rankCounts.values.contains(2) -> "Hold pair with kickers (usually suboptimal)"
                        heldSuits.toSet().size == 1 -> "Hold four to flush"
                        else -> "Hold four cards for drawing potential"
                    }
                }
                
                5 -> {
                    currentHand?.let { hand ->
                        "Hold all cards - you have ${hand.getDisplayString()}"
                    } ?: "Hold all cards"
                }
                
                else -> "Hold selected cards for optimal expected value"
            }
        }
    }
}