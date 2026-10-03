package com.example.videopokeradviser.strategy

/**
 * Scores five cards to a paying category, without allocating.
 *
 * [PokerHandEvaluator] builds a full [PokerHand] with sorted lists and tie-breakers, which is
 * what the results screen needs but far too slow to run millions of times: it re-runs
 * `isFlush`/`isStraight` down its `when` chain and allocates on every predicate, costing
 * about a microsecond per hand. Exact expected value means evaluating 2,598,960 hands, so
 * this scorer exists purely for that loop.
 *
 * Cards are passed as parallel rank/suit arrays. Rank is the value from
 * [com.example.videopokeradviser.model.Rank] (2..14); suit is the ordinal (0..3).
 */
internal object HandScorer {

    // Paying categories. Low pairs are distinguished from jacks-or-better because only the
    // latter pays, and the two must be reported separately in the EV breakdown.
    const val NOTHING = 0
    const val LOW_PAIR = 1
    const val JACKS_OR_BETTER = 2
    const val TWO_PAIR = 3
    const val THREE_OF_A_KIND = 4
    const val STRAIGHT = 5
    const val FLUSH = 6
    const val FULL_HOUSE = 7
    // Four of a kind is split by rank and kicker because bonus games pay each differently.
    // FOUR_OF_A_KIND is fives through kings; a "low" quad is 2s, 3s or 4s.
    const val FOUR_OF_A_KIND = 8
    const val FOUR_LOW = 9
    const val FOUR_LOW_KICKER = 10
    const val FOUR_ACES = 11
    const val FOUR_ACES_KICKER = 12
    const val STRAIGHT_FLUSH = 13
    const val ROYAL_FLUSH = 14
    const val CATEGORY_COUNT = 15

    /** Wheel: A-2-3-4-5, the one straight where the ace plays low. */
    private const val WHEEL_MASK = (1 shl 12) or 0b1111

    fun payouts(table: PayoutTable): IntArray = IntArray(CATEGORY_COUNT).also {
        it[NOTHING] = 0
        it[LOW_PAIR] = 0
        it[JACKS_OR_BETTER] = table.jacksOrBetter
        it[TWO_PAIR] = table.twoPair
        it[THREE_OF_A_KIND] = table.threeOfAKind
        it[STRAIGHT] = table.straight
        it[FLUSH] = table.flush
        it[FULL_HOUSE] = table.fullHouse
        it[FOUR_OF_A_KIND] = table.fourOfAKind
        it[FOUR_LOW] = table.fourTwosToFours
        it[FOUR_LOW_KICKER] = table.fourTwosToFoursWithKicker
        it[FOUR_ACES] = table.fourAces
        it[FOUR_ACES_KICKER] = table.fourAcesWithKicker
        it[STRAIGHT_FLUSH] = table.straightFlush
        it[ROYAL_FLUSH] = table.royalFlush
    }

    fun toHandRanking(category: Int): HandRanking = when (category) {
        LOW_PAIR, JACKS_OR_BETTER -> HandRanking.PAIR
        TWO_PAIR -> HandRanking.TWO_PAIR
        THREE_OF_A_KIND -> HandRanking.THREE_OF_A_KIND
        STRAIGHT -> HandRanking.STRAIGHT
        FLUSH -> HandRanking.FLUSH
        FULL_HOUSE -> HandRanking.FULL_HOUSE
        FOUR_OF_A_KIND, FOUR_LOW, FOUR_LOW_KICKER, FOUR_ACES, FOUR_ACES_KICKER ->
            HandRanking.FOUR_OF_A_KIND
        STRAIGHT_FLUSH -> HandRanking.STRAIGHT_FLUSH
        ROYAL_FLUSH -> HandRanking.ROYAL_FLUSH
        else -> HandRanking.HIGH_CARD
    }

