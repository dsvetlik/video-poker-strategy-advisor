package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
class CardRecognitionService {
    
    companion object {
        private const val TAG = "CardRecognitionService"
        private const val EXPECTED_CARD_COUNT = 5
        private const val USE_OPENCV = true // Toggle between OpenCV and grid detection
    }
    
    private val cardDetector = CardDetector()
    private val openCVCardDetector = OpenCVCardDetector()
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
            Log.d(TAG, "=== STARTING CARD RECOGNITION ===")
            Log.d(TAG, "Input image: ${bitmap.width}x${bitmap.height} pixels")
            
            // Step 1: Detect card regions (try OpenCV first, fallback to grid-based)
            Log.d(TAG, "Step 1: Detecting card regions...")
            
            val detectedCards = if (USE_OPENCV) {
                Log.d(TAG, "Using OpenCV contour detection...")
                try {
                    val cards = openCVCardDetector.detectCards(bitmap)
                    if (cards.isEmpty()) {
                        Log.w(TAG, "OpenCV found no cards, falling back to grid detection")
                        cardDetector.detectCards(bitmap)
                    } else {
                        cards
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "OpenCV detection failed, falling back to grid", e)
                    cardDetector.detectCards(bitmap)
                }
            } else {
                Log.d(TAG, "Using enhanced grid detection...")
                cardDetector.detectCards(bitmap)
            }
            
            if (detectedCards.isEmpty()) {
                Log.e(TAG, "FAILURE: No cards detected in image")
                callback.onFailure(Exception("DEBUG: No cards detected - check card area detection logic"))
                return
            }
            
            Log.d(TAG, "SUCCESS: Detected ${detectedCards.size} card regions")
            
            // Log detailed information about each detected card
            detectedCards.forEachIndexed { index, detectedCard ->
                val rect = detectedCard.boundingRect
                Log.d(TAG, "Card $index: Bounds(${rect.left}, ${rect.top}, ${rect.right}, ${rect.bottom}) " +
                        "Size: ${rect.width()}x${rect.height()}")
            }
            
            // Step 2: Extract preprocessed bitmaps for text recognition
            Log.d(TAG, "Step 2: Extracting preprocessed bitmaps...")
            val preprocessedBitmaps = detectedCards.map { it.preprocessedBitmap }
            Log.d(TAG, "SUCCESS: Extracted ${preprocessedBitmaps.size} preprocessed card images")
            
            // DEBUG: Save card images to see what we're sending to ML Kit
            saveDebugImages(detectedCards)
            
