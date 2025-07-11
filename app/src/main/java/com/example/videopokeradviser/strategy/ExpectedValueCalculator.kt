package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import kotlin.math.round

class ExpectedValueCalculator(private val payoutTable: PayoutTable) {
    
    data class EVBreakdown(
        val handType: HandRanking,
        val probability: Double,
        val payout: Int,
        val contribution: Double // probability * payout
    ) {
        fun getProbabilityPercentage(): String = "${round(probability * 100 * 100) / 100}%"
        fun getContributionFormatted(): String = String.format("%.3f", contribution)
    }
    
    data class DetailedEV(
        val holdCombination: HoldCombination,
        val totalExpectedValue: Double,
        val breakdown: List<EVBreakdown>
    ) {
        fun getFormattedEV(): String = String.format("%.3f", totalExpectedValue)
        fun getTopContributions(limit: Int = 5): List<EVBreakdown> {
            return breakdown.filter { it.contribution > 0.001 }
                .sortedByDescending { it.contribution }
                .take(limit)
        }
    }
    
    fun calculateDetailedEV(cards: List<Card>, holdPositions: Set<Int>): DetailedEV {
        val combination = HoldCombination(
            holdPositions = holdPositions,
            expectedValue = 0.0, // Will be calculated
            description = HoldCombination.describe(holdPositions, cards)
        )
        
        val breakdown = if (holdPositions.size == 5) {
            // Holding all cards - deterministic outcome
            calculateDeterministicEV(cards)
        } else {
            // Partial hold - probabilistic calculation
            calculateProbabilisticEV(cards, holdPositions)
        }
        
        val totalEV = breakdown.sumOf { it.contribution }
        
        return DetailedEV(
            holdCombination = combination.copy(expectedValue = totalEV),
            totalExpectedValue = totalEV,
            breakdown = breakdown
        )
    }
    
    private fun calculateDeterministicEV(cards: List<Card>): List<EVBreakdown> {
        val hand = PokerHandEvaluator.evaluate(cards)
        val payout = getHandPayout(hand)
        
        return listOf(
            EVBreakdown(
                handType = hand.ranking,
                probability = 1.0,
                payout = payout,
                contribution = payout.toDouble()
            )
        )
    }
    
    private fun calculateProbabilisticEV(cards: List<Card>, holdPositions: Set<Int>): List<EVBreakdown> {
        val heldCards = holdPositions.map { cards[it] }
        val cardsToReplace = 5 - holdPositions.size
        
        return when (holdPositions.size) {
            0 -> calculateRandomDrawEV()
            1 -> calculateSingleCardHoldEV(heldCards[0])
            2 -> calculateTwoCardHoldEV(heldCards)
            3 -> calculateThreeCardHoldEV(heldCards)
            4 -> calculateFourCardHoldEV(heldCards)
            else -> emptyList()
        }
    }
    
    private fun calculateRandomDrawEV(): List<EVBreakdown> {
        // Approximate probabilities for random 5-card draw
        return listOf(
            EVBreakdown(HandRanking.ROYAL_FLUSH, 0.000002, payoutTable.royalFlush, 0.000002 * payoutTable.royalFlush),
            EVBreakdown(HandRanking.STRAIGHT_FLUSH, 0.000014, payoutTable.straightFlush, 0.000014 * payoutTable.straightFlush),
            EVBreakdown(HandRanking.FOUR_OF_A_KIND, 0.000240, payoutTable.fourOfAKind, 0.000240 * payoutTable.fourOfAKind),
            EVBreakdown(HandRanking.FULL_HOUSE, 0.001441, payoutTable.fullHouse, 0.001441 * payoutTable.fullHouse),
            EVBreakdown(HandRanking.FLUSH, 0.001965, payoutTable.flush, 0.001965 * payoutTable.flush),
            EVBreakdown(HandRanking.STRAIGHT, 0.003925, payoutTable.straight, 0.003925 * payoutTable.straight),
            EVBreakdown(HandRanking.THREE_OF_A_KIND, 0.021129, payoutTable.threeOfAKind, 0.021129 * payoutTable.threeOfAKind),
            EVBreakdown(HandRanking.TWO_PAIR, 0.047539, payoutTable.twoPair, 0.047539 * payoutTable.twoPair),
            EVBreakdown(HandRanking.PAIR, 0.121593 * 0.31, payoutTable.jacksOrBetter, 0.121593 * 0.31 * payoutTable.jacksOrBetter), // ~31% are Jacks+
            EVBreakdown(HandRanking.HIGH_CARD, 0.800000, 0, 0.0)
        )
    }
    
