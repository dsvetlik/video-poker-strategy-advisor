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

    fun getExpectedReturn(): Double {
        // Theoretical return for perfect play (approximate)
        return when (name) {
            "9/6 Full Pay" -> 0.9954
            "8/5 Bonus Poker" -> 0.9924
            "7/5 Jacks or Better" -> 0.9627
            "6/5 Jacks or Better" -> 0.9499
            else -> calculateExpectedReturn()
        }
    }

    private fun calculateExpectedReturn(): Double {
        // Simplified calculation - would need full combinatorial analysis for precision
        // This gives a rough estimate based on payout ratios
        val baseReturn = 0.95
        val fullHouseBonus = (fullHouse - 7) * 0.011
        val flushBonus = (flush - 5) * 0.007
        return (baseReturn + fullHouseBonus + flushBonus).coerceIn(0.85, 1.0)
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

        val BONUS_8_5 = PayoutTable(
            name = "8/5 Bonus Poker",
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

        fun getAllPresets(): List<PayoutTable> {
            return listOf(FULL_PAY_9_6, BONUS_8_5, SHORT_7_5, SHORT_6_5)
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