            // Step 3: Perform text recognition on all cards
            Log.d(TAG, "Step 3: Starting ML Kit text recognition...")
            textRecognizer.recognizeMultipleCards(preprocessedBitmaps, object : TextRecognizer.MultipleCardCallback {
                override fun onAllComplete(recognizedTexts: List<String>) {
                    Log.d(TAG, "ML Kit recognition completed. Processing results...")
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
            Log.d(TAG, "=== PROCESSING RECOGNITION RESULTS ===")
            Log.d(TAG, "Detected cards: ${detectedCards.size}, Recognized texts: ${recognizedTexts.size}")
            
            // Log all raw recognized texts first
            recognizedTexts.forEachIndexed { index, text ->
                Log.d(TAG, "ML Kit Text[$index]: '$text' (length: ${text.length})")
            }
            
            val recognizedCards = mutableListOf<RecognizedCard>()
            var successCount = 0
            var partialFailures = mutableListOf<String>()
            
            // Process each detected card
            for (i in detectedCards.indices) {
                val detectedCard = detectedCards[i]
                val rawText = if (i < recognizedTexts.size) recognizedTexts[i] else ""
                
                Log.d(TAG, "=== PROCESSING CARD ${detectedCard.position} ===")
                Log.d(TAG, "Raw text: '$rawText'")
                
                // Parse text to card
                val parsedCard = if (rawText.isNotEmpty()) {
                    Log.d(TAG, "Attempting to parse: '$rawText'")
                    val card = CardParser.parseCard(rawText)
                    if (card != null) {
                        Log.d(TAG, "Parse SUCCESS: $card")
                    } else {
                        Log.w(TAG, "Parse FAILED: Unable to parse '$rawText'")
                        
                        // Try enhanced parsing for digital interfaces
                        Log.d(TAG, "Trying enhanced parsing for digital interface...")
                        tryEnhancedParsing(rawText, recognizedTexts)
                    }
                    card
                } else {
                    Log.w(TAG, "Parse FAILED: Empty text")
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
                    Log.d(TAG, "Card ${detectedCard.position}: ✅ SUCCESS - ${parsedCard} (confidence: ${String.format("%.2f", confidence)})")
                } else {
                    partialFailures.add("Position ${detectedCard.position}: Failed to parse '$rawText'")
                    Log.w(TAG, "Card ${detectedCard.position}: ❌ FAILED - '$rawText' (confidence: ${String.format("%.2f", confidence)})")
                }
            }
            
            // Handle results based on success rate
            Log.d(TAG, "=== FINAL RESULTS ===")
            Log.d(TAG, "Success rate: $successCount/$EXPECTED_CARD_COUNT (${String.format("%.1f", (successCount.toFloat() / EXPECTED_CARD_COUNT) * 100)}%)")
            
            when {
                successCount == EXPECTED_CARD_COUNT -> {
                    Log.d(TAG, "🎉 COMPLETE SUCCESS: All $successCount cards recognized!")
                    recognizedCards.forEach { card ->
                        Log.d(TAG, "  Card ${card.position}: ${card.card} (${String.format("%.2f", card.confidence)})")
                    }
                    callback.onSuccess(recognizedCards)
                }
                successCount > 0 -> {
                    val errorMessage = "Recognized $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Failed: ${partialFailures.joinToString("; ")}"
                    Log.w(TAG, "⚠️ PARTIAL SUCCESS: $errorMessage")
                    callback.onPartialSuccess(recognizedCards, errorMessage)
                }
                else -> {
                    val errorMessage = "Failed to recognize any cards. Issues: ${partialFailures.joinToString("; ")}"
                    Log.e(TAG, "💥 COMPLETE FAILURE: $errorMessage")
                    callback.onFailure(Exception(errorMessage))
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing recognition results", e)
            callback.onFailure(e)
        }
    }
    
    private fun tryEnhancedParsing(failedText: String, allTexts: List<String>): Card? {
        Log.d(TAG, "Enhanced parsing for failed text: '$failedText'")
        
        // Look for separate rank and suit in nearby text elements
        val allNonEmptyTexts = allTexts.filter { it.isNotBlank() }
        Log.d(TAG, "All available texts: ${allNonEmptyTexts.joinToString { "'$it'" }}")
        
        // Try CardParser's enhanced matching
        val bestMatches = CardParser.findBestCardMatches(allNonEmptyTexts, 5)
        val nonNullMatches = bestMatches.filterNotNull()
        
        Log.d(TAG, "Enhanced parsing found ${nonNullMatches.size} potential cards: ${nonNullMatches.joinToString()}")
        
        return nonNullMatches.firstOrNull()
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
    
    private fun saveDebugImages(detectedCards: List<DetectedCard>) {
        try {
            val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            val debugDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "VideoPokerDebug")
            if (!debugDir.exists()) {
                debugDir.mkdirs()
            }
            
            detectedCards.forEachIndexed { index, detectedCard ->
                // Save original card region
                val originalFile = File(debugDir, "card_${index}_original_$timestamp.jpg")
                saveImage(detectedCard.bitmap, originalFile)
                
                // Save preprocessed card region
                val preprocessedFile = File(debugDir, "card_${index}_preprocessed_$timestamp.jpg")
                saveImage(detectedCard.preprocessedBitmap, preprocessedFile)
                
                Log.d(TAG, "DEBUG: Saved card $index images to ${debugDir.absolutePath}")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error saving debug images", e)
        }
    }
    
    private fun saveImage(bitmap: Bitmap, file: File) {
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            Log.d(TAG, "Saved debug image: ${file.name}")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving image ${file.name}", e)
        }
    }
}