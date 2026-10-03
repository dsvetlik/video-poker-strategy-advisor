package com.example.videopokeradviser.strategy

import com.example.videopokeradviser.model.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class StrategyEngine {
    private var currentPayoutTable: PayoutTable = PayoutTable.FULL_PAY_9_6
    private var jacksOrBetterStrategy: JacksOrBetterStrategy = JacksOrBetterStrategy(currentPayoutTable)
    private var evAnalyzer: EVAnalyzer = EVAnalyzer(currentPayoutTable)
    
    fun setPayoutTable(payoutTable: PayoutTable) {
        if (payoutTable != currentPayoutTable) {
            currentPayoutTable = payoutTable
            jacksOrBetterStrategy = JacksOrBetterStrategy(payoutTable)
            evAnalyzer = EVAnalyzer(payoutTable)
        }
    }
    
    fun getCurrentPayoutTable(): PayoutTable = currentPayoutTable
    
    suspend fun getOptimalStrategy(cards: List<Card>): StrategyRecommendation {
        return withContext(Dispatchers.Default) {
            jacksOrBetterStrategy.getOptimalPlay(cards)
        }
    }
    
    fun getOptimalStrategySync(cards: List<Card>): StrategyRecommendation {
        return jacksOrBetterStrategy.getOptimalPlay(cards)
    }
    
    fun clearStrategyCache() {
        jacksOrBetterStrategy.clearCache()
    }
    
    fun getStrategyInfo(): StrategyEngineInfo {
        return StrategyEngineInfo(
            payoutTableName = currentPayoutTable.name,
            expectedReturn = currentPayoutTable.getExpectedReturn(),
            cacheSize = jacksOrBetterStrategy.getCacheSize()
        )
    }
    
    suspend fun getHandAnalysis(cards: List<Card>): EVAnalyzer.HandAnalysis {
        return withContext(Dispatchers.Default) {
            evAnalyzer.analyzeHand(cards)
        }
    }
    
    fun getHandAnalysisSync(cards: List<Card>): EVAnalyzer.HandAnalysis {
        return evAnalyzer.analyzeHand(cards)
    }
    
    suspend fun generateEVReport(cards: List<Card>): String {
        return withContext(Dispatchers.Default) {
            evAnalyzer.generateEVReport(cards)
        }
    }
    
    fun generateEVReportSync(cards: List<Card>): String {
        return evAnalyzer.generateEVReport(cards)
    }
    
    suspend fun calculateDetailedEV(cards: List<Card>, holdPositions: Set<Int>): ExpectedValueCalculator.DetailedEV {
        return withContext(Dispatchers.Default) {
            val calculator = ExpectedValueCalculator(currentPayoutTable)
            calculator.calculateDetailedEV(cards, holdPositions)
        }
    }
    
    companion object {
        fun getAvailablePayoutTables(): List<PayoutTable> {
            return PayoutTable.getAllPresets()
        }
        
        fun createCustomPayoutTable(
            name: String,
            royalFlush: Int = 800,
            straightFlush: Int = 50,
            fourOfAKind: Int = 25,
            fullHouse: Int,
            flush: Int,
            straight: Int = 4,
            threeOfAKind: Int = 3,
            twoPair: Int = 2,
            jacksOrBetter: Int = 1
        ): PayoutTable {
            return PayoutTable(
                name = name,
                royalFlush = royalFlush,
                straightFlush = straightFlush,
                fourOfAKind = fourOfAKind,
                fullHouse = fullHouse,
                flush = flush,
                straight = straight,
                threeOfAKind = threeOfAKind,
                twoPair = twoPair,
                jacksOrBetter = jacksOrBetter
            )
        }
    }
}

data class StrategyEngineInfo(
    val payoutTableName: String,
    val expectedReturn: Double?,
    val cacheSize: Int
) {
    fun getReturnPercentage(): String {
        return expectedReturn?.let { "${String.format("%.2f", it * 100)}%" } ?: "unknown"
    }
}