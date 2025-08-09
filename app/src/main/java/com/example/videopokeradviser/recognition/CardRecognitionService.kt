package com.example.videopokeradviser.recognition

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

/**
 * Simplified card recognition service using learning template system with Tesseract fallback.
 * Phase 3 architecture: Template matching → OCR fallback → User correction
 */
class CardRecognitionService(private val context: Context) {
    
    companion object {
        private const val TAG = "CardRecognitionService"
        private const val EXPECTED_CARD_COUNT = 5
        private const val USE_OPENCV = true
        private const val TEMPLATE_CONFIDENCE_THRESHOLD = 40f // Lowered to rely more on template matching
    }
    
    private val cardDetector = CardDetector()
    private val openCVCardDetector = OpenCVCardDetector()
    private val learningTemplateRecognizer = LearningTemplateRecognizer(context)
    private val tesseractRecognizer = TesseractRecognizer(context) // Simplified fallback only
    private val suitDetector = SuitDetector()
    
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
        val detectedCard: DetectedCard?,
        val templateSource: String? = null,
        val templatePath: String? = null,
        val suitDetectorResult: String? = null,
        val suitsMatch: Boolean? = null
    )
    
    /**
     * Simplified recognition pipeline: Template matching → Tesseract fallback → User correction
     */
    fun recognizeCardsFromImage(bitmap: Bitmap, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "=== STARTING SIMPLIFIED CARD RECOGNITION ===")
            Log.d(TAG, "Input image: ${bitmap.width}x${bitmap.height} pixels")
            
            // Step 1: Detect card regions using OpenCV (already proven to work perfectly)
            Log.d(TAG, "Step 1: Detecting card regions...")
            val detectedCards = if (USE_OPENCV) {
                val cards = openCVCardDetector.detectCards(bitmap)
                if (cards.isEmpty()) {
                    Log.w(TAG, "OpenCV found no cards, falling back to grid detection")
                    cardDetector.detectCards(bitmap)
                } else {
                    cards
                }
            } else {
                cardDetector.detectCards(bitmap)
            }
            
            if (detectedCards.isEmpty()) {
                Log.e(TAG, "FAILURE: No cards detected in image")
                callback.onFailure(Exception("No cards detected - check card area detection logic"))
                return
            }
            
            Log.d(TAG, "SUCCESS: Detected ${detectedCards.size} card regions")
            
            // DEBUG: Save card images
            saveDebugImages(detectedCards)
            
            // Step 2: Perform template-first recognition
            Log.d(TAG, "Step 2: Starting template-first recognition...")
            performTemplateFirstRecognition(detectedCards, callback)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during card recognition", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Simplified template-first recognition: Template matching → Tesseract fallback only when needed
     */
    private fun performTemplateFirstRecognition(detectedCards: List<DetectedCard>, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "Starting template-first recognition for ${detectedCards.size} cards")
            
            val recognizedCards = mutableListOf<RecognizedCard>()
            var processedCount = 0
            
            detectedCards.forEachIndexed { index, detectedCard ->
                Log.d(TAG, "Processing card $index with template matching...")
                
                // Step 1: Try template matching first
                val templateResult = learningTemplateRecognizer.recognizeCard(detectedCard.bitmap)
                
                if (templateResult.overallConfidence >= TEMPLATE_CONFIDENCE_THRESHOLD / 100f) {
                    // Template matching succeeded - prioritize template results over fallback
                    val templateRank = templateResult.bestMatch?.rank
                    val templateSuit = templateResult.bestMatch?.suit
                    
                    val card = when {
                        templateRank != null && templateSuit != null -> {
                            // Both rank and suit from templates (best case)
                            Card(templateRank, templateSuit)
                        }
                        templateRank != null -> {
                            // Rank from template, try suit detection as fallback
                            val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                            if (detectedSuit != null) Card(templateRank, detectedSuit) else null
                        }
                        else -> null
                    }
                    
                    Log.d(TAG, "Template matching SUCCESS for card $index: $card (confidence: ${templateResult.overallConfidence * 100}%)")
                    
                    // Test SuitDetector independently for comparison (DEBUG - no behavior change)
                    val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                    val suitsMatch = (detectedSuit == templateSuit)
                    
                    Log.d(TAG, "SUIT DEBUG card $index - Template: $templateSuit, SuitDetector: $detectedSuit, Match: $suitsMatch")
                    
                    val recognizedCard = RecognizedCard(
                        position = detectedCard.position,
                        card = card,
                        rawText = "${card?.rank}${card?.suit?.symbol}",
                        confidence = templateResult.overallConfidence,
                        detectedCard = detectedCard,
                        templateSource = templateResult.bestMatch?.templateSource,
                        templatePath = templateResult.bestMatch?.templatePath,
                        suitDetectorResult = detectedSuit?.name,
                        suitsMatch = suitsMatch
                    )
                    
                    addRecognizedCard(recognizedCards, index, recognizedCard, detectedCards.size, callback)
                } else {
                    // Template matching failed or low confidence - fallback to Tesseract
                    Log.d(TAG, "Template matching low confidence for card $index (${templateResult.overallConfidence * 100}%), trying Tesseract fallback...")
                    tryTesseractFallback(index, detectedCard, recognizedCards, detectedCards.size, callback)
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in template-first recognition", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Helper method to add recognized card and check if all cards are processed
     */
    private fun addRecognizedCard(
        recognizedCards: MutableList<RecognizedCard>,
        index: Int,
        recognizedCard: RecognizedCard,
        totalCards: Int,
        callback: RecognitionCallback
    ) {
        synchronized(recognizedCards) {
            // Ensure list is large enough
            while (recognizedCards.size <= index) {
                recognizedCards.add(RecognizedCard(0, null, "", 0f, null))
            }
            recognizedCards[index] = recognizedCard
            
            // Check if all cards are processed
            val processedCount = recognizedCards.count { it.detectedCard != null }
            if (processedCount == totalCards) {
                Log.d(TAG, "All cards processed, returning results")
                processSimplifiedResults(recognizedCards, callback)
            }
        }
    }
    
    /**
     * Simplified Tesseract fallback when template matching fails
     */
    private fun tryTesseractFallback(
        index: Int,
        detectedCard: DetectedCard,
        recognizedCards: MutableList<RecognizedCard>,
        totalCards: Int,
        callback: RecognitionCallback
    ) {
        Log.d(TAG, "Trying Tesseract fallback for card $index...")
        
        // Initialize Tesseract if needed
        if (!tesseractRecognizer.initialize()) {
            Log.w(TAG, "Tesseract initialization failed for card $index")
            createFailedRecognition(index, detectedCard, recognizedCards, totalCards, callback)
            return
        }
        
        tesseractRecognizer.recognizeText(detectedCard.preprocessedBitmap, object : TesseractRecognizer.RecognitionCallback {
            override fun onSuccess(recognizedText: String) {
                Log.d(TAG, "Tesseract result for card $index: '$recognizedText'")
                
                // Combine with suit detection
                val rank = parseRankFromText(recognizedText)
                val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                
                val card = if (rank != null && detectedSuit != null) {
                    Card(rank, detectedSuit)
                } else {
                    null
                }
                
                val confidence = if (card != null) 0.5f else 0.2f // Lower confidence than template matching
                
                // Test SuitDetector for Tesseract fallback cases too (DEBUG)
                val detectedSuitFallback = suitDetector.detectSuit(detectedCard.bitmap)
                val suitMatchFallback = (detectedSuitFallback == card?.suit)
                Log.d(TAG, "SUIT DEBUG card $index (Tesseract) - Card: ${card?.suit}, SuitDetector: $detectedSuitFallback, Match: $suitMatchFallback")
                
                val recognizedCard = RecognizedCard(
                    position = detectedCard.position,
                    card = card,
                    rawText = recognizedText,
                    confidence = confidence,
                    detectedCard = detectedCard,
                    templateSource = "tesseract_fallback",
                    templatePath = null,
                    suitDetectorResult = detectedSuitFallback?.name,
                    suitsMatch = suitMatchFallback
                )
                
                addRecognizedCard(recognizedCards, index, recognizedCard, totalCards, callback)
            }
            
            override fun onFailure(exception: Exception) {
                Log.w(TAG, "Tesseract fallback failed for card $index", exception)
                createFailedRecognition(index, detectedCard, recognizedCards, totalCards, callback)
            }
        })
    }
    
    /**
     * Creates a failed recognition result when all recognition methods fail
     */
    private fun createFailedRecognition(
        index: Int,
        detectedCard: DetectedCard,
        recognizedCards: MutableList<RecognizedCard>,
        totalCards: Int,
        callback: RecognitionCallback
    ) {
        Log.w(TAG, "Creating failed recognition result for card $index")
        
        val recognizedCard = RecognizedCard(
            position = detectedCard.position,
            card = null,
            rawText = "",
            confidence = 0.1f, // Very low confidence for failed recognition
            detectedCard = detectedCard,
            templateSource = "recognition_failed",
            templatePath = null
        )
        
        addRecognizedCard(recognizedCards, index, recognizedCard, totalCards, callback)
    }
    
    /**
     * Processes simplified recognition results
     */
    private fun processSimplifiedResults(recognizedCards: List<RecognizedCard>, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "=== PROCESSING SIMPLIFIED RECOGNITION RESULTS ===")
            
            val successCount = recognizedCards.count { it.card != null }
            val partialFailures = mutableListOf<String>()
            
            recognizedCards.forEachIndexed { index, recognizedCard ->
                if (recognizedCard.card != null) {
                    Log.d(TAG, "Card $index: ✅ SUCCESS - ${recognizedCard.card} (confidence: ${String.format("%.2f", recognizedCard.confidence)})")
                } else {
                    partialFailures.add("Position $index: Recognition failed")
                    Log.w(TAG, "Card $index: ❌ FAILED - (confidence: ${String.format("%.2f", recognizedCard.confidence)})")
                }
            }
            
            Log.d(TAG, "Success rate: $successCount/$EXPECTED_CARD_COUNT (${String.format("%.1f", (successCount.toFloat() / EXPECTED_CARD_COUNT) * 100)}%)")
            
            when {
                successCount == EXPECTED_CARD_COUNT -> {
                    Log.d(TAG, "🎉 COMPLETE SUCCESS: All $successCount cards recognized!")
                    callback.onSuccess(recognizedCards)
                }
                successCount >= 3 -> {
                    val errorMessage = "Recognized $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Failed: ${partialFailures.joinToString("; ")}"
                    Log.w(TAG, "⚠️ PARTIAL SUCCESS: $errorMessage")
                    callback.onPartialSuccess(recognizedCards, errorMessage)
                }
                else -> {
                    val errorMessage = "Only recognized $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Issues: ${partialFailures.joinToString("; ")}"
                    Log.e(TAG, "💥 LOW SUCCESS: $errorMessage")
                    callback.onFailure(Exception(errorMessage))
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing simplified results", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Parses rank from text (simplified version)
     */
    private fun parseRankFromText(text: String): com.example.videopokeradviser.model.Rank? {
        val cleanText = text.trim().uppercase().replace(Regex("[^AKQJ23456789T]"), "")
        
        return when (cleanText) {
            "A", "ACE" -> com.example.videopokeradviser.model.Rank.ACE
            "K", "KING" -> com.example.videopokeradviser.model.Rank.KING
            "Q", "QUEEN" -> com.example.videopokeradviser.model.Rank.QUEEN
            "J", "JACK" -> com.example.videopokeradviser.model.Rank.JACK
            "10", "T" -> com.example.videopokeradviser.model.Rank.TEN
            "9" -> com.example.videopokeradviser.model.Rank.NINE
            "8" -> com.example.videopokeradviser.model.Rank.EIGHT
            "7" -> com.example.videopokeradviser.model.Rank.SEVEN
            "6" -> com.example.videopokeradviser.model.Rank.SIX
            "5" -> com.example.videopokeradviser.model.Rank.FIVE
            "4" -> com.example.videopokeradviser.model.Rank.FOUR
            "3" -> com.example.videopokeradviser.model.Rank.THREE
            "2" -> com.example.videopokeradviser.model.Rank.TWO
            else -> {
                Log.w(TAG, "Unrecognized rank text: '$cleanText'")
                null
            }
        }
    }
    
    /**
     * Simplified recognition for single card (used by UserCorrectionFragment)
     */
    fun recognizeSpecificCard(bitmap: Bitmap, callback: SingleCardCallback) {
        try {
            // Try template matching first
            val templateResult = learningTemplateRecognizer.recognizeCard(bitmap)
            
            val card = if (templateResult.bestMatch?.rank != null && templateResult.bestMatch.suit != null) {
                Card(templateResult.bestMatch.rank, templateResult.bestMatch.suit)
            } else {
                null
            }
            
            val recognizedCard = RecognizedCard(
                position = 0,
                card = card,
                rawText = "${card?.rank}${card?.suit?.symbol}",
                confidence = templateResult.overallConfidence,
                detectedCard = null
            )
            
            callback.onCardRecognized(recognizedCard)
        } catch (e: Exception) {
            callback.onError(e)
        }
    }
    
    /**
     * Interface for single card recognition callback
     */
    interface SingleCardCallback {
        fun onCardRecognized(recognizedCard: RecognizedCard)
        fun onError(exception: Exception)
    }
    
    /**
     * Gets recognition statistics for analysis
     */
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
    
    /**
     * Data class for recognition statistics
     */
    data class RecognitionStats(
        val totalCards: Int,
        val successfulCards: Int,
        val successRate: Float,
        val averageConfidence: Float
    )
    
    /**
     * Cleanup resources
     */
    fun cleanup() {
        tesseractRecognizer.cleanup()
        // LearningTemplateRecognizer doesn't need cleanup
    }
    
    /**
     * Saves debug images for analysis
     */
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