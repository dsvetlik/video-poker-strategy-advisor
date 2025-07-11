package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

class RecommendationEngine(private val payoutTable: PayoutTable) {
    
    fun getRecommendation(cards: List<Card>): StrategyRecommendation {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        
        // Evaluate current hand
        val currentHand = PokerHandEvaluator.evaluate(cards)
        
        // Generate and evaluate all hold combinations
        val allCombinations = HoldCombination.generateAllCombinations()
        val evaluatedCombinations = allCombinations.map { holdPositions ->
            val ev = calculateExpectedValue(cards, holdPositions)
            val description = HoldCombination.describe(holdPositions, cards)
            HoldCombination(holdPositions, ev, description)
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
    
    private fun calculateExpectedValue(cards: List<Card>, holdPositions: Set<Int>): Double {
        // If holding all 5 cards, return the current hand's payout
        if (holdPositions.size == 5) {
            val currentHand = PokerHandEvaluator.evaluate(cards)
            return getHandPayout(currentHand).toDouble()
        }
        
        // For partial holds, calculate expected value based on poker strategy
        return when (holdPositions.size) {
            0 -> calculateDiscardAllEV()
            1 -> calculateSingleCardEV(cards, holdPositions)
            2 -> calculateTwoCardEV(cards, holdPositions)
            3 -> calculateThreeCardEV(cards, holdPositions)
            4 -> calculateFourCardEV(cards, holdPositions)
            else -> 0.0
        }
    }
    
    private fun calculateDiscardAllEV(): Double {
        // Expected value of drawing 5 random cards
        // Approximate based on probability distributions
        return 0.30 // Average EV for random 5-card draw
    }
    
    private fun calculateSingleCardEV(cards: List<Card>, holdPositions: Set<Int>): Double {
        val heldCard = cards[holdPositions.first()]
        
        return when {
            // Jack, Queen, King, or Ace
            heldCard.rank.value >= 11 -> {
                // Probability of pairing: ~13.04%
                // EV = (probability of pair) * (payout for pair) + (probability of two pair) * (payout) + etc.
                val pairProb = 0.1304
                val twoPairProb = 0.0156
                val threeKindProb = 0.0129
                val fullHouseProb = 0.0008
                val fourKindProb = 0.0002
                
                pairProb * payoutTable.jacksOrBetter +
                twoPairProb * payoutTable.twoPair +
                threeKindProb * payoutTable.threeOfAKind +
                fullHouseProb * payoutTable.fullHouse +
                fourKindProb * payoutTable.fourOfAKind
            }
            
            // Low card (2-10)
            else -> {
                // Can only make high pairs, two pair, trips, etc. but no jacks+ pair payout
                val twoPairProb = 0.0156
                val threeKindProb = 0.0129
                val fullHouseProb = 0.0008
                val fourKindProb = 0.0002
                
                twoPairProb * payoutTable.twoPair +
                threeKindProb * payoutTable.threeOfAKind +
                fullHouseProb * payoutTable.fullHouse +
                fourKindProb * payoutTable.fourOfAKind
            }
        }
    }
    
    private fun calculateTwoCardEV(cards: List<Card>, holdPositions: Set<Int>): Double {
        val heldCards = holdPositions.map { cards[it] }
        val ranks = heldCards.map { it.rank }
        val suits = heldCards.map { it.suit }
        
        return when {
            // Pair
            ranks[0] == ranks[1] -> {
                if (ranks[0].value >= 11) {
                    // Jacks or better pair
                    calculatePairEV(ranks[0])
                } else {
                    // Low pair
                    calculateLowPairEV(ranks[0])
                }
            }
            
            // Suited cards
            suits[0] == suits[1] -> {
                calculateSuitedEV(heldCards)
            }
            
            // Connected cards (potential straight)
            isConnected(ranks[0], ranks[1]) -> {
                calculateConnectedEV(heldCards)
            }
            
            // Two high cards
            ranks.all { it.value >= 11 } -> {
                calculateTwoHighCardsEV(heldCards)
            }
            
            else -> 0.4 // Minimal EV for random two cards
        }
    }
    
    private fun calculateThreeCardEV(cards: List<Card>, holdPositions: Set<Int>): Double {
        val heldCards = holdPositions.map { cards[it] }
        val currentPartialHand = PokerHandEvaluator.evaluate(heldCards + createDummyCards(2))
        
        return when (currentPartialHand.ranking) {
            HandRanking.THREE_OF_A_KIND -> {
                // Three of a kind - very strong
                val fullHouseProb = 0.0851 // ~8.51% chance to fill up
                val fourKindProb = 0.0426 // ~4.26% chance for quads
                
                payoutTable.threeOfAKind + 
                fullHouseProb * (payoutTable.fullHouse - payoutTable.threeOfAKind) +
                fourKindProb * (payoutTable.fourOfAKind - payoutTable.threeOfAKind)
            }
            
            HandRanking.PAIR -> {
                if (heldCards[0].rank.value >= 11) {
                    calculatePairWith3CardsEV(heldCards[0].rank)
                } else {
                    calculateLowPairWith3CardsEV(heldCards[0].rank)
                }
            }
            
            else -> {
                // Check for flush/straight draws
                val suits = heldCards.map { it.suit }
                if (suits.toSet().size == 1) {
                    // Three to flush
                    0.85
                } else {
                    0.6
                }
            }
        }
    }
    
    private fun calculateFourCardEV(cards: List<Card>, holdPositions: Set<Int>): Double {
        val heldCards = holdPositions.map { cards[it] }
        val suits = heldCards.map { it.suit }
        val ranks = heldCards.map { it.rank }
        
        return when {
            // Four to flush
            suits.toSet().size == 1 -> {
                val flushProb = 0.1915 // ~19.15% chance
                flushProb * payoutTable.flush + (1 - flushProb) * 0.2
            }
            
            // Four to straight
            isNearStraight(ranks) -> {
                val straightProb = 0.1702 // ~17.02% chance (open-ended)
                straightProb * payoutTable.straight + (1 - straightProb) * 0.2
            }
            
            // Four of a kind (very rare to hold 4 cards intentionally)
            else -> {
                val currentPartialHand = PokerHandEvaluator.evaluate(heldCards + createDummyCards(1))
                when (currentPartialHand.ranking) {
                    HandRanking.FOUR_OF_A_KIND -> payoutTable.fourOfAKind.toDouble()
                    HandRanking.THREE_OF_A_KIND -> calculatePairWith3CardsEV(heldCards[0].rank)
                    HandRanking.PAIR -> {
                        if (heldCards[0].rank.value >= 11) payoutTable.jacksOrBetter.toDouble()
                        else 0.3
                    }
                    else -> 0.8
                }
            }
        }
    }
    
    private fun calculatePairEV(rank: Rank): Double {
        val twoPairProb = 0.1277
        val threeKindProb = 0.1064
        val fullHouseProb = 0.0085
        val fourKindProb = 0.0043
        
        return payoutTable.jacksOrBetter +
               twoPairProb * (payoutTable.twoPair - payoutTable.jacksOrBetter) +
               threeKindProb * (payoutTable.threeOfAKind - payoutTable.jacksOrBetter) +
               fullHouseProb * (payoutTable.fullHouse - payoutTable.jacksOrBetter) +
               fourKindProb * (payoutTable.fourOfAKind - payoutTable.jacksOrBetter)
    }
    
    private fun calculateLowPairEV(rank: Rank): Double {
        val twoPairProb = 0.1277
        val threeKindProb = 0.1064
        val fullHouseProb = 0.0085
        val fourKindProb = 0.0043
        
        return twoPairProb * payoutTable.twoPair +
               threeKindProb * payoutTable.threeOfAKind +
               fullHouseProb * payoutTable.fullHouse +
               fourKindProb * payoutTable.fourOfAKind
    }
    
    private fun calculateSuitedEV(cards: List<Card>): Double {
        val flushProb = 0.0851 // Three cards to flush
        val straightFlushProb = 0.0002
        
        return flushProb * payoutTable.flush + 
               straightFlushProb * payoutTable.straightFlush +
               0.3 // Base value for other possibilities
    }
    
    private fun calculateConnectedEV(cards: List<Card>): Double {
        val straightProb = 0.0638 // Approximate for connected cards
        return straightProb * payoutTable.straight + 0.4
    }
    
    private fun calculateTwoHighCardsEV(cards: List<Card>): Double {
        val pairProb = 0.1489 // Probability of pairing one of two high cards
        return pairProb * payoutTable.jacksOrBetter + 0.3
    }
    
    private fun calculatePairWith3CardsEV(rank: Rank): Double {
        // When holding 3 cards including a pair
        val threeKindProb = 0.0851
        val fullHouseProb = 0.0426
        val fourKindProb = 0.0021
        
        return payoutTable.jacksOrBetter +
               threeKindProb * (payoutTable.threeOfAKind - payoutTable.jacksOrBetter) +
               fullHouseProb * (payoutTable.fullHouse - payoutTable.jacksOrBetter) +
               fourKindProb * (payoutTable.fourOfAKind - payoutTable.jacksOrBetter)
    }
    
    private fun calculateLowPairWith3CardsEV(rank: Rank): Double {
        val threeKindProb = 0.0851
        val fullHouseProb = 0.0426
        val fourKindProb = 0.0021
        
        return threeKindProb * payoutTable.threeOfAKind +
               fullHouseProb * payoutTable.fullHouse +
               fourKindProb * payoutTable.fourOfAKind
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
    
    private fun isConnected(rank1: Rank, rank2: Rank): Boolean {
        val diff = kotlin.math.abs(rank1.value - rank2.value)
        return diff == 1 || (rank1 == Rank.ACE && rank2 == Rank.TWO) || (rank1 == Rank.TWO && rank2 == Rank.ACE)
    }
    
    private fun isNearStraight(ranks: List<Rank>): Boolean {
        val sortedValues = ranks.map { it.value }.sorted()
        val spread = sortedValues.last() - sortedValues.first()
        return spread <= 4 // Can complete a straight with one card
    }
    
    private fun createDummyCards(count: Int): List<Card> {
        return (1..count).map { Card(Rank.TWO, Suit.SPADES) }
    }
}