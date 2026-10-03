package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import kotlin.math.round

/**
 * Exact expected value for a hold, by enumerating every possible draw.
 *
 * An earlier version returned hand-written probability constants bucketed by how many cards
 * were held - no enumeration at all. They were not approximations but invented: "3 to a
 * flush" carried a flush probability of 0.191489 when the true figure drawing two cards from
 * the 47 unseen, with ten of the suit left, is C(10,2)/C(47,2) = 0.0416. That one constant
 * made a three-card flush draw appear worth 1.16 coins against 0.19 for holding A-J, which
 * contradicted the strategy table's (correct) advice on screen.
 *
 * Every figure here is now counted rather than guessed: hold k cards and the remaining 5-k
 * are drawn from the 47 unseen cards in every possible way, each outcome scored and averaged.
 * The largest case, discarding all five, is C(47,5) = 1,533,939 draws.
 */
class ExpectedValueCalculator(private val payoutTable: PayoutTable) {

    private val payouts = HandScorer.payouts(payoutTable)

    data class EVBreakdown(
        val handType: HandRanking,
        /** What the outcome is called on this pay table, e.g. "Four Aces". */
        val label: String,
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
        require(cards.size == 5) { "Must provide exactly 5 cards" }

        val scored = countOutcomes(cards, holdPositions)
        val total = scored.sum().toDouble()

        // Fold together the four of a kind categories this table does not tell apart.
        val counts = LongArray(HandScorer.CATEGORY_COUNT)
        scored.forEachIndexed { category, count ->
            counts[HandScorer.displayCategory(category, payoutTable)] += count
        }

        val breakdown = counts.mapIndexed { category, count ->
            val probability = if (total > 0) count / total else 0.0
            val payout = payouts[category]
            EVBreakdown(
                handType = HandScorer.toHandRanking(category),
                label = HandScorer.label(category, payoutTable),
                probability = probability,
                payout = payout,
                contribution = probability * payout
            )
        }.filter { it.probability > 0.0 }

        val totalEV = breakdown.sumOf { it.contribution }

        return DetailedEV(
            holdCombination = HoldCombination(
                holdPositions = holdPositions,
                expectedValue = totalEV,
                description = HoldCombination.describe(holdPositions, cards)
            ),
            totalExpectedValue = totalEV,
            breakdown = breakdown
        )
    }

    /** Number of draws landing in each [HandScorer] category. */
    private fun countOutcomes(cards: List<Card>, holdPositions: Set<Int>): LongArray {
        val counts = LongArray(HandScorer.CATEGORY_COUNT)

        val heldRanks = IntArray(5)
        val heldSuits = IntArray(5)
        var held = 0
        for (i in 0 until 5) {
            if (i in holdPositions) {
                heldRanks[held] = cards[i].rank.value
                heldSuits[held] = cards[i].suit.ordinal
                held++
            }
        }

        val rankCounts = IntArray(15)
        val suitCounts = IntArray(4)

        if (held == 5) {
            counts[HandScorer.score(heldRanks, heldSuits, rankCounts, suitCounts)] = 1
            return counts
        }

        // The 47 cards neither held nor discarded-but-seen; discards do not return to the deck.
        val deckRanks = IntArray(47)
        val deckSuits = IntArray(47)
        var size = 0
        for (suit in Suit.values()) {
            for (rank in Rank.values()) {
                if (cards.none { it.rank == rank && it.suit == suit }) {
                    deckRanks[size] = rank.value
                    deckSuits[size] = suit.ordinal
                    size++
                }
            }
        }

        val drawCount = 5 - held
        val pick = IntArray(drawCount)
        val ranks = IntArray(5)
        val suits = IntArray(5)
        for (i in 0 until held) {
            ranks[i] = heldRanks[i]
            suits[i] = heldSuits[i]
        }

        // Iterative lexicographic combinations of `drawCount` indices out of 47.
        for (i in 0 until drawCount) pick[i] = i
        while (true) {
            for (i in 0 until drawCount) {
                ranks[held + i] = deckRanks[pick[i]]
                suits[held + i] = deckSuits[pick[i]]
            }
            counts[HandScorer.score(ranks, suits, rankCounts, suitCounts)]++

            var i = drawCount - 1
            while (i >= 0 && pick[i] == size - drawCount + i) i--
            if (i < 0) break
            pick[i]++
            for (j in i + 1 until drawCount) pick[j] = pick[j - 1] + 1
        }

        return counts
    }
}
