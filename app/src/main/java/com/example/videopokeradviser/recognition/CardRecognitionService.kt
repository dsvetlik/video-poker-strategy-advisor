package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card

class CardRecognitionService {
    
    companion object {
        private const val TAG = "CardRecognitionService"
        private const val EXPECTED_CARD_COUNT = 5
    }
    
    private val cardDetector = CardDetector()
    private val textRecognizer = TextRecognizer()
    
    interface RecognitionCallback {
        fun onSuccess(recognizedCards: List<RecognizedCard>)
        fun onFailure(exception: Exception)
        fun onPartialSuccess(recognizedCards: List<RecognizedCard>, errorMessage: String)
    }
    
    data class RecognizedCard(
        val position: Int,
        val card: Card?,
        val rawText: String,
        val confidence: Float,
        val detectedCard: DetectedCard?
    )
    
    fun recognizeCardsFromImage(bitmap: Bitmap, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "Starting card recognition from image")
            
            // Step 1: Detect card regions
            val detectedCards = cardDetector.detectCards(bitmap)
            
            if (detectedCards.isEmpty()) {
                callback.onFailure(Exception("No cards detected in image"))
                return
            }
            
            Log.d(TAG, "Detected ${detectedCards.size} card regions")
            
            // Step 2: Extract preprocessed bitmaps for text recognition
            val preprocessedBitmaps = detectedCards.map { it.preprocessedBitmap }
            
