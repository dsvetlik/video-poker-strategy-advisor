package com.example.videopokeradviser.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    fun `matches short pay tables`() {
        assertEquals(PayoutTable.SHORT_9_5, PayoutTable.fromDetectedLabel("9/5 Jacks or Better"))
        assertEquals(PayoutTable.SHORT_8_6, PayoutTable.fromDetectedLabel("8/6 Jacks or Better"))
        assertEquals(PayoutTable.SHORT_8_5, PayoutTable.fromDetectedLabel("8/5 Jacks or Better"))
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

    @Test
    fun `every preset has a return and unknown tables have none`() {
        PayoutTable.getAllPresets().forEach { assertNotNull(it.name, it.getExpectedReturn()) }
        assertEquals(0.995439, PayoutTable.FULL_PAY_9_6.getExpectedReturn()!!, 1e-9)
        assertEquals(0.972984, PayoutTable.SHORT_8_5.getExpectedReturn()!!, 1e-9)
        assertNull(PayoutTable.FULL_PAY_9_6.copy(name = "custom", fullHouse = 10).getExpectedReturn())
    }
}
