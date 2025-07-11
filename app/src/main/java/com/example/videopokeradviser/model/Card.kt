package com.example.videopokeradviser.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class Card(
    val rank: Rank,
    val suit: Suit
) : Parcelable {
    override fun toString(): String {
        return "${rank.symbol}${suit.symbol}"
    }

    fun getDisplayName(): String {
        return "${rank.symbol} of ${suit.displayName}"
    }

    companion object {
        fun fromString(cardString: String): Card? {
            if (cardString.length < 2) return null
            
            val rankPart = if (cardString.startsWith("10")) "10" else cardString.take(1)
            val suitPart = cardString.drop(rankPart.length)
            
            val rank = Rank.fromText(rankPart) ?: return null
            val suit = Suit.fromText(suitPart) ?: return null
            
            return Card(rank, suit)
        }
    }
}