package com.example.videopokeradviser.recognition

import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

class CardParser {

    companion object {
        fun parseCard(text: String): Card? {
            val cleanText = text.trim().uppercase()
            if (cleanText.isEmpty()) return null

            return tryParseStandardFormat(cleanText)
                ?: tryParseSeparatedFormat(cleanText)
                ?: tryParseWordFormat(cleanText)
        }

        fun parseCards(textLines: List<String>): List<Card> {
            return textLines.mapNotNull { line ->
                parseCard(line)
            }
        }

        private fun tryParseStandardFormat(text: String): Card? {
            if (text.length < 2) return null

            val rankPart = when {
                text.startsWith("10") -> "10"
                text.length >= 1 -> text.substring(0, 1)
                else -> return null
            }

            val suitPart = text.substring(rankPart.length)
            
            val rank = parseRank(rankPart) ?: return null
            val suit = parseSuit(suitPart) ?: return null
            
            return Card(rank, suit)
        }

        private fun tryParseSeparatedFormat(text: String): Card? {
            val parts = text.split(" ", "-", "_", "OF").filter { it.isNotEmpty() }
            if (parts.size < 2) return null

            val rank = parseRank(parts[0]) ?: return null
            val suit = parseSuit(parts[1]) ?: return null
            
            return Card(rank, suit)
        }

        private fun tryParseWordFormat(text: String): Card? {
            val words = text.split(" ").filter { it.isNotEmpty() }
            if (words.size < 2) return null

            for (i in words.indices) {
                val rank = parseRank(words[i])
                if (rank != null) {
                    for (j in words.indices) {
                        if (i != j) {
                            val suit = parseSuit(words[j])
                            if (suit != null) {
                                return Card(rank, suit)
                            }
                        }
                    }
                }
            }
            return null
        }

        private fun parseRank(text: String): Rank? {
            val cleanText = text.trim().uppercase()
            
            return when (cleanText) {
                "A", "ACE" -> Rank.ACE
                "K", "KING" -> Rank.KING
                "Q", "QUEEN" -> Rank.QUEEN
                "J", "JACK" -> Rank.JACK
                "10", "T", "TEN" -> Rank.TEN
                "9", "NINE" -> Rank.NINE
                "8", "EIGHT" -> Rank.EIGHT
                "7", "SEVEN" -> Rank.SEVEN
                "6", "SIX" -> Rank.SIX
                "5", "FIVE" -> Rank.FIVE
                "4", "FOUR" -> Rank.FOUR
                "3", "THREE" -> Rank.THREE
                "2", "TWO" -> Rank.TWO
                else -> null
            }
        }

        private fun parseSuit(text: String): Suit? {
            val cleanText = text.trim().uppercase()
            
            return when {
                cleanText.contains("♠") || cleanText.contains("SPADE") -> Suit.SPADES
                cleanText.contains("♥") || cleanText.contains("HEART") -> Suit.HEARTS
                cleanText.contains("♦") || cleanText.contains("DIAMOND") -> Suit.DIAMONDS
                cleanText.contains("♣") || cleanText.contains("CLUB") -> Suit.CLUBS
                cleanText == "S" -> Suit.SPADES
                cleanText == "H" -> Suit.HEARTS
                cleanText == "D" -> Suit.DIAMONDS
                cleanText == "C" -> Suit.CLUBS
                else -> null
            }
        }

        fun findBestCardMatches(recognizedTexts: List<String>, expectedCount: Int = 5): List<Card?> {
            val cards = mutableListOf<Card?>()
            val usedTexts = mutableSetOf<Int>()

            for (i in 0 until expectedCount) {
                var bestCard: Card? = null
                var bestIndex = -1
                var bestConfidence = 0.0

                for (j in recognizedTexts.indices) {
                    if (j in usedTexts) continue
                    
                    val card = parseCard(recognizedTexts[j])
                    if (card != null) {
                        val confidence = calculateConfidence(recognizedTexts[j], card)
                        if (confidence > bestConfidence) {
                            bestCard = card
                            bestIndex = j
                            bestConfidence = confidence
                        }
                    }
                }

                if (bestCard != null && bestIndex != -1) {
                    cards.add(bestCard)
                    usedTexts.add(bestIndex)
                } else {
                    cards.add(null)
                }
            }

            return cards
        }

        private fun calculateConfidence(text: String, card: Card): Double {
            val cleanText = text.trim().uppercase()
            var confidence = 0.5

            if (cleanText.contains(card.rank.symbol)) confidence += 0.3
            if (cleanText.contains(card.suit.symbol)) confidence += 0.3
            if (cleanText.contains(card.suit.displayName.uppercase())) confidence += 0.2

            val expectedLength = card.rank.symbol.length + 1
            val lengthDiff = kotlin.math.abs(cleanText.length - expectedLength)
            confidence -= lengthDiff * 0.05

            return kotlin.math.max(0.0, kotlin.math.min(1.0, confidence))
        }
    }
}