package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

class RecommendationEngine(private val payoutTable: PayoutTable) {
    
    fun getRecommendation(cards: List<Card>): StrategyRecommendation {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        
        // Evaluate current hand
        val currentHand = PokerHandEvaluator.evaluate(cards)
        
        // Which cards to hold comes from the Wizard of Odds table, not from these EV
        // numbers - the table is the authority on the decision.
        val optimalHoldPositions = OptimalStrategyTable.getOptimalHold(cards)

        // The EV figures are purely for display, but they must be real: an earlier version
        // stamped the optimal play with a sentinel of 1000.0 so it would sort first, and
        // that sentinel was shown to the user as "Expected value: 1000.00 coins".
        val evCalculator = ExpectedValueCalculator(payoutTable)
        val evaluatedCombinations = HoldCombination.generateAllCombinations().map { holdPositions ->
            HoldCombination(
                holdPositions,
                evCalculator.calculateDetailedEV(cards, holdPositions).totalExpectedValue,
                HoldCombination.describe(holdPositions, cards)
            )
        }

        // Keep the table's choice at the head of the list rather than sorting it there, so
        // the recommendation never silently changes if a computed EV ranks something else
        // higher.
        val optimalHold = evaluatedCombinations.first { it.holdPositions == optimalHoldPositions }
        val orderedCombinations = listOf(optimalHold) +
            evaluatedCombinations
                .filter { it.holdPositions != optimalHoldPositions }
                .sortedByDescending { it.expectedValue }

        return StrategyRecommendation(
            optimalHold = optimalHold,
            allCombinations = orderedCombinations,
            currentHand = currentHand,
            originalCards = cards,
            payoutTable = payoutTable
        )
    }
}
