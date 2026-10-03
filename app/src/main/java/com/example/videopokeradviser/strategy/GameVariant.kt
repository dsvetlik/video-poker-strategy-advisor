package com.example.videopokeradviser.strategy

/**
 * Decides whether the game the vision model read off the screen is one the strategy engine
 * can advise on. Only plain Jacks or Better is implemented; other games need different holds.
 */
object GameVariant {
    const val JACKS_OR_BETTER = "Jacks or Better"

    // Games built on Jacks or Better whose pay tables change the right play.
    private val OTHER_GAME_WORDS = listOf("bonus", "wild", "deuces", "joker")

    /** False for a missing label: an unread game is not known to be supported. */
    fun isJacksOrBetter(label: String?): Boolean {
        if (label.isNullOrBlank()) return false
        val words = label.lowercase().replace(Regex("[^a-z]+"), " ")
        return words.contains("jacks or better") && OTHER_GAME_WORDS.none { words.contains(it) }
    }
}
