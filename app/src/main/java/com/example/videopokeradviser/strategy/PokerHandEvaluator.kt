package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

object PokerHandEvaluator {
    
    fun evaluate(cards: List<Card>): PokerHand {
        require(cards.size == 5) { "Must evaluate exactly 5 cards" }
        
        val sortedCards = cards.sortedByDescending { it.rank.value }
        
        return when {
            isRoyalFlush(sortedCards) -> PokerHand(sortedCards, HandRanking.ROYAL_FLUSH)
            isStraightFlush(sortedCards) -> {
                val high = getStraightHigh(sortedCards)
                PokerHand(sortedCards, HandRanking.STRAIGHT_FLUSH, listOf(high))
            }
            isFourOfAKind(sortedCards) -> {
                val (fourRank, kicker) = getFourOfAKindRanks(sortedCards)
                PokerHand(sortedCards, HandRanking.FOUR_OF_A_KIND, listOf(fourRank, kicker))
            }
            isFullHouse(sortedCards) -> {
                val (threeRank, pairRank) = getFullHouseRanks(sortedCards)
                PokerHand(sortedCards, HandRanking.FULL_HOUSE, listOf(threeRank, pairRank))
            }
            isFlush(sortedCards) -> {
                val flushKickers = sortedCards.map { it.rank }.sortedByDescending { it.value }
                PokerHand(sortedCards, HandRanking.FLUSH, flushKickers)
            }
            isStraight(sortedCards) -> {
                val high = getStraightHigh(sortedCards)
                PokerHand(sortedCards, HandRanking.STRAIGHT, listOf(high))
            }
            isThreeOfAKind(sortedCards) -> {
                val (threeRank, kickers) = getThreeOfAKindRanks(sortedCards)
                PokerHand(sortedCards, HandRanking.THREE_OF_A_KIND, listOf(threeRank) + kickers)
            }
            isTwoPair(sortedCards) -> {
                val (highPair, lowPair, kicker) = getTwoPairRanks(sortedCards)
                PokerHand(sortedCards, HandRanking.TWO_PAIR, listOf(highPair, lowPair, kicker))
            }
            isPair(sortedCards) -> {
                val (pairRank, kickers) = getPairRanks(sortedCards)
                PokerHand(sortedCards, HandRanking.PAIR, listOf(pairRank) + kickers)
            }
            else -> {
                val highCards = sortedCards.map { it.rank }.sortedByDescending { it.value }
                PokerHand(sortedCards, HandRanking.HIGH_CARD, highCards)
            }
        }
    }
    
    private fun isRoyalFlush(cards: List<Card>): Boolean {
        return isFlush(cards) && isStraight(cards) && 
               cards.map { it.rank }.contains(Rank.ACE) &&
               cards.map { it.rank }.contains(Rank.KING)
    }
    
    private fun isStraightFlush(cards: List<Card>): Boolean {
        return isFlush(cards) && isStraight(cards) && !isRoyalFlush(cards)
    }
    
    private fun isFourOfAKind(cards: List<Card>): Boolean {
        val rankCounts = getRankCounts(cards)
        return rankCounts.values.contains(4)
    }
    
    private fun isFullHouse(cards: List<Card>): Boolean {
        val rankCounts = getRankCounts(cards)
        return rankCounts.values.contains(3) && rankCounts.values.contains(2)
    }
    
    private fun isFlush(cards: List<Card>): Boolean {
        val suits = cards.map { it.suit }.toSet()
        return suits.size == 1
    }
    
    private fun isStraight(cards: List<Card>): Boolean {
        val ranks = cards.map { it.rank.value }.sorted()
        
        // Check for normal straight
        for (i in 0 until ranks.size - 1) {
            if (ranks[i + 1] - ranks[i] != 1) {
                break
            }
            if (i == ranks.size - 2) return true
        }
        
        // Check for A-2-3-4-5 straight (wheel)
        val wheelRanks = listOf(2, 3, 4, 5, 14)
        return ranks == wheelRanks
    }
    
    private fun isThreeOfAKind(cards: List<Card>): Boolean {
        val rankCounts = getRankCounts(cards)
        return rankCounts.values.contains(3) && !rankCounts.values.contains(2)
    }
    
    private fun isTwoPair(cards: List<Card>): Boolean {
        val rankCounts = getRankCounts(cards)
        return rankCounts.values.count { it == 2 } == 2
    }
    
    private fun isPair(cards: List<Card>): Boolean {
        val rankCounts = getRankCounts(cards)
        return rankCounts.values.contains(2) && rankCounts.values.count { it == 2 } == 1
    }
    
    private fun getStraightHigh(cards: List<Card>): Rank {
        val ranks = cards.map { it.rank.value }.sorted()
        // Handle A-2-3-4-5 straight (wheel) - 5 is high
        if (ranks == listOf(2, 3, 4, 5, 14)) {
            return Rank.FIVE
        }
        // Normal straight - highest card is high
        return cards.maxBy { it.rank.value }.rank
    }
    
    private fun getFourOfAKindRanks(cards: List<Card>): Pair<Rank, Rank> {
        val rankCounts = getRankCounts(cards)
        val fourRank = rankCounts.entries.find { it.value == 4 }?.key!!
        val kicker = rankCounts.entries.find { it.value == 1 }?.key!!
        return Pair(fourRank, kicker)
    }
    
    private fun getFullHouseRanks(cards: List<Card>): Pair<Rank, Rank> {
        val rankCounts = getRankCounts(cards)
        val threeRank = rankCounts.entries.find { it.value == 3 }?.key!!
        val pairRank = rankCounts.entries.find { it.value == 2 }?.key!!
        return Pair(threeRank, pairRank)
    }
    
    private fun getThreeOfAKindRanks(cards: List<Card>): Pair<Rank, List<Rank>> {
        val rankCounts = getRankCounts(cards)
        val threeRank = rankCounts.entries.find { it.value == 3 }?.key!!
        val kickers = rankCounts.entries
            .filter { it.value == 1 }
            .map { it.key }
            .sortedByDescending { it.value }
        return Pair(threeRank, kickers)
    }
    
    private fun getTwoPairRanks(cards: List<Card>): Triple<Rank, Rank, Rank> {
        val rankCounts = getRankCounts(cards)
        val pairs = rankCounts.entries
            .filter { it.value == 2 }
            .map { it.key }
            .sortedByDescending { it.value }
        val kicker = rankCounts.entries.find { it.value == 1 }?.key!!
        return Triple(pairs[0], pairs[1], kicker)
    }
    
    private fun getPairRanks(cards: List<Card>): Pair<Rank, List<Rank>> {
        val rankCounts = getRankCounts(cards)
        val pairRank = rankCounts.entries.find { it.value == 2 }?.key!!
        val kickers = rankCounts.entries
            .filter { it.value == 1 }
            .map { it.key }
            .sortedByDescending { it.value }
        return Pair(pairRank, kickers)
    }
    
    private fun getRankCounts(cards: List<Card>): Map<Rank, Int> {
        return cards.groupBy { it.rank }.mapValues { it.value.size }
    }
}