    /**
     * The category [category] is reported under for [table]: four of a kind categories that
     * pay the same on this table are folded together, so a Jacks or Better breakdown shows
     * one "Four of a Kind" row rather than five.
     */
    fun displayCategory(category: Int, table: PayoutTable): Int = when (category) {
        FOUR_ACES_KICKER ->
            if (table.fourAcesWithKicker == table.fourAces) displayCategory(FOUR_ACES, table) else category
        FOUR_LOW_KICKER ->
            if (table.fourTwosToFoursWithKicker == table.fourTwosToFours) displayCategory(FOUR_LOW, table) else category
        FOUR_ACES, FOUR_LOW -> if (table.paysFlatFourOfAKind) FOUR_OF_A_KIND else category
        else -> category
    }

    fun label(category: Int, table: PayoutTable): String = when (category) {
        LOW_PAIR -> "Low Pair"
        // The only pair that pays is jacks or better, so call it that.
        JACKS_OR_BETTER -> "Jacks or Better"
        FOUR_OF_A_KIND -> if (table.paysFlatFourOfAKind) "Four of a Kind" else "Four 5s to Kings"
        FOUR_LOW -> "Four 2s to 4s"
        FOUR_LOW_KICKER -> "Four 2s to 4s with A-4 kicker"
        FOUR_ACES -> "Four Aces"
        FOUR_ACES_KICKER -> "Four Aces with 2-4 kicker"
        else -> toHandRanking(category).displayName
    }

    /**
     * @param rankCounts scratch array of at least 15 entries; cleared before use.
     * @param suitCounts scratch array of at least 4 entries; cleared before use.
     */
    fun score(
        ranks: IntArray,
        suits: IntArray,
        rankCounts: IntArray,
        suitCounts: IntArray
    ): Int {
        java.util.Arrays.fill(rankCounts, 0)
        java.util.Arrays.fill(suitCounts, 0)

        var rankMask = 0
        for (i in 0 until 5) {
            rankCounts[ranks[i]]++
            suitCounts[suits[i]]++
            rankMask = rankMask or (1 shl (ranks[i] - 2))
        }

        val isFlush = suitCounts[0] == 5 || suitCounts[1] == 5 ||
            suitCounts[2] == 5 || suitCounts[3] == 5

        // Five distinct ranks forming a run, or the wheel.
        var isStraight = false
        var straightHigh = 0
        if (Integer.bitCount(rankMask) == 5) {
            if (rankMask == WHEEL_MASK) {
                isStraight = true
                straightHigh = 5
            } else {
                val lowest = Integer.numberOfTrailingZeros(rankMask)
                if (rankMask == (0b11111 shl lowest)) {
                    isStraight = true
                    straightHigh = lowest + 2 + 4
                }
            }
        }

        if (isFlush && isStraight) {
            return if (straightHigh == 14) ROYAL_FLUSH else STRAIGHT_FLUSH
        }

        var pairs = 0
        var trips = false
        var pairRank = 0
        var quadRank = 0
        var kicker = 0
        for (rank in 2..14) {
            when (rankCounts[rank]) {
                4 -> quadRank = rank
                3 -> trips = true
                2 -> { pairs++; pairRank = rank }
                1 -> kicker = rank
            }
        }

        if (quadRank != 0) {
            return when {
                quadRank == 14 -> if (kicker <= 4) FOUR_ACES_KICKER else FOUR_ACES
                quadRank <= 4 -> if (kicker <= 4 || kicker == 14) FOUR_LOW_KICKER else FOUR_LOW
                else -> FOUR_OF_A_KIND
            }
        }

        if (trips && pairs == 1) return FULL_HOUSE
        if (isFlush) return FLUSH
        if (isStraight) return STRAIGHT
        if (trips) return THREE_OF_A_KIND
        if (pairs == 2) return TWO_PAIR
        if (pairs == 1) return if (pairRank >= 11) JACKS_OR_BETTER else LOW_PAIR
        return NOTHING
    }
}
