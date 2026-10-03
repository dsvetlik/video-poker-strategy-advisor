package com.example.videopokeradviser.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Covers matching a pay table label read off a machine to a known preset.
 */
class PayoutTableDetectionTest {

    @Test
    fun `matches the full pay table`() {
        assertEquals(
            PayoutTable.FULL_PAY_9_6,
            PayoutTable.fromDetectedLabel("9/6 Jacks or Better")
        )
    }

    @Test
    fun `matches bonus poker and short pay tables`() {
        assertEquals(PayoutTable.BONUS_8_5, PayoutTable.fromDetectedLabel("8/5 Bonus Poker"))
        assertEquals(PayoutTable.SHORT_7_5, PayoutTable.fromDetectedLabel("7/5 Jacks or Better"))
        assertEquals(PayoutTable.SHORT_6_5, PayoutTable.fromDetectedLabel("6/5 Jacks or Better"))
    }

    @Test
    fun `tolerates spacing around the slash`() {
        assertEquals(PayoutTable.FULL_PAY_9_6, PayoutTable.fromDetectedLabel("9 / 6 JACKS OR BETTER"))
    }

    @Test
    fun `returns null when nothing was detected`() {
        assertNull(PayoutTable.fromDetectedLabel(null))
        assertNull(PayoutTable.fromDetectedLabel(""))
        assertNull(PayoutTable.fromDetectedLabel("Jacks or Better"))
    }

    @Test
    fun `returns null for a pay table with no matching preset`() {
        assertNull(PayoutTable.fromDetectedLabel("10/7 Double Bonus"))
    }
}
