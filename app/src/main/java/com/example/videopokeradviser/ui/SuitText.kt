package com.example.videopokeradviser.ui

private val SUIT_SYMBOLS = Regex("[♥♦♣♠]")

/**
 * Forces suit symbols to render as plain text rather than emoji, so they take the text
 * colour. The emoji glyphs for clubs and spades are black, which disappears on the dark theme.
 */
fun String.withTextSuits(): String = replace(SUIT_SYMBOLS) { it.value + "︎" }
