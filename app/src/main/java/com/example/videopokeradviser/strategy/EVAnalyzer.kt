package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

class EVAnalyzer(private val payoutTable: PayoutTable) {
    
    data class HandAnalysis(
        val currentHandPayout: Int,
        val currentHandEV: Double,
        val optimalPlayEV: Double,
        val evDifference: Double,
        val recommendation: String,
        val topAlternatives: List<AlternativePlay>
    )
    
    data class AlternativePlay(
        val description: String,
        val expectedValue: Double,
        val evDifference: Double, // Difference from optimal
        val topContributions: List<String>
    )
    
    fun analyzeHand(cards: List<Card>): HandAnalysis {
        val evCalculator = ExpectedValueCalculator(payoutTable)
        val engine = RecommendationEngine(payoutTable)
        val recommendation = engine.getRecommendation(cards)
        
        // Current hand analysis
        val currentHand = recommendation.currentHand
        val currentPayout = getCurrentHandPayout(currentHand)
        val currentEV = if (currentPayout > 0) currentPayout.toDouble() else 0.0
        
        // Optimal play analysis
        val optimalEV = recommendation.getDetailedEVForOptimal()
        
        // Alternative plays
        val allEVs = recommendation.getDetailedEVForAllCombinations()
        val topAlternatives = allEVs
            .filter { it.totalExpectedValue != optimalEV.totalExpectedValue }
            .sortedByDescending { it.totalExpectedValue }
            .take(3)
            .map { detailedEV ->
                AlternativePlay(
                    description = detailedEV.holdCombination.description,
                    expectedValue = detailedEV.totalExpectedValue,
                    evDifference = detailedEV.totalExpectedValue - optimalEV.totalExpectedValue,
                    topContributions = detailedEV.getTopContributions(3).map { contribution ->
                        "${contribution.handType.displayName}: ${contribution.getProbabilityPercentage()} (${contribution.getContributionFormatted()} coins)"
                    }
                )
            }
        
        return HandAnalysis(
            currentHandPayout = currentPayout,
            currentHandEV = currentEV,
            optimalPlayEV = optimalEV.totalExpectedValue,
            evDifference = optimalEV.totalExpectedValue - currentEV,
            recommendation = recommendation.decision.getDecisionSummary(),
            topAlternatives = topAlternatives
        )
    }
    
    fun generateEVReport(cards: List<Card>): String {
        val analysis = analyzeHand(cards)
        val evCalculator = ExpectedValueCalculator(payoutTable)
        val engine = RecommendationEngine(payoutTable)
        val recommendation = engine.getRecommendation(cards)
        val optimalEV = recommendation.getDetailedEVForOptimal()
        
        val report = StringBuilder()
        
        // Header
        report.appendLine("=== VIDEO POKER HAND ANALYSIS ===")
        report.appendLine("Cards: ${cards.joinToString(" ")}")
        report.appendLine("Current Hand: ${recommendation.currentHand.getDisplayString()}")
        report.appendLine()
        
        // Current situation
        report.appendLine("CURRENT SITUATION:")
        if (analysis.currentHandPayout > 0) {
            report.appendLine("• Current hand pays: ${analysis.currentHandPayout} coins")
        } else {
            report.appendLine("• Current hand: No payout")
        }
        report.appendLine()
        
        // Optimal play
        report.appendLine("OPTIMAL STRATEGY:")
        report.appendLine("• Recommendation: ${analysis.recommendation}")
        report.appendLine("• Expected Value: ${optimalEV.getFormattedEV()} coins")
        if (analysis.evDifference > 0) {
            report.appendLine("• EV Improvement: +${String.format("%.3f", analysis.evDifference)} coins")
        }
        report.appendLine()
        
        // EV Breakdown for optimal play
        report.appendLine("EXPECTED VALUE BREAKDOWN (Optimal Play):")
        optimalEV.getTopContributions().forEach { contribution ->
            if (contribution.contribution > 0) {
                report.appendLine("• ${contribution.handType.displayName}: ${contribution.getProbabilityPercentage()} chance, ${contribution.payout}:1 payout → ${contribution.getContributionFormatted()} coins")
            }
        }
        report.appendLine()
        
        // Alternative plays
        if (analysis.topAlternatives.isNotEmpty()) {
            report.appendLine("TOP ALTERNATIVE PLAYS:")
            analysis.topAlternatives.forEachIndexed { index, alternative ->
                report.appendLine("${index + 2}. ${alternative.description}")
                report.appendLine("   Expected Value: ${String.format("%.3f", alternative.expectedValue)} coins")
                report.appendLine("   EV Difference: ${String.format("%.3f", alternative.evDifference)} coins")
                if (alternative.topContributions.isNotEmpty()) {
                    report.appendLine("   Main contributors: ${alternative.topContributions.take(2).joinToString(", ")}")
                }
                report.appendLine()
            }
        }
        
        // Summary
        report.appendLine("SUMMARY:")
        report.appendLine("• Payout Table: ${payoutTable.name}")
        payoutTable.getExpectedReturn()?.let {
            report.appendLine("• Expected Return: ${(it * 100).format(2)}%")
        }
        if (analysis.evDifference > 0) {
            report.appendLine("• Following optimal strategy improves your expected return by ${String.format("%.3f", analysis.evDifference)} coins per hand")
        } else {
            report.appendLine("• You're already holding the optimal combination!")
        }
        
        return report.toString()
    }
    
    private fun getCurrentHandPayout(hand: PokerHand): Int {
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
    
    private fun Double.format(decimals: Int): String = String.format("%.${decimals}f", this)
}