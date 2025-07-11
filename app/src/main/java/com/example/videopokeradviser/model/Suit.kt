package com.example.videopokeradviser.model

enum class Suit(val symbol: String, val displayName: String) {
    HEARTS("♥", "Hearts"),
    DIAMONDS("♦", "Diamonds"),
    CLUBS("♣", "Clubs"),
    SPADES("♠", "Spades");

    companion object {
        fun fromSymbol(symbol: String): Suit? {
            return values().find { it.symbol == symbol }
        }

        fun fromDisplayName(name: String): Suit? {
            return values().find { it.displayName.equals(name, ignoreCase = true) }
        }

        fun fromText(text: String): Suit? {
            return fromSymbol(text) ?: fromDisplayName(text)
        }
    }
}