package com.example.videopokeradviser.strategy

import kotlin.math.abs
import kotlin.math.roundToInt

/** One row of a machine's pay table as read off the screen: the hand and its lowest-bet payout. */
data class PayRow(val hand: String, val pays: Double)

sealed class PayTableReading {
    /** Every row was read. [table] is a preset when the payouts match one. */
    data class Readable(val table: PayoutTable) : PayTableReading()

    /** The table has a row the engine has no category for, so it cannot play this game. */
    object Unsupported : PayTableReading()

    /** Rows were read, but they do not add up to a whole pay table. */
    object Incomplete : PayTableReading()

    /** No pay table was read at all. */
    object Missing : PayTableReading()
}

/**
 * Builds a [PayoutTable] from the rows the vision model read off the machine.
 *
 * The pay table is what identifies the game. The name on the screen is not reliable: one
 * machine shows no title at all and the model took "Jacks or Better" from the last row of a
 * Double Bonus table, another abbreviates it to "DBL BONUS". Four aces paying 160 with two
 * pair paying 1 is Double Bonus whatever the screen calls it, and a table that matches no
 * preset can still be played, since the engine works from the payouts.
 */
object PayTableReader {
    const val ROYAL_FLUSH = "royal_flush"
    const val STRAIGHT_FLUSH = "straight_flush"
    const val KICKER_BONUS_FOUR_ACES = "kicker_bonus_four_aces"
    const val KICKER_BONUS_FOUR_2S_3S_4S = "kicker_bonus_four_2s_3s_4s"
    const val FOUR_ACES = "four_aces"
    const val FOUR_2S_3S_4S = "four_2s_3s_4s"
    const val FOUR_5S_TO_KINGS = "four_5s_to_kings"
    const val FOUR_OF_A_KIND = "four_of_a_kind"
    const val FULL_HOUSE = "full_house"
    const val FLUSH = "flush"
    const val STRAIGHT = "straight"
    const val THREE_OF_A_KIND = "three_of_a_kind"
    const val TWO_PAIR = "two_pair"
    const val JACKS_OR_BETTER = "jacks_or_better"
    const val OTHER = "other"

    /** Every hand a row can be reported as; the vision reply is constrained to these. */
    val HANDS = listOf(
        ROYAL_FLUSH, STRAIGHT_FLUSH, KICKER_BONUS_FOUR_ACES, KICKER_BONUS_FOUR_2S_3S_4S,
        FOUR_ACES, FOUR_2S_3S_4S, FOUR_5S_TO_KINGS, FOUR_OF_A_KIND, FULL_HOUSE, FLUSH,
        STRAIGHT, THREE_OF_A_KIND, TWO_PAIR, JACKS_OR_BETTER, OTHER
    )

    // The royal flush is always taken as 800 a coin, its max-bet value, whichever column
    // was read: it is 250 a coin in the first column of nearly every machine.
    private const val ROYAL_FLUSH_AT_MAX_BET = 800

    private val SPLIT_FOUR_OF_A_KIND = listOf(FOUR_ACES, FOUR_2S_3S_4S, FOUR_5S_TO_KINGS)
    private val KICKER_BONUSES = listOf(KICKER_BONUS_FOUR_ACES, KICKER_BONUS_FOUR_2S_3S_4S)

    fun read(rows: List<PayRow>): PayTableReading {
        if (rows.isEmpty()) return PayTableReading.Missing
        if (rows.any { it.hand == OTHER }) return PayTableReading.Unsupported

        // The same hand twice means a row was misfiled, so one of the two is wrong.
        if (rows.map { it.hand }.toSet().size != rows.size) return PayTableReading.Incomplete

        // Some machines show money rather than coins. A pair of jacks returns the bet on
        // every game in this family, so its row is what one coin is worth.
        val unit = rows.find { it.hand == JACKS_OR_BETTER }?.pays ?: return PayTableReading.Incomplete
        if (unit <= 0) return PayTableReading.Incomplete

        val coins = HashMap<String, Int>()
        for (row in rows) {
            val exact = row.pays / unit
            val whole = exact.roundToInt()
            if (whole <= 0 || abs(exact - whole) > 0.01) return PayTableReading.Incomplete
            coins[row.hand] = whole
        }

        val flat = coins[FOUR_OF_A_KIND]
        val split = SPLIT_FOUR_OF_A_KIND.mapNotNull { coins[it] }
        val kickers = KICKER_BONUSES.mapNotNull { coins[it] }
        val fourOfAKindIsWhole = if (flat != null) {
            split.isEmpty() && kickers.isEmpty()
        } else {
            // A kicker bonus is paid on both aces and 2s-4s or on neither; one alone is a
            // row that was missed, and guessing it would give advice for the wrong game.
            split.size == SPLIT_FOUR_OF_A_KIND.size && kickers.size != 1
        }
        if (!fourOfAKindIsWhole) return PayTableReading.Incomplete

        val fourAces = flat ?: coins.getValue(FOUR_ACES)
        val fourTwosToFours = flat ?: coins.getValue(FOUR_2S_3S_4S)
        val read = PayoutTable(
            name = "",
            royalFlush = ROYAL_FLUSH_AT_MAX_BET,
            straightFlush = coins[STRAIGHT_FLUSH] ?: return PayTableReading.Incomplete,
            fourOfAKind = flat ?: coins.getValue(FOUR_5S_TO_KINGS),
            fullHouse = coins[FULL_HOUSE] ?: return PayTableReading.Incomplete,
            flush = coins[FLUSH] ?: return PayTableReading.Incomplete,
            straight = coins[STRAIGHT] ?: return PayTableReading.Incomplete,
            threeOfAKind = coins[THREE_OF_A_KIND] ?: return PayTableReading.Incomplete,
            twoPair = coins[TWO_PAIR] ?: return PayTableReading.Incomplete,
            jacksOrBetter = 1,
            game = Game.CUSTOM,
            fourAces = fourAces,
            fourTwosToFours = fourTwosToFours,
            fourAcesWithKicker = coins[KICKER_BONUS_FOUR_ACES] ?: fourAces,
            fourTwosToFoursWithKicker = coins[KICKER_BONUS_FOUR_2S_3S_4S] ?: fourTwosToFours
        )

        val presets = PayoutTable.getAllPresets()
        presets.find { it.copy(name = "", game = Game.CUSTOM) == read }
            ?.let { return PayTableReading.Readable(it) }

        // Not a table with a computed return, but still one of the known games if only the
        // full house and flush differ from a preset.
        val game = presets.find {
            it.copy(name = "", game = Game.CUSTOM, fullHouse = read.fullHouse, flush = read.flush) == read
        }?.game ?: Game.CUSTOM
        return PayTableReading.Readable(
            read.copy(name = "${read.fullHouse}/${read.flush} ${game.displayName}", game = game)
        )
    }
}
