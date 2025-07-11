package com.example.videopokeradviser.model

enum class Rank(val symbol: String, val value: Int) {
    TWO("2", 2),
    THREE("3", 3),
    FOUR("4", 4),
    FIVE("5", 5),
    SIX("6", 6),
    SEVEN("7", 7),
    EIGHT("8", 8),
    NINE("9", 9),
    TEN("10", 10),
    JACK("J", 11),
    QUEEN("Q", 12),
    KING("K", 13),
    ACE("A", 14);

    companion object {
        fun fromSymbol(symbol: String): Rank? {
            return values().find { it.symbol.equals(symbol, ignoreCase = true) }
        }

        fun fromValue(value: Int): Rank? {
            return values().find { it.value == value }
        }

        fun fromText(text: String): Rank? {
            return fromSymbol(text.uppercase())
        }
    }
}