package com.example.videopokeradviser.strategy

data class PayoutTable(
    val name: String,
    val royalFlush: Int,
    val straightFlush: Int,
    val fourOfAKind: Int,
    val fullHouse: Int,
    val flush: Int,
    val straight: Int,
    val threeOfAKind: Int,
    val twoPair: Int,
    val jacksOrBetter: Int
) {
    fun getPayoutForHand(ranking: HandRanking): Int {
        return when (ranking) {
            HandRanking.ROYAL_FLUSH -> royalFlush
            HandRanking.STRAIGHT_FLUSH -> straightFlush
            HandRanking.FOUR_OF_A_KIND -> fourOfAKind
            HandRanking.FULL_HOUSE -> fullHouse
            HandRanking.FLUSH -> flush
            HandRanking.STRAIGHT -> straight
            HandRanking.THREE_OF_A_KIND -> threeOfAKind
            HandRanking.TWO_PAIR -> twoPair
            HandRanking.PAIR -> jacksOrBetter // Only Jacks or Better pay
            HandRanking.HIGH_CARD -> 0
        }
    }

    /**
     * Return with perfect play, as a fraction of the amount bet, or null for a table it has
     * not been computed for. There is deliberately no estimate for unknown tables.
     */
    fun getExpectedReturn(): Double? {
        if (this !in getAllPresets()) return null
        return OPTIMAL_RETURNS[fullHouse to flush]
    }

    companion object {
        // Common Jacks or Better variants
        val FULL_PAY_9_6 = PayoutTable(
            name = "9/6 Full Pay",
            royalFlush = 800, // With max bet (5 coins)
            straightFlush = 50,
            fourOfAKind = 25,
            fullHouse = 9,
            flush = 6,
            straight = 4,
            threeOfAKind = 3,
            twoPair = 2,
            jacksOrBetter = 1
        )

        // Real Bonus Poker pays more for some four of a kinds; this flat-25 table is plain 8/5.
        val SHORT_8_5 = PayoutTable(
            name = "8/5 Jacks or Better",
            royalFlush = 800,
            straightFlush = 50,
            fourOfAKind = 25,
            fullHouse = 8,
            flush = 5,
            straight = 4,
            threeOfAKind = 3,
            twoPair = 2,
            jacksOrBetter = 1
        )

        val SHORT_7_5 = PayoutTable(
            name = "7/5 Jacks or Better",
            royalFlush = 800,
            straightFlush = 50,
            fourOfAKind = 25,
            fullHouse = 7,
            flush = 5,
            straight = 4,
            threeOfAKind = 3,
            twoPair = 2,
            jacksOrBetter = 1
        )

        val SHORT_6_5 = PayoutTable(
            name = "6/5 Jacks or Better",
            royalFlush = 800,
            straightFlush = 50,
            fourOfAKind = 25,
            fullHouse = 6,
            flush = 5,
            straight = 4,
            threeOfAKind = 3,
            twoPair = 2,
            jacksOrBetter = 1
        )

        val SHORT_9_5 = FULL_PAY_9_6.copy(name = "9/5 Jacks or Better", flush = 5)

        val SHORT_8_6 = FULL_PAY_9_6.copy(name = "8/6 Jacks or Better", fullHouse = 8)

        /**
         * Optimal-play return keyed by full house / flush payout, for the presets above.
         * Computed exactly by taking the best of the 32 holds, by expected value, for each of
         * the 2,598,960 possible deals (tools/paytable_return.c). The figures agree with the
         * published ones.
         */
        private val OPTIMAL_RETURNS = mapOf(
            (9 to 6) to 0.995439,
            (9 to 5) to 0.984498,
            (8 to 6) to 0.983927,
            (8 to 5) to 0.972984,
            (7 to 5) to 0.961472,
            (6 to 5) to 0.949961
        )

        fun getAllPresets(): List<PayoutTable> {
            return listOf(FULL_PAY_9_6, SHORT_9_5, SHORT_8_6, SHORT_8_5, SHORT_7_5, SHORT_6_5)
        }

        fun findPreset(name: String): PayoutTable? {
            return getAllPresets().find { it.name == name }
        }

        /**
         * Matches a pay table the vision model read off the screen, e.g.
         * "9/6 Jacks or Better", to a preset by its full house / flush payouts.
         *
         * Returns null when the label is missing or doesn't match a known preset,
         * so the caller keeps its current table rather than guessing.
         */
        fun fromDetectedLabel(label: String?): PayoutTable? {
            if (label.isNullOrBlank()) return null

            val payouts = Regex("""(\d{1,2})\s*/\s*(\d{1,2})""").find(label) ?: return null
            val fullHouse = payouts.groupValues[1].toIntOrNull() ?: return null
            val flush = payouts.groupValues[2].toIntOrNull() ?: return null

            return getAllPresets().find { it.fullHouse == fullHouse && it.flush == flush }
        }
    }
}