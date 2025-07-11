package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

data class HoldCombination(
    val holdPositions: Set<Int>, // Positions 0-4 to hold
    val expectedValue: Double,
    val description: String
) : Comparable<HoldCombination> {
    
    override fun compareTo(other: HoldCombination): Int {
        return this.expectedValue.compareTo(other.expectedValue)
    }

    fun getHoldCards(originalHand: List<Card>): List<Card> {
        return holdPositions.map { originalHand[it] }
    }

    fun getDiscardPositions(): Set<Int> {
        return (0..4).toSet() - holdPositions
    }

    companion object {
        // Generate all 32 possible hold combinations (2^5)
        fun generateAllCombinations(): List<Set<Int>> {
            val combinations = mutableListOf<Set<Int>>()
            
            // For each number from 0 to 31 (binary 00000 to 11111)
            for (i in 0..31) {
                val holdPositions = mutableSetOf<Int>()
                
                // Check each bit position
                for (bit in 0..4) {
                    if ((i shr bit) and 1 == 1) {
                        holdPositions.add(bit)
                    }
                }
                combinations.add(holdPositions)
            }
            
            return combinations
        }

        fun describe(holdPositions: Set<Int>, cards: List<Card>): String {
            return when (holdPositions.size) {
                0 -> "Discard all"
                1 -> "Hold ${cards[holdPositions.first()]}"
                2 -> {
                    val heldCards = holdPositions.map { cards[it] }
                    "Hold ${heldCards.joinToString(", ")}"
                }
                3 -> {
                    val heldCards = holdPositions.map { cards[it] }
                    "Hold ${heldCards.joinToString(", ")}"
                }
                4 -> {
                    val discardPos = (0..4).toSet() - holdPositions
                    "Discard ${cards[discardPos.first()]}"
                }
                5 -> "Hold all"
                else -> "Unknown combination"
            }
        }
    }
}