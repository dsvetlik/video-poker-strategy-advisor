package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card

class JacksOrBetterStrategy(private val payoutTable: PayoutTable) {
    
    private val strategyCache = mutableMapOf<String, StrategyRecommendation>()
    private val recommendationEngine = RecommendationEngine(payoutTable)
    
    fun getOptimalPlay(cards: List<Card>): StrategyRecommendation {
        require(cards.size == 5) { "Must provide exactly 5 cards" }
        
        // Check cache first
        val handKey = createHandKey(cards)
        val cachedResult = strategyCache[handKey]
        if (cachedResult != null) {
            return cachedResult
        }
        
        // Use the recommendation engine to calculate optimal play
        val recommendation = recommendationEngine.getRecommendation(cards)
        
        // Cache the result
        strategyCache[handKey] = recommendation
        
        return recommendation
    }
    
    private fun createHandKey(cards: List<Card>): String {
        return cards.sortedWith(compareBy({ it.rank.value }, { it.suit.ordinal }))
            .joinToString("") { "${it.rank.symbol}${it.suit.symbol}" }
    }
    
    fun clearCache() {
        strategyCache.clear()
    }
    
    fun getCacheSize(): Int {
        return strategyCache.size
    }
}