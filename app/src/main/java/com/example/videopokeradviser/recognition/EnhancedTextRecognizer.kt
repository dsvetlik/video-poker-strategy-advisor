package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Enhanced ML Kit text recognizer that uses multiple script engines with voting system
 * for improved digital card font recognition accuracy.
 * 
 * Implements Task 11F from VIDEO_POKER_IMPLEMENTATION_PLAN.md:
 * - Multiple ML Kit recognizers (Latin, Chinese, Korean scripts)
 * - Parallel recognition instead of sequential fallback
 * - Voting algorithm requiring 2/3 engines to agree on result
 * - Weight results by confidence scores and engine reliability
 */
class EnhancedTextRecognizer {
    
    companion object {
        private const val TAG = "EnhancedTextRecognizer"
        private const val MIN_CONFIDENCE_THRESHOLD = 0.1f
        private const val AGREEMENT_THRESHOLD = 2 // Require 2 out of 3 engines to agree
    }
    
    // Multiple ML Kit text recognizers for different scripts
    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.Builder().build())
    private val chineseRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val koreanRecognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    
    // Rank-specific preprocessor for improved card recognition
    private val rankAreaPreprocessor = RankAreaPreprocessor()
    
    // Engine reliability weights based on expected performance for card recognition
    private val engineWeights = mapOf(
        "latin" to 1.0f,     // Standard weight - designed for western text
        "chinese" to 0.9f,   // Slightly lower - different character training
        "korean" to 0.8f     // Lower weight - most different from card fonts
    )
    
    /**
     * Data class representing a recognition result from a single engine
     */
    data class RecognitionResult(
        val engine: String,
        val text: String,
        val confidence: Float,
        val weightedScore: Float
    )
    
    /**
     * Interface for handling enhanced recognition results
     */
    interface EnhancedRecognitionCallback {
        fun onSuccess(result: VotingResult)
        fun onFailure(exception: Exception)
    }
    
    /**
     * Data class representing the final voting result
     */
    data class VotingResult(
        val recognizedText: String,
        val confidence: Float,
        val agreementCount: Int,
        val totalEngines: Int,
        val individualResults: List<RecognitionResult>
    )
    
    /**
     * Performs parallel text recognition using multiple engines with voting system
     */
    fun recognizeTextWithVoting(bitmap: Bitmap, callback: EnhancedRecognitionCallback) {
        Log.d(TAG, "Starting enhanced recognition with voting system")
        
        // Use coroutines for parallel processing
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val results = recognizeWithAllEnginesParallel(bitmap)
                val votingResult = performVoting(results)
                
                Log.d(TAG, "Voting complete. Winner: '${votingResult.recognizedText}' " +
                        "(${votingResult.agreementCount}/${votingResult.totalEngines} engines agreed)")
                
                callback.onSuccess(votingResult)
            } catch (e: Exception) {
                Log.e(TAG, "Enhanced recognition failed", e)
                callback.onFailure(e)
            }
        }
    }
    
    /**
     * Enhanced recognition with rank-area preprocessing for improved card rank detection.
     * Uses Task 11G optimizations: crop-to-rank-area, character-specific strategies, 
     * and video poker display optimizations.
     */
    fun recognizeCardRankWithVoting(bitmap: Bitmap, callback: EnhancedRecognitionCallback) {
        Log.d(TAG, "Starting rank-optimized recognition with voting system")
        
        // Use coroutines for parallel processing
        CoroutineScope(Dispatchers.Main).launch {
            try {
                // First try with rank-area preprocessing
                val rankOptimizedResults = recognizeWithRankPreprocessing(bitmap)
                
                if (rankOptimizedResults.isNotEmpty()) {
                    val votingResult = performVoting(rankOptimizedResults)
                    
                    // If rank preprocessing gives good results, use it
                    if (votingResult.agreementCount >= 2 || votingResult.confidence > 0.6f) {
                        Log.d(TAG, "Rank preprocessing successful. Winner: '${votingResult.recognizedText}' " +
                                "(${votingResult.agreementCount}/${votingResult.totalEngines} engines agreed)")
                        callback.onSuccess(votingResult)
                        return@launch
                    }
                }
                
                // Fallback to standard recognition if rank preprocessing doesn't give confident results
                Log.d(TAG, "Rank preprocessing inconclusive, falling back to standard recognition")
                val standardResults = recognizeWithAllEnginesParallel(bitmap)
                val standardVotingResult = performVoting(standardResults)
                
                Log.d(TAG, "Standard voting complete. Winner: '${standardVotingResult.recognizedText}' " +
                        "(${standardVotingResult.agreementCount}/${standardVotingResult.totalEngines} engines agreed)")
                
                callback.onSuccess(standardVotingResult)
            } catch (e: Exception) {
                Log.e(TAG, "Rank-optimized recognition failed", e)
                callback.onFailure(e)
            }
        }
    }
    
    /**
     * Performs recognition using rank-area preprocessing variations.
     */
    private suspend fun recognizeWithRankPreprocessing(bitmap: Bitmap): List<RecognitionResult> {
        return withContext(Dispatchers.IO) {
            try {
                Log.d(TAG, "Applying rank-area preprocessing...")
                
                // Generate rank-optimized variations
                val rankVariations = rankAreaPreprocessor.preprocessForRankRecognition(bitmap)
                Log.d(TAG, "Generated ${rankVariations.size} rank-optimized variations")
                
                // Test each variation with all engines and collect best results
                val allResults = mutableListOf<RecognitionResult>()
                
                rankVariations.forEachIndexed { index, variation ->
                    Log.d(TAG, "Testing variation $index (${variation.width}x${variation.height})")
                    
                    val deferredResults = listOf(
                        async { recognizeWithEngine(variation, latinRecognizer, "latin_rank_$index") },
                        async { recognizeWithEngine(variation, chineseRecognizer, "chinese_rank_$index") },
                        async { recognizeWithEngine(variation, koreanRecognizer, "korean_rank_$index") }
                    )
                    
                    val variationResults = deferredResults.awaitAll()
                    allResults.addAll(variationResults)
                    
                    // Clean up variation bitmap if not the original
                    if (variation != bitmap) {
                        variation.recycle()
                    }
                }
                
                // Filter and return best results from each engine
                val bestResults = mapOf(
                    "latin" to allResults.filter { it.engine.startsWith("latin") }.maxByOrNull { it.weightedScore },
                    "chinese" to allResults.filter { it.engine.startsWith("chinese") }.maxByOrNull { it.weightedScore },
                    "korean" to allResults.filter { it.engine.startsWith("korean") }.maxByOrNull { it.weightedScore }
                ).values.filterNotNull()
                
                Log.d(TAG, "Rank preprocessing complete. Best results from each engine:")
                bestResults.forEach { result ->
                    Log.d(TAG, "  ${result.engine}: '${result.text}' (conf: ${result.confidence}, weighted: ${result.weightedScore})")
                }
                
                bestResults
            } catch (e: Exception) {
                Log.e(TAG, "Error in rank preprocessing", e)
                emptyList()
            }
        }
    }
    
    /**
     * Runs all three recognition engines in parallel using coroutines
     */
    private suspend fun recognizeWithAllEnginesParallel(bitmap: Bitmap): List<RecognitionResult> {
        return withContext(Dispatchers.IO) {
            val deferredResults = listOf(
                async { recognizeWithEngine(bitmap, latinRecognizer, "latin") },
                async { recognizeWithEngine(bitmap, chineseRecognizer, "chinese") },
                async { recognizeWithEngine(bitmap, koreanRecognizer, "korean") }
            )
            
            // Wait for all engines to complete
            val results = deferredResults.awaitAll()
            
            Log.d(TAG, "All engines completed. Results:")
            results.forEachIndexed { index, result ->
                Log.d(TAG, "  Engine ${result.engine}: '${result.text}' " +
                        "(conf: ${result.confidence}, weighted: ${result.weightedScore})")
            }
            
            results
        }
    }
    
    /**
     * Recognizes text using a single ML Kit engine
     */
    private suspend fun recognizeWithEngine(
        bitmap: Bitmap, 
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        engineName: String
    ): RecognitionResult {
        return suspendCoroutine { continuation ->
            try {
                Log.d(TAG, "Starting $engineName engine recognition")
                
                // Prepare image with safe scaling
                val processedBitmap = prepareImageForRecognition(bitmap)
                val image = InputImage.fromBitmap(processedBitmap, 0)
                
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        val text = visionText.text.trim()
                        val confidence = calculateAverageConfidence(visionText)
                        val engineWeight = engineWeights[engineName] ?: 1.0f
                        val weightedScore = confidence * engineWeight
                        
                        Log.d(TAG, "$engineName result: '$text' (conf: $confidence, weighted: $weightedScore)")
                        
                        // Clean up if we created a scaled bitmap
                        if (processedBitmap != bitmap) {
                            processedBitmap.recycle()
                        }
                        
                        val result = RecognitionResult(engineName, text, confidence, weightedScore)
                        continuation.resume(result)
                    }
                    .addOnFailureListener { exception ->
                        Log.w(TAG, "$engineName engine failed", exception)
                        
                        // Clean up if we created a scaled bitmap
                        if (processedBitmap != bitmap) {
                            processedBitmap.recycle()
                        }
                        
                        // Return empty result instead of failing
                        val result = RecognitionResult(engineName, "", 0.0f, 0.0f)
                        continuation.resume(result)
                    }
            } catch (e: Exception) {
                Log.e(TAG, "$engineName engine setup failed", e)
                val result = RecognitionResult(engineName, "", 0.0f, 0.0f)
                continuation.resume(result)
            }
        }
    }
    
    /**
     * Prepares image for recognition with safe scaling
     */
    private fun prepareImageForRecognition(bitmap: Bitmap): Bitmap {
        val maxDimension = 1500 // Safe maximum for mobile devices
        val currentMax = maxOf(bitmap.width, bitmap.height)
        
        return if (currentMax > maxDimension) {
            // Scale down if too large
            val scaleFactor = maxDimension.toFloat() / currentMax
            Log.d(TAG, "Scaling image down by ${scaleFactor}x")
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scaleFactor).toInt(),
                (bitmap.height * scaleFactor).toInt(),
                true
            )
        } else if (currentMax < 400) {
            // Scale up if very small (digital cards often need upscaling)
            val scaleFactor = minOf(2.0f, 800.0f / currentMax)
            Log.d(TAG, "Scaling image up by ${scaleFactor}x")
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scaleFactor).toInt(),
                (bitmap.height * scaleFactor).toInt(),
                true
            )
        } else {
            bitmap // Use original
        }
    }
    
    /**
     * Calculates average confidence from ML Kit text recognition result
     */
    private fun calculateAverageConfidence(visionText: com.google.mlkit.vision.text.Text): Float {
        var totalConfidence = 0f
        var elementCount = 0
        
        visionText.textBlocks.forEach { block ->
            block.lines.forEach { line ->
                line.elements.forEach { element ->
                    // ML Kit doesn't expose confidence scores directly in newer versions
                    // Use a heuristic based on text quality and length
                    val textLength = element.text.length
                    val hasValidChars = element.text.any { it.isLetterOrDigit() }
                    
                    // Assign confidence based on text characteristics
                    val confidence = when {
                        !hasValidChars -> 0.1f
                        textLength >= 2 -> 0.8f
                        textLength == 1 -> 0.6f
                        else -> 0.3f
                    }
                    
                    totalConfidence += confidence
                    elementCount++
                }
            }
        }
        
        return if (elementCount > 0) totalConfidence / elementCount else 0f
    }
    
    /**
     * Performs voting algorithm to determine best recognition result
     */
    private fun performVoting(results: List<RecognitionResult>): VotingResult {
        Log.d(TAG, "Performing voting on ${results.size} results")
        
        // Filter out empty results
        val validResults = results.filter { it.text.isNotEmpty() && it.confidence > MIN_CONFIDENCE_THRESHOLD }
        
        if (validResults.isEmpty()) {
            Log.w(TAG, "No valid results from any engine")
            return VotingResult("", 0f, 0, results.size, results)
        }
        
        // Group results by text content (case-insensitive)
        val groupedResults = validResults.groupBy { it.text.uppercase().trim() }
        
        Log.d(TAG, "Grouped results: ${groupedResults.keys}")
        
        // Find the group with the highest consensus
        val bestGroup = groupedResults.maxByOrNull { (text, group) ->
            val agreementCount = group.size
            val totalWeightedScore = group.sumOf { it.weightedScore.toDouble() }
            
            Log.d(TAG, "Group '$text': $agreementCount engines, weighted score: $totalWeightedScore")
            
            // Prioritize agreement count, then weighted score
            agreementCount * 10.0 + totalWeightedScore
        }
        
        return if (bestGroup != null && bestGroup.value.size >= AGREEMENT_THRESHOLD) {
            val (winningText, winningGroup) = bestGroup
            val totalConfidence = winningGroup.sumOf { it.weightedScore.toDouble() }.toFloat() / winningGroup.size
            
            Log.d(TAG, "Voting winner: '$winningText' with ${winningGroup.size} engines agreeing")
            
            VotingResult(
                recognizedText = winningText,
                confidence = totalConfidence,
                agreementCount = winningGroup.size,
                totalEngines = results.size,
                individualResults = results
            )
        } else {
            // No consensus reached, return best individual result
            val bestIndividual = validResults.maxByOrNull { it.weightedScore }
            
            Log.d(TAG, "No consensus reached. Best individual: '${bestIndividual?.text}' from ${bestIndividual?.engine}")
            
            VotingResult(
                recognizedText = bestIndividual?.text ?: "",
                confidence = bestIndividual?.weightedScore ?: 0f,
                agreementCount = 1,
                totalEngines = results.size,
                individualResults = results
            )
        }
    }
    
    /**
     * Recognizes text from multiple card images using voting system
     */
    fun recognizeMultipleCardsWithVoting(
        cardBitmaps: List<Bitmap>,
        callback: MultipleVotingCallback
    ) {
        val results = mutableListOf<VotingResult?>()
        var processedCount = 0
        
        // Initialize results list with nulls
        repeat(cardBitmaps.size) { results.add(null) }
        
        cardBitmaps.forEachIndexed { index, bitmap ->
            recognizeTextWithVoting(bitmap, object : EnhancedRecognitionCallback {
                override fun onSuccess(result: VotingResult) {
                    synchronized(results) {
                        results[index] = result
                        processedCount++
                        
                        if (processedCount == cardBitmaps.size) {
                            callback.onAllComplete(results.filterNotNull())
                        }
                    }
                }
                
                override fun onFailure(exception: Exception) {
                    synchronized(results) {
                        results[index] = VotingResult("", 0f, 0, 3, emptyList())
                        processedCount++
                        
                        if (processedCount == cardBitmaps.size) {
                            callback.onAllComplete(results.map { 
                                it ?: VotingResult("", 0f, 0, 3, emptyList()) 
                            })
                        }
                    }
                }
            })
        }
    }
    
    /**
     * Interface for handling multiple card voting results
     */
    interface MultipleVotingCallback {
        fun onAllComplete(votingResults: List<VotingResult>)
    }
    
    /**
     * Cleans up all text recognizer resources
     */
    fun cleanup() {
        latinRecognizer.close()
        chineseRecognizer.close()
        koreanRecognizer.close()
    }
}