package com.example.videopokeradviser.recognition

import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import com.example.videopokeradviser.strategy.PayRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the mapping from the vision model's JSON reply to [com.example.videopokeradviser.model.Card]s.
 * Everything here is pure - no network, no Android framework calls.
 */
class ClaudeVisionResponseParserTest {

    private val payTable = """[{"hand":"full_house","pays":9},{"hand":"flush","pays":1.5}]"""

    private fun reply(cards: String, payTable: String = this.payTable) =
        """{"cards":[$cards],"game_name":"Jacks or Better","pay_table":$payTable}"""

    private val fullHand = """
        {"rank":"2","suit":"diamonds","certain":true},
        {"rank":"8","suit":"spades","certain":true},
        {"rank":"4","suit":"clubs","certain":true},
        {"rank":"4","suit":"diamonds","certain":true},
        {"rank":"3","suit":"clubs","certain":true}
    """.trimIndent()

    @Test
    fun `parses the sample hand with pay table`() {
        val result = ClaudeVisionRecognizer.parseResponse(reply(fullHand))

        assertTrue("expected success, got ${result.exceptionOrNull()?.message}", result.isSuccess)
        val vision = result.getOrThrow()

        assertEquals(5, vision.cards.size)
        assertEquals("2♦8♠4♣4♦3♣", vision.cards.joinToString("") { it.card.toString() })
        assertTrue(vision.cards.all { it.certain })
        assertEquals("Jacks or Better", vision.gameName)
        assertEquals(listOf(PayRow("full_house", 9.0), PayRow("flush", 1.5)), vision.payTable)
    }

    @Test
    fun `parses every rank and suit the schema allows`() {
        val tens = """
            {"rank":"10","suit":"hearts","certain":true},
            {"rank":"J","suit":"diamonds","certain":true},
            {"rank":"Q","suit":"clubs","certain":true},
            {"rank":"K","suit":"spades","certain":true},
            {"rank":"A","suit":"hearts","certain":true}
        """.trimIndent()

        val vision = ClaudeVisionRecognizer.parseResponse(reply(tens)).getOrThrow()

        assertEquals(Rank.TEN, vision.cards[0].card.rank)
        assertEquals(Suit.HEARTS, vision.cards[0].card.suit)
        assertEquals(Rank.JACK, vision.cards[1].card.rank)
        assertEquals(Suit.DIAMONDS, vision.cards[1].card.suit)
        assertEquals(Rank.QUEEN, vision.cards[2].card.rank)
        assertEquals(Suit.CLUBS, vision.cards[2].card.suit)
        assertEquals(Rank.KING, vision.cards[3].card.rank)
        assertEquals(Suit.SPADES, vision.cards[3].card.suit)
        assertEquals(Rank.ACE, vision.cards[4].card.rank)
    }

    @Test
    fun `flags a card the model was unsure about`() {
        val unsure = fullHand.replace(
            """{"rank":"8","suit":"spades","certain":true}""",
            """{"rank":"8","suit":"spades","certain":false}"""
        )

        val vision = ClaudeVisionRecognizer.parseResponse(reply(unsure)).getOrThrow()

        assertTrue(vision.cards[0].certain)
        assertEquals(false, vision.cards[1].certain)
    }

    @Test
    fun `treats a missing certain flag as unsure`() {
        val missing = fullHand.replace(
            """{"rank":"3","suit":"clubs","certain":true}""",
            """{"rank":"3","suit":"clubs"}"""
        )

        val vision = ClaudeVisionRecognizer.parseResponse(reply(missing)).getOrThrow()

        assertEquals(false, vision.cards[4].certain)
    }

    @Test
    fun `a pay table that was not read does not fail the scan`() {
        val empty = ClaudeVisionRecognizer.parseResponse(reply(fullHand, payTable = "[]")).getOrThrow()
        val absent = ClaudeVisionRecognizer.parseResponse("""{"cards":[$fullHand]}""").getOrThrow()
        val vision = ClaudeVisionRecognizer.parseResponse(
            reply(fullHand, payTable = """[{"hand":"flush"},{"hand":"straight","pays":4}]""")
        ).getOrThrow()

        assertTrue(empty.payTable.isEmpty())
        assertTrue(absent.payTable.isEmpty())
        assertNull(absent.gameName)
        // A row without its payout is dropped; the reader then sees the table as incomplete.
        assertEquals(listOf(PayRow("straight", 4.0)), vision.payTable)
        assertEquals(5, vision.cards.size)
    }

    @Test
    fun `reads JSON wrapped in a markdown fence`() {
        val fenced = "```json\n" + reply(fullHand) + "\n```"

        val vision = ClaudeVisionRecognizer.parseResponse(fenced).getOrThrow()

        assertEquals(5, vision.cards.size)
    }

    @Test
    fun `fails when the hand is not five cards`() {
        val fourCards = fullHand.lines().dropLast(1).joinToString("\n").trimEnd().removeSuffix(",")

        val result = ClaudeVisionRecognizer.parseResponse(reply(fourCards))

        assertTrue(result.isFailure)
        assertEquals(
            "Found 4 cards instead of 5 - fit the whole hand in the frame",
            result.exceptionOrNull()!!.message
        )
    }

    @Test
    fun `fails on an unknown rank`() {
        val bogus = fullHand.replace("\"rank\":\"2\"", "\"rank\":\"1\"")

        val result = ClaudeVisionRecognizer.parseResponse(reply(bogus))

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("unknown rank"))
    }

    @Test
    fun `fails on an unknown suit`() {
        val bogus = fullHand.replace("\"suit\":\"clubs\"", "\"suit\":\"swords\"")

        val result = ClaudeVisionRecognizer.parseResponse(reply(bogus))

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("unknown suit"))
    }

    @Test
    fun `fails on malformed JSON`() {
        val result = ClaudeVisionRecognizer.parseResponse("I could not see the cards clearly.")

        assertTrue(result.isFailure)
    }

    @Test
    fun `fails when the cards list is absent`() {
        val result = ClaudeVisionRecognizer.parseResponse("""{"game_name":null,"pay_table":[]}""")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("cards"))
    }
}