            // Step 3: Perform text recognition on all cards
            textRecognizer.recognizeMultipleCards(preprocessedBitmaps, object : TextRecognizer.MultipleCardCallback {
                override fun onAllComplete(recognizedTexts: List<String>) {
                    processRecognitionResults(detectedCards, recognizedTexts, callback)
                }
            })
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during card recognition", e)
            callback.onFailure(e)
        }
    }
    
    private fun processRecognitionResults(
        detectedCards: List<DetectedCard>,
        recognizedTexts: List<String>,
        callback: RecognitionCallback
    ) {
        try {
            Log.d(TAG, "Processing recognition results for ${detectedCards.size} cards")
            
            val recognizedCards = mutableListOf<RecognizedCard>()
            var successCount = 0
            var partialFailures = mutableListOf<String>()
            
            // Process each detected card
            for (i in detectedCards.indices) {
                val detectedCard = detectedCards[i]
                val rawText = if (i < recognizedTexts.size) recognizedTexts[i] else ""
                
                Log.d(TAG, "Card ${detectedCard.position}: Raw text='$rawText'")
                
                // Parse text to card
                val parsedCard = if (rawText.isNotEmpty()) {
                    CardParser.parseCard(rawText)
                } else {
                    null
                }
                
                // Calculate confidence based on parsing success and text quality
                val confidence = calculateConfidence(rawText, parsedCard)
                
                val recognizedCard = RecognizedCard(
                    position = detectedCard.position,
                    card = parsedCard,
                    rawText = rawText,
                    confidence = confidence,
                    detectedCard = detectedCard
                )
                
                recognizedCards.add(recognizedCard)
                
                if (parsedCard != null) {
                    successCount++
                    Log.d(TAG, "Card ${detectedCard.position}: Successfully parsed as ${parsedCard}")
                } else {
                    partialFailures.add("Position ${detectedCard.position}: Failed to parse '$rawText'")
                    Log.w(TAG, "Card ${detectedCard.position}: Failed to parse text '$rawText'")
                }
            }
            
            // Handle results based on success rate
            when {
                successCount == EXPECTED_CARD_COUNT -> {
                    Log.d(TAG, "All $successCount cards recognized successfully")
                    callback.onSuccess(recognizedCards)
                }
                successCount > 0 -> {
                    val errorMessage = "Recognized $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Failed: ${partialFailures.joinToString("; ")}"
                    Log.w(TAG, errorMessage)
                    callback.onPartialSuccess(recognizedCards, errorMessage)
                }
                else -> {
                    val errorMessage = "Failed to recognize any cards. Issues: ${partialFailures.joinToString("; ")}"
                    Log.e(TAG, errorMessage)
                    callback.onFailure(Exception(errorMessage))
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing recognition results", e)
            callback.onFailure(e)
        }
    }
    
    private fun calculateConfidence(rawText: String, parsedCard: Card?): Float {
        var confidence = 0.0f
        
        // Base confidence from parsing success
        confidence += if (parsedCard != null) 0.6f else 0.0f
        
        // Text length factor (reasonable card text should be 2-4 characters)
        val textLength = rawText.trim().length
        confidence += when (textLength) {
            in 2..4 -> 0.2f
            in 1..1 -> 0.1f
            in 5..6 -> 0.1f
            else -> 0.0f
        }
        
        // Text quality factor (contains expected characters)
        val hasRankChar = rawText.any { it in "AKQJ23456789T" }
        val hasSuitChar = rawText.any { it in "♠♥♦♣SHDC" }
        
        if (hasRankChar) confidence += 0.1f
        if (hasSuitChar) confidence += 0.1f
        
        return confidence.coerceIn(0.0f, 1.0f)
    }
    
    fun optimizeRecognitionResults(recognizedCards: List<RecognizedCard>): List<RecognizedCard> {
        // Apply additional logic to improve recognition accuracy
        val optimizedCards = mutableListOf<RecognizedCard>()
        
        // Use CardParser's best match selection for better results
        val allTexts = recognizedCards.map { it.rawText }
        val bestMatches = CardParser.findBestCardMatches(allTexts, EXPECTED_CARD_COUNT)
        
        recognizedCards.forEachIndexed { index, originalCard ->
            val bestMatch = if (index < bestMatches.size) bestMatches[index] else null
            
            val optimizedCard = if (bestMatch != null && bestMatch != originalCard.card) {
                // Update with better parsed result
                originalCard.copy(
                    card = bestMatch,
                    confidence = originalCard.confidence + 0.1f // Slight confidence boost for optimization
                )
            } else {
                originalCard
            }
            
            optimizedCards.add(optimizedCard)
        }
        
        return optimizedCards
    }
    
    fun recognizeSpecificCard(bitmap: Bitmap, callback: SingleCardCallback) {
        try {
            textRecognizer.recognizeText(bitmap, object : TextRecognizer.RecognitionCallback {
                override fun onSuccess(recognizedText: String) {
                    val parsedCard = CardParser.parseCard(recognizedText)
                    val confidence = calculateConfidence(recognizedText, parsedCard)
                    
                    val recognizedCard = RecognizedCard(
                        position = 0,
                        card = parsedCard,
                        rawText = recognizedText,
                        confidence = confidence,
                        detectedCard = null
                    )
                    
                    callback.onCardRecognized(recognizedCard)
                }
                
                override fun onFailure(exception: Exception) {
                    callback.onError(exception)
                }
            })
        } catch (e: Exception) {
            callback.onError(e)
        }
    }
    
    interface SingleCardCallback {
        fun onCardRecognized(recognizedCard: RecognizedCard)
        fun onError(exception: Exception)
    }
    
    fun getRecognitionStats(recognizedCards: List<RecognizedCard>): RecognitionStats {
        val totalCards = recognizedCards.size
        val successfulCards = recognizedCards.count { it.card != null }
        val averageConfidence = if (recognizedCards.isNotEmpty()) {
            recognizedCards.map { it.confidence }.average().toFloat()
        } else {
            0.0f
        }
        
        return RecognitionStats(
            totalCards = totalCards,
            successfulCards = successfulCards,
            successRate = if (totalCards > 0) successfulCards.toFloat() / totalCards else 0.0f,
            averageConfidence = averageConfidence
        )
    }
    
    data class RecognitionStats(
        val totalCards: Int,
        val successfulCards: Int,
        val successRate: Float,
        val averageConfidence: Float
    )
    
    fun cleanup() {
        textRecognizer.cleanup()
    }
}