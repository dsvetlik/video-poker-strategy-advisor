package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank

data class PokerHand(
    val cards: List<Card>,
    val ranking: HandRanking,
    val tieBreakers: List<Rank> = emptyList()
) : Comparable<PokerHand> {
    
    init {
        require(cards.size == 5) { "Poker hand must contain exactly 5 cards" }
    }

    override fun compareTo(other: PokerHand): Int {
        // Compare by hand ranking first
        val rankComparison = this.ranking.rank.compareTo(other.ranking.rank)
        if (rankComparison != 0) return rankComparison

        // If same ranking, compare tiebreakers
        for (i in tieBreakers.indices) {
            if (i >= other.tieBreakers.size) break
            val tieComparison = this.tieBreakers[i].value.compareTo(other.tieBreakers[i].value)
            if (tieComparison != 0) return tieComparison
        }

        return 0
    }

    fun getDisplayString(): String {
        return ranking.displayName
    }

    companion object {
        fun fromCards(cards: List<Card>): PokerHand {
            require(cards.size == 5) { "Must provide exactly 5 cards" }
            return PokerHandEvaluator.evaluate(cards)
        }
    }
}