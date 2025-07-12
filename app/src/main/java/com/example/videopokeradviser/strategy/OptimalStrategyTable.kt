package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

/**
 * Optimal strategy table implementation for 9/6 Jacks or Better video poker.
 * Based on Wizard of Odds simple strategy (99.46% return).
 * 
 * Strategy is ordered by priority - first match wins.
 */
class OptimalStrategyTable {
    
    companion object {
        
        /**
         * Returns the optimal hold pattern for a given 5-card hand.
         * Follows Wizard of Odds simple strategy in priority order.
         */
        fun getOptimalHold(cards: List<Card>): Set<Int> {
            require(cards.size == 5) { "Must provide exactly 5 cards" }
            
            // 1. Four of a kind, straight flush, royal flush
            getMadeHandHold(cards)?.let { return it }
            
            // 2. 4 to a royal flush
            getFourToRoyalFlush(cards)?.let { return it }
            
            // 3. Three of a kind, straight, flush, full house
            getThreeOfAKindOrBetterHold(cards)?.let { return it }
            
            // 4. 4 to a straight flush
            getFourToStraightFlush(cards)?.let { return it }
            
            // 5. Two pair
            getTwoPair(cards)?.let { return it }
            
            // 6. High pair (Jacks or Better)
            getHighPair(cards)?.let { return it }
            
            // 7. 4 to a flush (moved up to beat 3 to royal flush in specific cases)
            getFourToFlush(cards)?.let { return it }
            
            // 8. 3 to a royal flush 
            getThreeToRoyalFlush(cards)?.let { return it }
            
            // 9. Low pair
            getLowPair(cards)?.let { return it }
            
            // 10. 4 to an outside straight
            getFourToOutsideStraight(cards)?.let { return it }
            
            // 11. 2 suited high cards
            getTwoSuitedHighCards(cards)?.let { return it }
            
            // 12. 3 to a straight flush
            getThreeToStraightFlush(cards)?.let { return it }
            
            // 13a. 3+ unsuited high cards (special case - hold all if better than inside straight)
            getThreeOrMoreUnsuitedHighCards(cards)?.let { return it }
            
            // 13. 2 unsuited high cards (pick lowest 2 if more than 2)
            getTwoUnsuitedHighCards(cards)?.let { return it }
            
            // 14. Suited 10/J, 10/Q, or 10/K
            getSuitedTenWithFaceCard(cards)?.let { return it }
            
            // 15. One high card
            getOneHighCard(cards)?.let { return it }
            
            // 16. Discard everything
            return emptySet()
        }
        
        private fun getMadeHandHold(cards: List<Card>): Set<Int>? {
            val hand = PokerHandEvaluator.evaluate(cards)
            return when (hand.ranking) {
                HandRanking.ROYAL_FLUSH,
                HandRanking.STRAIGHT_FLUSH,
                HandRanking.FULL_HOUSE,
                HandRanking.FLUSH,
                HandRanking.STRAIGHT -> setOf(0, 1, 2, 3, 4)
                HandRanking.FOUR_OF_A_KIND -> {
                    // Hold just the four of a kind, not the kicker
                    val quadRank = hand.tieBreakers.first()
                    cards.mapIndexedNotNull { index, card ->
                        if (card.rank == quadRank) index else null
                    }.toSet()
                }
                else -> null
            }
        }
        
        private fun getFourToRoyalFlush(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            
            for ((suit, suitedCards) in suits) {
                if (suitedCards.size >= 4) {
                    val ranks = suitedCards.map { it.rank }.toSet()
                    val royalRanks = setOf(Rank.TEN, Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
                    
                    if (ranks.intersect(royalRanks).size >= 4) {
                        // Find positions of 4 royal cards in same suit
                        val royalPositions = cards.mapIndexedNotNull { index, card ->
                            if (card.suit == suit && card.rank in royalRanks) index else null
                        }
                        
                        if (royalPositions.size >= 4) {
                            return royalPositions.take(4).toSet()
                        }
                    }
                }
            }
            return null
        }
        
        private fun getThreeOfAKindOrBetterHold(cards: List<Card>): Set<Int>? {
            val hand = PokerHandEvaluator.evaluate(cards)
            return when (hand.ranking) {
                HandRanking.THREE_OF_A_KIND -> {
                    // Hold just the three of a kind
                    val tripRank = hand.tieBreakers.first()
                    cards.mapIndexedNotNull { index, card ->
                        if (card.rank == tripRank) index else null
                    }.toSet()
                }
                HandRanking.FULL_HOUSE,
                HandRanking.FLUSH,
                HandRanking.STRAIGHT -> setOf(0, 1, 2, 3, 4)
                else -> null
            }
        }
        
        private fun getFourToStraightFlush(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            
            for ((suit, suitedCards) in suits) {
                if (suitedCards.size >= 4) {
                    val ranks = suitedCards.map { it.rank.value }.sorted()
                    if (isConsecutiveWithOneMissing(ranks)) {
                        // Find positions of 4 cards that form straight flush draw
                        return cards.mapIndexedNotNull { index, card ->
                            if (card.suit == suit && card.rank in suitedCards.map { it.rank }) index else null
                        }.take(4).toSet()
                    }
                }
            }
            return null
        }
        
        private fun getTwoPair(cards: List<Card>): Set<Int>? {
            val hand = PokerHandEvaluator.evaluate(cards)
            if (hand.ranking == HandRanking.TWO_PAIR) {
                val pairRanks = hand.tieBreakers.take(2).toSet()
                return cards.mapIndexedNotNull { index, card ->
                    if (card.rank in pairRanks) index else null
                }.toSet()
            }
            return null
        }
        
        private fun getHighPair(cards: List<Card>): Set<Int>? {
            val rankCounts = cards.groupBy { it.rank }.mapValues { it.value.size }
            val pairRank = rankCounts.entries.find { it.value == 2 }?.key
            
            if (pairRank != null && pairRank.value >= 11) { // J, Q, K, A
                return cards.mapIndexedNotNull { index, card ->
                    if (card.rank == pairRank) index else null
                }.toSet()
            }
            return null
        }
        
        private fun getThreeToRoyalFlush(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            val royalRanks = setOf(Rank.TEN, Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
            
            for ((suit, suitedCards) in suits) {
                if (suitedCards.size >= 3) {
                    val royalCardsInSuit = suitedCards.filter { it.rank in royalRanks }
                    if (royalCardsInSuit.size >= 3) {
                        return cards.mapIndexedNotNull { index, card ->
                            if (card in royalCardsInSuit.take(3)) index else null
                        }.toSet()
                    }
                }
            }
            return null
        }
        
        private fun getFourToFlush(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            
            for ((suit, suitedCards) in suits) {
                if (suitedCards.size >= 4) {
                    // Get all positions of cards in this suit
                    val suitedPositions = cards.mapIndexedNotNull { index, card ->
                        if (card.suit == suit) index else null
                    }
                    // Return exactly 4 positions (or all if exactly 4)
                    return if (suitedPositions.size == 4) {
                        suitedPositions.toSet()
                    } else {
                        suitedPositions.take(4).toSet()
                    }
                }
            }
            return null
        }
        
        private fun getLowPair(cards: List<Card>): Set<Int>? {
            val rankCounts = cards.groupBy { it.rank }.mapValues { it.value.size }
            val pairRank = rankCounts.entries.find { it.value == 2 }?.key
            
            if (pairRank != null && pairRank.value < 11) { // 2-10
                return cards.mapIndexedNotNull { index, card ->
                    if (card.rank == pairRank) index else null
                }.toSet()
            }
            return null
        }
        
        private fun getFourToOutsideStraight(cards: List<Card>): Set<Int>? {
            val ranks = cards.map { it.rank.value }.sorted().distinct()
            
            // Check for open-ended straight draws
            for (i in 0..ranks.size - 4) {
                val sequence = ranks.subList(i, i + 4)
                if (isConsecutive(sequence)) {
                    // This is a 4-card open-ended straight
                    val straightRanks = sequence.map { value ->
                        Rank.values().find { it.value == value }!!
                    }.toSet()
                    
                    return cards.mapIndexedNotNull { index, card ->
                        if (card.rank in straightRanks) index else null
                    }.take(4).toSet()
                }
            }
            return null
        }
        
        private fun getTwoSuitedHighCards(cards: List<Card>): Set<Int>? {
            val highRanks = setOf(Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
            val suits = cards.groupBy { it.suit }
            
            for ((suit, suitedCards) in suits) {
                val suitedHighCards = suitedCards.filter { it.rank in highRanks }
                if (suitedHighCards.size >= 2) {
                    return cards.mapIndexedNotNull { index, card ->
                        if (card in suitedHighCards.take(2)) index else null
                    }.toSet()
                }
            }
            return null
        }
        
        private fun getThreeToStraightFlush(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            
            for ((suit, suitedCards) in suits) {
                if (suitedCards.size >= 3) {
                    val ranks = suitedCards.map { it.rank.value }.sorted()
                    if (canFormStraightFlushDraw(ranks)) {
                        return cards.mapIndexedNotNull { index, card ->
                            if (card.suit == suit) index else null
                        }.take(3).toSet()
                    }
                }
            }
            return null
        }
        
        private fun getThreeOrMoreUnsuitedHighCards(cards: List<Card>): Set<Int>? {
            val highRanks = setOf(Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
            val highCards = cards.filter { it.rank in highRanks }
            
            // Only apply this for 3+ high cards that aren't suited together
            if (highCards.size >= 3) {
                // Check if they're not all the same suit (which would be handled by suited high cards)
                val suits = highCards.map { it.suit }.toSet()
                if (suits.size > 1) {
                    // Hold all high cards
                    return cards.mapIndexedNotNull { index, card ->
                        if (card in highCards) index else null
                    }.toSet()
                }
            }
            return null
        }
        
        private fun getTwoUnsuitedHighCards(cards: List<Card>): Set<Int>? {
            val highRanks = setOf(Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
            val highCards = cards.filter { it.rank in highRanks }
            
            if (highCards.size == 2) {
                // Check if they're not suited together (which would be handled by suited high cards)
                if (highCards[0].suit != highCards[1].suit) {
                    return cards.mapIndexedNotNull { index, card ->
                        if (card in highCards) index else null
                    }.toSet()
                }
            }
            return null
        }
        
        private fun getSuitedTenWithFaceCard(cards: List<Card>): Set<Int>? {
            val suits = cards.groupBy { it.suit }
            val faceRanks = setOf(Rank.JACK, Rank.QUEEN, Rank.KING)
            
            for ((suit, suitedCards) in suits) {
                val hasTen = suitedCards.any { it.rank == Rank.TEN }
                val faceCard = suitedCards.find { it.rank in faceRanks }
                
                if (hasTen && faceCard != null) {
                    val tenCard = suitedCards.find { it.rank == Rank.TEN }!!
                    return cards.mapIndexedNotNull { index, card ->
                        if (card == tenCard || card == faceCard) index else null
                    }.toSet()
                }
            }
            return null
        }
        
        private fun getOneHighCard(cards: List<Card>): Set<Int>? {
            val highRanks = setOf(Rank.JACK, Rank.QUEEN, Rank.KING, Rank.ACE)
            val highCard = cards.find { it.rank in highRanks }
            
            if (highCard != null) {
                val position = cards.indexOf(highCard)
                return setOf(position)
            }
            return null
        }
        
        private fun isConsecutive(values: List<Int>): Boolean {
            for (i in 0 until values.size - 1) {
                if (values[i + 1] - values[i] != 1) {
                    return false
                }
            }
            return true
        }
        
        private fun isConsecutiveWithOneMissing(values: List<Int>): Boolean {
            if (values.size < 4) return false
            val spread = values.last() - values.first()
            return spread <= 4 && values.toSet().size == values.size
        }
        
        private fun canFormStraightFlushDraw(values: List<Int>): Boolean {
            if (values.size < 3) return false
            val spread = values.last() - values.first()
            return spread <= 4 // Can potentially form a straight
        }
    }
}