    private fun calculateSingleCardHoldEV(card: Card): List<EVBreakdown> {
        val isHighCard = card.rank.value >= 11
        val pairPayout = if (isHighCard) payoutTable.jacksOrBetter else 0
        
        return listOf(
            EVBreakdown(HandRanking.ROYAL_FLUSH, if (isHighCard) 0.000004 else 0.0, payoutTable.royalFlush, 
                (if (isHighCard) 0.000004 else 0.0) * payoutTable.royalFlush),
            EVBreakdown(HandRanking.STRAIGHT_FLUSH, if (isHighCard) 0.000020 else 0.000015, payoutTable.straightFlush,
                (if (isHighCard) 0.000020 else 0.000015) * payoutTable.straightFlush),
            EVBreakdown(HandRanking.FOUR_OF_A_KIND, 0.000426, payoutTable.fourOfAKind, 0.000426 * payoutTable.fourOfAKind),
            EVBreakdown(HandRanking.FULL_HOUSE, 0.008511, payoutTable.fullHouse, 0.008511 * payoutTable.fullHouse),
            EVBreakdown(HandRanking.FLUSH, 0.011312, payoutTable.flush, 0.011312 * payoutTable.flush),
            EVBreakdown(HandRanking.STRAIGHT, 0.012766, payoutTable.straight, 0.012766 * payoutTable.straight),
            EVBreakdown(HandRanking.THREE_OF_A_KIND, 0.106383, payoutTable.threeOfAKind, 0.106383 * payoutTable.threeOfAKind),
            EVBreakdown(HandRanking.TWO_PAIR, 0.127660, payoutTable.twoPair, 0.127660 * payoutTable.twoPair),
            EVBreakdown(HandRanking.PAIR, 0.130426, pairPayout, 0.130426 * pairPayout),
            EVBreakdown(HandRanking.HIGH_CARD, 0.602490, 0, 0.0)
        )
    }
    
