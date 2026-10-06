package com.example.videopokeradviser.strategy

/**
 * Games the strategy engine can advise on. They are all Jacks or Better with a different
 * pay table - most of the difference is what four of a kind pays, by rank and by kicker -
 * so the same exact-EV enumeration plays each of them correctly once it has the payouts.
 *
 * Wild card games are not here: a wild card changes how a hand is scored, not just what
 * it pays.
 */
enum class Game(val displayName: String) {
    JACKS_OR_BETTER("Jacks or Better"),
    BONUS_POKER("Bonus Poker"),
    BONUS_POKER_DELUXE("Bonus Poker Deluxe"),
    DOUBLE_BONUS("Double Bonus"),
    DOUBLE_DOUBLE_BONUS("Double Double Bonus"),
    TRIPLE_DOUBLE_BONUS("Triple Double Bonus"),

    /** A pay table read off a machine that fits none of the games above; it has no presets. */
    CUSTOM("Unlisted game")
}

/** Works out which [Game] the vision model read off the screen. */
object GameVariant {

    // Words that mark a game with its own scoring or pay table, e.g. Deuces Wild, Super
    // Double Bonus, Double Bonus Plus, Aces and Faces, Ultimate X. Matching one of these to
    // the nearest supported game would give advice that looks right and is not.
    private val UNSUPPORTED_WORDS =
        listOf("wild", "deuces", "joker", "tens or better", "super", "plus", "aces", "ultimate")

    // Most specific first: "double bonus" is also inside "double double bonus".
    private val GAME_PHRASES = listOf(
        "triple double bonus" to Game.TRIPLE_DOUBLE_BONUS,
        "triple bonus" to null,
        "double double bonus" to Game.DOUBLE_DOUBLE_BONUS,
        "double bonus" to Game.DOUBLE_BONUS,
        "bonus poker deluxe" to Game.BONUS_POKER_DELUXE,
        "bonus deluxe" to Game.BONUS_POKER_DELUXE,
        "bonus" to Game.BONUS_POKER,
        "jacks or better" to Game.JACKS_OR_BETTER
    )

    /** Null for a missing label or a game that is not supported. */
    fun fromLabel(label: String?): Game? {
        if (label.isNullOrBlank()) return null
        val words = label.lowercase().replace(Regex("[^a-z]+"), " ").trim()
            .replace(Regex("\\bdbl\\b"), "double") // machines abbreviate: "10/7 DBL BONUS"
        if (UNSUPPORTED_WORDS.any { words.contains(it) }) return null
        return GAME_PHRASES.firstOrNull { words.contains(it.first) }?.second
    }

    fun isJacksOrBetter(label: String?): Boolean = fromLabel(label) == Game.JACKS_OR_BETTER
}
