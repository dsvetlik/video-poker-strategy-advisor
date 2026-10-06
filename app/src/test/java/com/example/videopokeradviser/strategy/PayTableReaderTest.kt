package com.example.videopokeradviser.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers turning the pay table rows read off a machine into the table the engine plays by.
 * The row sets are the ones on the machines in the evaluation captures.
 */
class PayTableReaderTest {

    private fun rows(vararg pairs: Pair<String, Number>) =
        pairs.map { PayRow(it.first, it.second.toDouble()) }

    private val jacksOrBetter96 = rows(
        "royal_flush" to 250, "straight_flush" to 50, "four_of_a_kind" to 25, "full_house" to 9,
        "flush" to 6, "straight" to 4, "three_of_a_kind" to 3, "two_pair" to 2, "jacks_or_better" to 1
    )

    private val doubleBonus107 = rows(
        "royal_flush" to 250, "four_aces" to 160, "four_2s_3s_4s" to 80, "four_5s_to_kings" to 50,
        "straight_flush" to 50, "full_house" to 10, "flush" to 7, "straight" to 5,
        "three_of_a_kind" to 3, "two_pair" to 1, "jacks_or_better" to 1
    )

    private val doubleDoubleBonus96 = rows(
        "royal_flush" to 250, "straight_flush" to 50, "kicker_bonus_four_aces" to 400,
        "kicker_bonus_four_2s_3s_4s" to 160, "four_aces" to 160, "four_2s_3s_4s" to 80,
        "four_5s_to_kings" to 50, "full_house" to 9, "flush" to 6, "straight" to 4,
        "three_of_a_kind" to 3, "two_pair" to 1, "jacks_or_better" to 1
    )

    private fun table(rows: List<PayRow>): PayoutTable {
        val reading = PayTableReader.read(rows)
        assertTrue("expected a readable table, got $reading", reading is PayTableReading.Readable)
        return (reading as PayTableReading.Readable).table
    }

    @Test
    fun `the payouts identify the game, whatever it is called on screen`() {
        assertEquals(PayoutTable.FULL_PAY_9_6, table(jacksOrBetter96))
        assertEquals(PayoutTable.DOUBLE_BONUS_10_7, table(doubleBonus107))
        assertEquals(PayoutTable.DOUBLE_DOUBLE_BONUS_9_6, table(doubleDoubleBonus96))
    }

    @Test
    fun `a single four of a kind row paying 80 is bonus poker deluxe`() {
        val deluxe = table(rows(
            "royal_flush" to 250, "straight_flush" to 50, "four_of_a_kind" to 80, "full_house" to 8,
            "flush" to 6, "straight" to 4, "three_of_a_kind" to 3, "two_pair" to 1, "jacks_or_better" to 1
        ))

        assertEquals(Game.BONUS_POKER_DELUXE, deluxe.game)
        assertEquals("8/6 Bonus Poker Deluxe", deluxe.name)
    }

    @Test
    fun `payouts shown as money are converted to coins`() {
        // 25 cent machine listing what a one-coin bet pays in dollars: 8/5 Bonus Poker.
        val bonus = table(rows(
            "royal_flush" to 200.0, "straight_flush" to 12.5, "four_aces" to 20.0,
            "four_2s_3s_4s" to 10.0, "four_5s_to_kings" to 6.25, "full_house" to 2.0,
            "flush" to 1.25, "straight" to 1.0, "three_of_a_kind" to 0.75, "two_pair" to 0.5,
            "jacks_or_better" to 0.25
        ))

        assertEquals(PayoutTable.BONUS_8_5, bonus)
    }

    @Test
    fun `a known game with unlisted full house and flush payouts is still that game`() {
        val table = table(doubleBonus107.map { if (it.hand == "flush") it.copy(pays = 5.0) else it })

        assertEquals(Game.DOUBLE_BONUS, table.game)
        assertEquals("10/5 Double Bonus", table.name)
        assertEquals(160, table.fourAces)
        assertNull(table.getExpectedReturn())
    }

    @Test
    fun `a table matching no game is read as it stands`() {
        // 9/6 Double Bonus with the straight paying 4: not a preset, and not Double Bonus
        // with different full house and flush either.
        val table = table(doubleBonus107.map {
            when (it.hand) {
                "full_house" -> it.copy(pays = 9.0)
                "flush" -> it.copy(pays = 6.0)
                "straight" -> it.copy(pays = 4.0)
                else -> it
            }
        })

        assertEquals(Game.CUSTOM, table.game)
        assertEquals(4, table.straight)
        assertEquals(160, table.fourAces)
    }

    @Test
    fun `a row the engine has no category for makes the game unsupported`() {
        // Super Double Bonus pays four jacks, queens or kings separately.
        val superDoubleBonus = doubleBonus107 + PayRow("other", 120.0)

        assertSame(PayTableReading.Unsupported, PayTableReader.read(superDoubleBonus))
    }

    @Test
    fun `nothing read is missing, not incomplete`() {
        assertSame(PayTableReading.Missing, PayTableReader.read(emptyList()))
    }

    @Test
    fun `a table with rows missing is not guessed at`() {
        fun without(rows: List<PayRow>, hand: String) = rows.filter { it.hand != hand }

        assertSame(PayTableReading.Incomplete, PayTableReader.read(without(jacksOrBetter96, "flush")))
        assertSame(PayTableReading.Incomplete, PayTableReader.read(without(jacksOrBetter96, "jacks_or_better")))
        assertSame(PayTableReading.Incomplete, PayTableReader.read(without(doubleBonus107, "four_aces")))
        // Seen in measurement: the 2s-4s kicker row dropped from a Double Double Bonus table.
        assertSame(
            PayTableReading.Incomplete,
            PayTableReader.read(without(doubleDoubleBonus96, "kicker_bonus_four_2s_3s_4s"))
        )
    }

    @Test
    fun `a misfiled row is not guessed at`() {
        val twoFlushRows = jacksOrBetter96 + PayRow("flush", 5.0)
        val bothKindsOfFourOfAKind = doubleBonus107 + PayRow("four_of_a_kind", 25.0)
        val notWholeCoins = jacksOrBetter96.map { if (it.hand == "flush") it.copy(pays = 6.5) else it }

        assertSame(PayTableReading.Incomplete, PayTableReader.read(twoFlushRows))
        assertSame(PayTableReading.Incomplete, PayTableReader.read(bothKindsOfFourOfAKind))
        assertSame(PayTableReading.Incomplete, PayTableReader.read(notWholeCoins))
    }

    @Test
    fun `every game has presets, uniquely named, and a default among them`() {
        val presets = PayoutTable.getAllPresets()
        assertEquals(presets.size, presets.map { it.name }.toSet().size)
        Game.values().filter { it != Game.CUSTOM }.forEach { game ->
            assertEquals(game, PayoutTable.defaultFor(game).game)
            assertTrue(PayoutTable.defaultFor(game) in presets)
        }
    }

    @Test
    fun `every preset has a computed return and nothing else does`() {
        PayoutTable.getAllPresets().forEach { assertNotNull(it.name, it.getExpectedReturn()) }
        assertEquals(0.995439, PayoutTable.FULL_PAY_9_6.getExpectedReturn()!!, 1e-9)
        assertEquals(0.972984, PayoutTable.SHORT_8_5.getExpectedReturn()!!, 1e-9)
        assertEquals(0.991660, PayoutTable.BONUS_8_5.getExpectedReturn()!!, 1e-9)
        assertNull(PayoutTable.FULL_PAY_9_6.copy(name = "custom", fullHouse = 10).getExpectedReturn())
    }
}