    private fun calculateTwoCardHoldEV(cards: List<Card>): List<EVBreakdown> {
        val ranks = cards.map { it.rank }
        val suits = cards.map { it.suit }
        
        return when {
            // Pair
            ranks[0] == ranks[1] -> {
                val isHighPair = ranks[0].value >= 11
                val pairPayout = if (isHighPair) payoutTable.jacksOrBetter else 0
                
                listOf(
                    EVBreakdown(HandRanking.FOUR_OF_A_KIND, 0.004255, payoutTable.fourOfAKind, 0.004255 * payoutTable.fourOfAKind),
                    EVBreakdown(HandRanking.FULL_HOUSE, 0.085106, payoutTable.fullHouse, 0.085106 * payoutTable.fullHouse),
                    EVBreakdown(HandRanking.THREE_OF_A_KIND, 0.106383, payoutTable.threeOfAKind, 0.106383 * payoutTable.threeOfAKind),
                    EVBreakdown(HandRanking.TWO_PAIR, 0.127660, payoutTable.twoPair, 0.127660 * payoutTable.twoPair),
                    EVBreakdown(HandRanking.PAIR, 0.676596, pairPayout, 0.676596 * pairPayout)
                )
            }
            
            // Suited cards
            suits[0] == suits[1] -> {
                val isConnected = isConnected(ranks[0], ranks[1])
                val straightFlushProb = if (isConnected) 0.000213 else 0.000043
                
                listOf(
                    EVBreakdown(HandRanking.ROYAL_FLUSH, if (isRoyalPossible(ranks)) 0.000021 else 0.0, payoutTable.royalFlush,
                        (if (isRoyalPossible(ranks)) 0.000021 else 0.0) * payoutTable.royalFlush),
                    EVBreakdown(HandRanking.STRAIGHT_FLUSH, straightFlushProb, payoutTable.straightFlush, straightFlushProb * payoutTable.straightFlush),
                    EVBreakdown(HandRanking.FLUSH, 0.085106, payoutTable.flush, 0.085106 * payoutTable.flush),
                    EVBreakdown(HandRanking.STRAIGHT, if (isConnected) 0.031915 else 0.0, payoutTable.straight, 
                        (if (isConnected) 0.031915 else 0.0) * payoutTable.straight),
                    EVBreakdown(HandRanking.PAIR, 
                        if (ranks.any { it.value >= 11 }) 0.245745 * 0.4 else 0.0, 
                        payoutTable.jacksOrBetter, 
                        if (ranks.any { it.value >= 11 }) 0.245745 * 0.4 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.637000, 0, 0.0)
                )
            }
            
            // Connected cards (potential straight)
            isConnected(ranks[0], ranks[1]) -> {
                listOf(
                    EVBreakdown(HandRanking.STRAIGHT, 0.063830, payoutTable.straight, 0.063830 * payoutTable.straight),
                    EVBreakdown(HandRanking.PAIR, 
                        if (ranks.any { it.value >= 11 }) 0.245745 * 0.4 else 0.0, 
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.245745 * 0.4 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.690425, 0, 0.0)
                )
            }
            
            // Two high cards
            ranks.all { it.value >= 11 } -> {
                listOf(
                    EVBreakdown(HandRanking.PAIR, 0.148936, payoutTable.jacksOrBetter, 0.148936 * payoutTable.jacksOrBetter),
                    EVBreakdown(HandRanking.TWO_PAIR, 0.021277, payoutTable.twoPair, 0.021277 * payoutTable.twoPair),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.829787, 0, 0.0)
                )
            }
            
            else -> {
                listOf(
                    EVBreakdown(HandRanking.PAIR, 
                        if (ranks.any { it.value >= 11 }) 0.127660 * 0.3 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.127660 * 0.3 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.872340, 0, 0.0)
                )
            }
        }
    }
    
    private fun calculateThreeCardHoldEV(cards: List<Card>): List<EVBreakdown> {
        val ranks = cards.map { it.rank }
        val suits = cards.map { it.suit }
        val rankCounts = ranks.groupBy { it }.mapValues { it.value.size }
        
        return when {
            // Three of a kind
            rankCounts.values.contains(3) -> {
                listOf(
                    EVBreakdown(HandRanking.FOUR_OF_A_KIND, 0.042553, payoutTable.fourOfAKind, 0.042553 * payoutTable.fourOfAKind),
                    EVBreakdown(HandRanking.FULL_HOUSE, 0.085106, payoutTable.fullHouse, 0.085106 * payoutTable.fullHouse),
                    EVBreakdown(HandRanking.THREE_OF_A_KIND, 0.872340, payoutTable.threeOfAKind, 0.872340 * payoutTable.threeOfAKind)
                )
            }
            
            // Pair
            rankCounts.values.contains(2) -> {
                val pairRank = rankCounts.entries.find { it.value == 2 }?.key
                val isHighPair = pairRank?.value?.let { it >= 11 } ?: false
                val pairPayout = if (isHighPair) payoutTable.jacksOrBetter else 0
                
                listOf(
                    EVBreakdown(HandRanking.FULL_HOUSE, 0.042553, payoutTable.fullHouse, 0.042553 * payoutTable.fullHouse),
                    EVBreakdown(HandRanking.FOUR_OF_A_KIND, 0.021277, payoutTable.fourOfAKind, 0.021277 * payoutTable.fourOfAKind),
                    EVBreakdown(HandRanking.THREE_OF_A_KIND, 0.085106, payoutTable.threeOfAKind, 0.085106 * payoutTable.threeOfAKind),
                    EVBreakdown(HandRanking.TWO_PAIR, 0.170213, payoutTable.twoPair, 0.170213 * payoutTable.twoPair),
                    EVBreakdown(HandRanking.PAIR, 0.680851, pairPayout, 0.680851 * pairPayout)
                )
            }
            
            // Three to flush
            suits.toSet().size == 1 -> {
                listOf(
                    EVBreakdown(HandRanking.ROYAL_FLUSH, if (isRoyalPossible(ranks)) 0.000021 else 0.0, payoutTable.royalFlush,
                        (if (isRoyalPossible(ranks)) 0.000021 else 0.0) * payoutTable.royalFlush),
                    EVBreakdown(HandRanking.STRAIGHT_FLUSH, 0.000213, payoutTable.straightFlush, 0.000213 * payoutTable.straightFlush),
                    EVBreakdown(HandRanking.FLUSH, 0.191489, payoutTable.flush, 0.191489 * payoutTable.flush),
                    EVBreakdown(HandRanking.PAIR, 
                        if (ranks.any { it.value >= 11 }) 0.340426 * 0.35 else 0.0, 
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.340426 * 0.35 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.467851, 0, 0.0)
                )
            }
            
            // Three to straight
            isNearStraight(ranks) -> {
                listOf(
                    EVBreakdown(HandRanking.STRAIGHT, 0.127660, payoutTable.straight, 0.127660 * payoutTable.straight),
                    EVBreakdown(HandRanking.PAIR,
                        if (ranks.any { it.value >= 11 }) 0.340426 * 0.35 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.340426 * 0.35 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.531914, 0, 0.0)
                )
            }
            
            else -> {
                listOf(
                    EVBreakdown(HandRanking.PAIR,
                        if (ranks.any { it.value >= 11 }) 0.404255 * 0.4 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.404255 * 0.4 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.595745, 0, 0.0)
                )
            }
        }
    }
    
    private fun calculateFourCardHoldEV(cards: List<Card>): List<EVBreakdown> {
        val ranks = cards.map { it.rank }
        val suits = cards.map { it.suit }
        
        return when {
            // Four to flush
            suits.toSet().size == 1 -> {
                listOf(
                    EVBreakdown(HandRanking.ROYAL_FLUSH, if (isRoyalPossible(ranks)) 0.000213 else 0.0, payoutTable.royalFlush,
                        (if (isRoyalPossible(ranks)) 0.000213 else 0.0) * payoutTable.royalFlush),
                    EVBreakdown(HandRanking.STRAIGHT_FLUSH, 0.002128, payoutTable.straightFlush, 0.002128 * payoutTable.straightFlush),
                    EVBreakdown(HandRanking.FLUSH, 0.191489, payoutTable.flush, 0.191489 * payoutTable.flush),
                    EVBreakdown(HandRanking.PAIR,
                        if (ranks.any { it.value >= 11 }) 0.468085 * 0.4 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.468085 * 0.4 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.338085, 0, 0.0)
                )
            }
            
            // Four to straight
            isNearStraight(ranks) -> {
                val openEnded = isOpenEndedStraight(ranks)
                val straightProb = if (openEnded) 0.170213 else 0.085106
                
                listOf(
                    EVBreakdown(HandRanking.STRAIGHT, straightProb, payoutTable.straight, straightProb * payoutTable.straight),
                    EVBreakdown(HandRanking.PAIR,
                        if (ranks.any { it.value >= 11 }) 0.468085 * 0.4 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.468085 * 0.4 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 1.0 - straightProb - 0.468085, 0, 0.0)
                )
            }
            
            else -> {
                // Generic four card hold
                listOf(
                    EVBreakdown(HandRanking.PAIR,
                        if (ranks.any { it.value >= 11 }) 0.574468 * 0.45 else 0.0,
                        payoutTable.jacksOrBetter,
                        if (ranks.any { it.value >= 11 }) 0.574468 * 0.45 * payoutTable.jacksOrBetter else 0.0),
                    EVBreakdown(HandRanking.HIGH_CARD, 0.425532, 0, 0.0)
                )
            }
        }
    }
    
    private fun getHandPayout(hand: PokerHand): Int {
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
    
    private fun isConnected(rank1: Rank, rank2: Rank): Boolean {
        val diff = kotlin.math.abs(rank1.value - rank2.value)
        return diff == 1 || (rank1 == Rank.ACE && rank2 == Rank.TWO) || (rank1 == Rank.TWO && rank2 == Rank.ACE)
    }
    
    private fun isNearStraight(ranks: List<Rank>): Boolean {
        val sortedValues = ranks.map { it.value }.sorted()
        val spread = sortedValues.last() - sortedValues.first()
        return spread <= 4
    }
    
    private fun isRoyalPossible(ranks: List<Rank>): Boolean {
        val royalRanks = setOf(Rank.TEN, Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
        return ranks.all { it in royalRanks }
    }
    
    private fun isOpenEndedStraight(ranks: List<Rank>): Boolean {
        val sortedValues = ranks.map { it.value }.sorted()
        if (sortedValues.size < 4) return false
        
        // Check for consecutive cards
        for (i in 0 until sortedValues.size - 1) {
            if (sortedValues[i + 1] - sortedValues[i] != 1) {
                return false
            }
        }
        
        // Open-ended if not at the edges
        val lowest = sortedValues.first()
        val highest = sortedValues.last()
        return lowest > 2 && highest < 14 // Not A-2-3-4 or J-Q-K-A patterns
    }
}