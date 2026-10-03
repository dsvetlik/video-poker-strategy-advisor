package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

data class PayoutTable(
    val name: String,
    val royalFlush: Int,
    val straightFlush: Int,
    /** Four fives through kings - and every four of a kind in plain Jacks or Better. */
    val fourOfAKind: Int,
    val fullHouse: Int,
    val flush: Int,
    val straight: Int,
    val threeOfAKind: Int,
    val twoPair: Int,
    val jacksOrBetter: Int,
    val game: Game = Game.JACKS_OR_BETTER,
    // Bonus games pay four of a kind by rank, and some pay more again for the right fifth card.
    val fourAces: Int = fourOfAKind,
    val fourTwosToFours: Int = fourOfAKind,
    /** Four aces with a 2, 3 or 4. */
    val fourAcesWithKicker: Int = fourAces,
    /** Four 2s, 3s or 4s with an ace, 2, 3 or 4. */
    val fourTwosToFoursWithKicker: Int = fourTwosToFours
) {
    /** True when every four of a kind pays the same, so they need not be told apart. */
    val paysFlatFourOfAKind: Boolean
        get() = fourAces == fourOfAKind && fourTwosToFours == fourOfAKind &&
            fourAcesWithKicker == fourOfAKind && fourTwosToFoursWithKicker == fourOfAKind

    /** What these five cards pay as they stand. */
    fun payoutFor(cards: List<Card>): Int {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        val category = HandScorer.score(
            IntArray(5) { cards[it].rank.value },
            IntArray(5) { cards[it].suit.ordinal },
            IntArray(15),
            IntArray(4)
        )
        return HandScorer.payouts(this)[category]
    }

    /**
     * Return with perfect play, as a fraction of the amount bet, or null for a table it has
     * not been computed for. There is deliberately no estimate for unknown tables.
     */
    fun getExpectedReturn(): Double? = PRESET_RETURNS[this]

    companion object {
        private fun jacksOrBetter(fullHouse: Int, flush: Int) = PayoutTable(
            name = "$fullHouse/$flush Jacks or Better",
            royalFlush = 800, // With max bet (5 coins)
            straightFlush = 50,
            fourOfAKind = 25,
            fullHouse = fullHouse,
            flush = flush,
            straight = 4,
            threeOfAKind = 3,
            twoPair = 2,
            jacksOrBetter = 1
        )

        private fun bonusPoker(fullHouse: Int, flush: Int) = jacksOrBetter(fullHouse, flush).copy(
            name = "$fullHouse/$flush Bonus Poker",
            game = Game.BONUS_POKER,
            fourAces = 80,
            fourAcesWithKicker = 80,
            fourTwosToFours = 40,
            fourTwosToFoursWithKicker = 40
        )

        // Every four of a kind pays 80, paid for by two pair dropping to even money.
        private fun bonusPokerDeluxe(fullHouse: Int, flush: Int) = jacksOrBetter(fullHouse, flush).copy(
            name = "$fullHouse/$flush Bonus Poker Deluxe",
            game = Game.BONUS_POKER_DELUXE,
            fourOfAKind = 80,
            fourAces = 80,
            fourAcesWithKicker = 80,
            fourTwosToFours = 80,
            fourTwosToFoursWithKicker = 80,
            twoPair = 1
        )

        private fun doubleBonus(fullHouse: Int, flush: Int) = jacksOrBetter(fullHouse, flush).copy(
            name = "$fullHouse/$flush Double Bonus",
            game = Game.DOUBLE_BONUS,
            fourOfAKind = 50,
            fourAces = 160,
            fourAcesWithKicker = 160,
            fourTwosToFours = 80,
            fourTwosToFoursWithKicker = 80,
            straight = 5,
            twoPair = 1
        )

        private fun doubleDoubleBonus(fullHouse: Int, flush: Int) = jacksOrBetter(fullHouse, flush).copy(
            name = "$fullHouse/$flush Double Double Bonus",
            game = Game.DOUBLE_DOUBLE_BONUS,
            fourOfAKind = 50,
            fourAces = 160,
            fourAcesWithKicker = 400,
            fourTwosToFours = 80,
            fourTwosToFoursWithKicker = 160,
            twoPair = 1
        )

        private fun tripleDoubleBonus(fullHouse: Int, flush: Int) = jacksOrBetter(fullHouse, flush).copy(
            name = "$fullHouse/$flush Triple Double Bonus",
            game = Game.TRIPLE_DOUBLE_BONUS,
            fourOfAKind = 50,
            fourAces = 160,
            fourAcesWithKicker = 800,
            fourTwosToFours = 80,
            fourTwosToFoursWithKicker = 400,
            threeOfAKind = 2,
            twoPair = 1
        )

        // Real Bonus Poker pays more for some four of a kinds; the flat-25 tables are plain
        // Jacks or Better whatever the machine calls them.
        val FULL_PAY_9_6 = jacksOrBetter(9, 6)
        val SHORT_9_5 = jacksOrBetter(9, 5)
        val SHORT_8_6 = jacksOrBetter(8, 6)
        val SHORT_8_5 = jacksOrBetter(8, 5)
        val SHORT_7_5 = jacksOrBetter(7, 5)
        val SHORT_6_5 = jacksOrBetter(6, 5)

        val BONUS_8_5 = bonusPoker(8, 5)
        val DOUBLE_BONUS_10_7 = doubleBonus(10, 7)
        val DOUBLE_DOUBLE_BONUS_9_6 = doubleDoubleBonus(9, 6)

        /**
         * Every preset with its optimal-play return, each game's best table first.
         *
         * The returns are computed exactly by taking the best of the 32 holds, by expected
         * value, for each of the 2,598,960 possible deals (tools/paytable_return.c). The
         * figures agree with the published ones.
         */
        private val PRESET_RETURNS: Map<PayoutTable, Double> = linkedMapOf(
            FULL_PAY_9_6 to 0.995439,
            SHORT_9_5 to 0.984498,
            SHORT_8_6 to 0.983927,
            SHORT_8_5 to 0.972984,
            SHORT_7_5 to 0.961472,
            SHORT_6_5 to 0.949961,

            BONUS_8_5 to 0.991660,
            bonusPoker(7, 5) to 0.980147,
            bonusPoker(6, 5) to 0.968687,

            bonusPokerDeluxe(9, 6) to 0.996417,
            bonusPokerDeluxe(9, 5) to 0.985495,
            bonusPokerDeluxe(8, 6) to 0.984928,
            bonusPokerDeluxe(8, 5) to 0.974009,
            bonusPokerDeluxe(7, 5) to 0.962526,
            bonusPokerDeluxe(6, 5) to 0.953611,

            DOUBLE_BONUS_10_7 to 1.001725,
            doubleBonus(10, 6) to 0.988845,
            doubleBonus(9, 7) to 0.991065,
            doubleBonus(9, 6) to 0.978062,

            doubleDoubleBonus(10, 6) to 1.000670,
            DOUBLE_DOUBLE_BONUS_9_6 to 0.989808,
            doubleDoubleBonus(9, 5) to 0.978729,
            doubleDoubleBonus(8, 5) to 0.967861,
            doubleDoubleBonus(7, 5) to 0.957120,
            doubleDoubleBonus(6, 5) to 0.946569,

            tripleDoubleBonus(9, 7) to 0.995778,
            tripleDoubleBonus(9, 6) to 0.981540,
            tripleDoubleBonus(9, 5) to 0.970204,
            tripleDoubleBonus(8, 5) to 0.959687
        )

        fun getAllPresets(): List<PayoutTable> = PRESET_RETURNS.keys.toList()

        fun findPreset(name: String): PayoutTable? {
            return getAllPresets().find { it.name == name }
        }

        /** The table assumed for [game] when the machine's own could not be read. */
        fun defaultFor(game: Game): PayoutTable = when (game) {
            // 10/6 exists but is rare; 9/6 is what a Double Double Bonus machine usually is.
            Game.DOUBLE_DOUBLE_BONUS -> DOUBLE_DOUBLE_BONUS_9_6
            else -> getAllPresets().first { it.game == game }
        }

        /**
         * Matches a pay table the vision model read off the screen, e.g.
         * "9/6 Jacks or Better", to one of [game]'s presets by its full house / flush payouts.
         *
         * Returns null when the label is missing or doesn't match a known preset,
         * so the caller keeps its current table rather than guessing.
         */
        fun fromDetectedLabel(label: String?, game: Game = Game.JACKS_OR_BETTER): PayoutTable? {
            if (label.isNullOrBlank()) return null

            val payouts = Regex("""(\d{1,2})\s*/\s*(\d{1,2})""").find(label) ?: return null
            val fullHouse = payouts.groupValues[1].toIntOrNull() ?: return null
            val flush = payouts.groupValues[2].toIntOrNull() ?: return null

            return getAllPresets().find {
                it.game == game && it.fullHouse == fullHouse && it.flush == flush
            }
        }
    }
}
