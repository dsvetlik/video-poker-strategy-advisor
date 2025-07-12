package com.example.videopokeradviser.recognition

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
class CardRecognitionService(private val context: Context) {
    
    companion object {
        private const val TAG = "CardRecognitionService"
        private const val EXPECTED_CARD_COUNT = 5
        private const val USE_OPENCV = true // Toggle between OpenCV and grid detection
    }
    
    private val cardDetector = CardDetector()
    private val openCVCardDetector = OpenCVCardDetector()
    private val tesseractRecognizer = TesseractRecognizer(context)
    private val suitDetector = SuitDetector()
    private val textRecognizer = TextRecognizer() // Keep as legacy fallback
    private val enhancedTextRecognizer = EnhancedTextRecognizer() // Enhanced voting system
    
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
            
            // Step 3: Perform hybrid recognition (Tesseract + Color Analysis)
            Log.d(TAG, "Step 3: Starting hybrid Tesseract + Color recognition...")
            performHybridRecognition(detectedCards, callback)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error during card recognition", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Performs hybrid recognition using Tesseract for ranks and color analysis for suits.
     */
    private fun performHybridRecognition(detectedCards: List<DetectedCard>, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "Starting hybrid recognition for ${detectedCards.size} cards")
            
            // Initialize Tesseract if needed
            if (!tesseractRecognizer.initialize()) {
                Log.w(TAG, "Tesseract initialization failed, falling back to ML Kit")
                fallbackToMLKit(detectedCards, callback)
                return
            }
            
            val recognizedCards = mutableListOf<RecognizedCard>()
            var processedCount = 0
            
            detectedCards.forEachIndexed { index, detectedCard ->
                Log.d(TAG, "Processing card $index with hybrid approach...")
                
                // Step 1: Use Tesseract to get the rank
                tesseractRecognizer.recognizeText(detectedCard.preprocessedBitmap, object : TesseractRecognizer.RecognitionCallback {
                    override fun onSuccess(recognizedText: String) {
                        Log.d(TAG, "Tesseract result for card $index: '$recognizedText'")
                        
                        // If Tesseract returned empty, invalid, or uncertain result, try enhanced ML Kit voting fallback
                        if (recognizedText.trim().isEmpty() || !isValidRankText(recognizedText) || shouldUseEnhancedVoting(recognizedText)) {
                            Log.w(TAG, "Tesseract result uncertain for card $index ('$recognizedText'), trying enhanced ML Kit voting fallback...")
                            tryEnhancedMLKitFallbackForSingleCard(index, detectedCard, recognizedCards, detectedCards.size, callback)
                            return
                        }
                        
                        // Step 2: Use color analysis to determine suit
                        val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                        Log.d(TAG, "Color analysis result for card $index: $detectedSuit")
                        
                        // Step 3: Combine rank and suit
                        val combinedCard = combineRankAndSuit(recognizedText, detectedSuit, detectedCard.bitmap)
                        val confidence = calculateHybridConfidence(recognizedText, detectedSuit, combinedCard)
                        
                        val recognizedCard = RecognizedCard(
                            position = detectedCard.position,
                            card = combinedCard,
                            rawText = recognizedText + (detectedSuit?.symbol ?: ""),
                            confidence = confidence,
                            detectedCard = detectedCard
                        )
                        
                        synchronized(recognizedCards) {
                            // Insert at correct position
                            while (recognizedCards.size <= index) {
                                recognizedCards.add(RecognizedCard(0, null, "", 0f, null))
                            }
                            recognizedCards[index] = recognizedCard
                            processedCount++
                            
                            if (processedCount == detectedCards.size) {
                                Log.d(TAG, "Hybrid recognition completed for all cards")
                                processHybridResults(recognizedCards, callback)
                            }
                        }
                    }
                    
                    override fun onFailure(exception: Exception) {
                        Log.w(TAG, "Tesseract failed for card $index, trying enhanced ML Kit voting fallback", exception)
                        tryEnhancedMLKitFallbackForSingleCard(index, detectedCard, recognizedCards, detectedCards.size, callback)
                    }
                })
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in hybrid recognition, falling back to ML Kit", e)
            fallbackToMLKit(detectedCards, callback)
        }
    }
    
    /**
     * Validates if the recognized text contains a valid playing card rank.
     */
    private fun isValidRankText(text: String): Boolean {
        val cleanText = text.trim().uppercase().replace(Regex("[^AKQJ23456789T]"), "")
        return cleanText.isNotEmpty() && cleanText.length <= 2 && 
               cleanText.matches(Regex("^(A|K|Q|J|10|T|[2-9])$"))
    }
    
    /**
     * Determines if enhanced ML Kit voting should be used even when Tesseract succeeds.
     * Uses heuristics to detect potentially incorrect Tesseract results.
     */
    private fun shouldUseEnhancedVoting(recognizedText: String): Boolean {
        val cleanText = recognizedText.trim().uppercase()
        
        // Always validate single character results that are commonly confused
        // Based on our testing: "A" vs "4" confusion is common
        val commonlyConfusedRanks = setOf("A", "4", "8", "3", "6", "9") 
        
        if (cleanText in commonlyConfusedRanks) {
            Log.d(TAG, "Text '$cleanText' is commonly confused rank - using enhanced voting for validation")
            return true
        }
        
        // Check for characters that might indicate OCR uncertainty
        if (recognizedText.contains(Regex("[^AKQJ23456789T ]"))) {
            Log.d(TAG, "Text contains non-card characters - using enhanced voting")
            return true
        }
        
        // For very short results (single char), be more cautious
        if (cleanText.length == 1) {
            Log.d(TAG, "Single character result '$cleanText' - using enhanced voting for validation")
            return true
        }
        
        return false
    }
    
    /**
     * Tries enhanced ML Kit voting system for a single card when Tesseract fails.
     */
    private fun tryEnhancedMLKitFallbackForSingleCard(
        index: Int, 
        detectedCard: DetectedCard, 
        recognizedCards: MutableList<RecognizedCard>, 
        totalCards: Int, 
        callback: RecognitionCallback
    ) {
        Log.d(TAG, "Trying enhanced ML Kit voting fallback for card $index...")
        
        enhancedTextRecognizer.recognizeCardRankWithVoting(detectedCard.preprocessedBitmap, 
            object : EnhancedTextRecognizer.EnhancedRecognitionCallback {
                override fun onSuccess(result: EnhancedTextRecognizer.VotingResult) {
                    Log.d(TAG, "Enhanced ML Kit voting result for card $index: '${result.recognizedText}' " +
                            "(${result.agreementCount}/${result.totalEngines} engines agreed, conf: ${result.confidence})")
                    
                    // Try to parse the voting result with suit detection
                    val parsedCard = if (result.recognizedText.isNotEmpty()) {
                        // First try to parse the rank from voting result
                        val rank = parseRankFromText(result.recognizedText)
                        if (rank != null) {
                            // Use color analysis for suit
                            val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                            Card(rank, detectedSuit ?: suitDetector.getDefaultSuit(isRedCard(detectedCard.bitmap)))
                        } else {
                            // Fallback to full card parsing
                            CardParser.parseCard(result.recognizedText)
                        }
                    } else {
                        null
                    }
                    
                    // Adjust confidence based on agreement and parsing success
                    val adjustedConfidence = when {
                        parsedCard != null && result.agreementCount >= 2 -> (result.confidence + 0.2f).coerceAtMost(1.0f)
                        parsedCard != null -> result.confidence
                        else -> (result.confidence * 0.5f).coerceAtMost(0.3f)
                    }
                    
                    val recognizedCard = RecognizedCard(
                        position = detectedCard.position,
                        card = parsedCard,
                        rawText = result.recognizedText,
                        confidence = adjustedConfidence,
                        detectedCard = detectedCard
                    )
                    
                    Log.d(TAG, "Enhanced ML Kit voting for card $index: ${if (parsedCard != null) "SUCCESS - $parsedCard" else "FAILED"} " +
                            "(final confidence: $adjustedConfidence)")
                    
                    synchronized(recognizedCards) {
                        // Insert at correct position
                        while (recognizedCards.size <= index) {
                            recognizedCards.add(RecognizedCard(0, null, "", 0f, null))
                        }
                        recognizedCards[index] = recognizedCard
                        
                        // Check if all cards are processed
                        val processedCount = recognizedCards.count { it.detectedCard != null }
                        if (processedCount == totalCards) {
                            Log.d(TAG, "Hybrid recognition with enhanced ML Kit voting completed for all cards")
                            processHybridResults(recognizedCards, callback)
                        }
                    }
                }
                
                override fun onFailure(exception: Exception) {
                    Log.w(TAG, "Enhanced ML Kit voting also failed for card $index, trying legacy ML Kit fallback", exception)
                    // Fall back to legacy ML Kit as last resort
                    tryLegacyMLKitFallbackForSingleCard(index, detectedCard, recognizedCards, totalCards, callback)
                }
            })
    }
    
    /**
     * Tries legacy ML Kit recognition for a single card when enhanced voting fails.
     */
    private fun tryLegacyMLKitFallbackForSingleCard(
        index: Int, 
        detectedCard: DetectedCard, 
        recognizedCards: MutableList<RecognizedCard>, 
        totalCards: Int, 
        callback: RecognitionCallback
    ) {
        Log.d(TAG, "Trying ML Kit fallback for card $index...")
        
        textRecognizer.recognizeText(detectedCard.preprocessedBitmap, object : TextRecognizer.RecognitionCallback {
            override fun onSuccess(mlKitText: String) {
                Log.d(TAG, "ML Kit fallback result for card $index: '$mlKitText'")
                
                // Try to parse the ML Kit result
                val parsedCard = if (mlKitText.isNotEmpty()) {
                    CardParser.parseCard(mlKitText)
                } else {
                    null
                }
                
                val confidence = if (parsedCard != null) 0.6f else 0.2f
                
                val recognizedCard = RecognizedCard(
                    position = detectedCard.position,
                    card = parsedCard,
                    rawText = mlKitText,
                    confidence = confidence,
                    detectedCard = detectedCard
                )
                
                Log.d(TAG, "ML Kit fallback for card $index: ${if (parsedCard != null) "SUCCESS - $parsedCard" else "FAILED"}")
                
                synchronized(recognizedCards) {
                    // Insert at correct position
                    while (recognizedCards.size <= index) {
                        recognizedCards.add(RecognizedCard(0, null, "", 0f, null))
                    }
                    recognizedCards[index] = recognizedCard
                    
                    // Check if all cards are processed
                    val processedCount = recognizedCards.count { it.detectedCard != null }
                    if (processedCount == totalCards) {
                        Log.d(TAG, "Hybrid recognition with ML Kit fallbacks completed for all cards")
                        processHybridResults(recognizedCards, callback)
                    }
                }
            }
            
            override fun onFailure(exception: Exception) {
                Log.w(TAG, "ML Kit fallback also failed for card $index", exception)
                
                // Last resort: create a failed recognition result
                val recognizedCard = RecognizedCard(
                    position = detectedCard.position,
                    card = null,
                    rawText = "",
                    confidence = 0.1f,
                    detectedCard = detectedCard
                )
                
                synchronized(recognizedCards) {
                    while (recognizedCards.size <= index) {
                        recognizedCards.add(RecognizedCard(0, null, "", 0f, null))
                    }
                    recognizedCards[index] = recognizedCard
                    
                    // Check if all cards are processed
                    val processedCount = recognizedCards.count { it.detectedCard != null }
                    if (processedCount == totalCards) {
                        Log.d(TAG, "Hybrid recognition completed with some complete failures")
                        processHybridResults(recognizedCards, callback)
                    }
                }
            }
        })
    }
    
    /**
     * Combines recognized rank text with detected suit to create a Card.
     */
    private fun combineRankAndSuit(rankText: String, detectedSuit: com.example.videopokeradviser.model.Suit?, cardBitmap: Bitmap): Card? {
        // Parse the rank from Tesseract text
        val rank = parseRankFromText(rankText)
        if (rank == null) {
            Log.w(TAG, "Failed to parse rank from: '$rankText'")
            return null
        }
        
        val suit = detectedSuit ?: run {
            Log.w(TAG, "No suit detected, attempting fallback suit detection")
            // Try to determine from red/black color as fallback
            val isRed = isRedCard(cardBitmap)
            suitDetector.getDefaultSuit(isRed)
        }
        
        val card = Card(rank, suit)
        Log.d(TAG, "Combined card: $card (rank from text: '$rankText', suit from color: $suit)")
        return card
    }
    
    /**
     * Parses rank from Tesseract recognition text.
     */
    private fun parseRankFromText(text: String): Rank? {
        val cleanText = text.trim().uppercase().replace(Regex("[^AKQJ23456789]"), "")
        
        return when (cleanText) {
            "A", "ACE" -> Rank.ACE
            "K", "KING" -> Rank.KING
            "Q", "QUEEN" -> Rank.QUEEN
            "J", "JACK" -> Rank.JACK
            "10", "T" -> Rank.TEN
            "9" -> Rank.NINE
            "8" -> Rank.EIGHT
            "7" -> Rank.SEVEN
            "6" -> Rank.SIX
            "5" -> Rank.FIVE
            "4" -> Rank.FOUR
            "3" -> Rank.THREE
            "2" -> Rank.TWO
            else -> {
                Log.w(TAG, "Unrecognized rank text: '$cleanText'")
                null
            }
        }
    }
    
    /**
     * Simple red/black color detection for fallback suit determination.
     */
    private fun isRedCard(bitmap: Bitmap): Boolean {
        // Sample pixels in the suit area and check for red vs black
        var redPixels = 0
        var totalPixels = 0
        
        val startX = bitmap.width / 4
        val endX = bitmap.width / 2
        val startY = bitmap.height / 4
        val endY = bitmap.height / 2
        
        for (y in startY until endY step 3) {
            for (x in startX until endX step 3) {
                if (x < bitmap.width && y < bitmap.height) {
                    val pixel = bitmap.getPixel(x, y)
                    val red = android.graphics.Color.red(pixel)
                    val green = android.graphics.Color.green(pixel)
                    val blue = android.graphics.Color.blue(pixel)
                    
                    // Skip very light pixels (background)
                    if (red > 200 && green > 200 && blue > 200) continue
                    
                    totalPixels++
                    if (red > green + blue) {
                        redPixels++
                    }
                }
            }
        }
        
        val redRatio = if (totalPixels > 0) redPixels.toFloat() / totalPixels else 0f
        return redRatio > 0.3f
    }
    
    /**
     * Calculates confidence for hybrid recognition results.
     */
    private fun calculateHybridConfidence(rankText: String, suit: com.example.videopokeradviser.model.Suit?, card: Card?): Float {
        var confidence = 0.0f
        
        // Base confidence from successful card creation
        confidence += if (card != null) 0.7f else 0.0f
        
        // Rank text quality
        if (rankText.isNotEmpty()) {
            val cleanRank = rankText.trim().uppercase().replace(Regex("[^AKQJ23456789]"), "")
            confidence += when (cleanRank.length) {
                1 -> 0.2f // Single character rank
                2 -> if (cleanRank == "10") 0.2f else 0.1f // "10" or other 2-char
                else -> 0.05f
            }
        }
        
        // Suit detection confidence
        confidence += if (suit != null) 0.1f else 0.0f
        
        return confidence.coerceIn(0.0f, 1.0f)
    }
    
    /**
     * Processes results from hybrid recognition.
     */
    private fun processHybridResults(recognizedCards: List<RecognizedCard>, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "=== PROCESSING HYBRID RECOGNITION RESULTS ===")
            
            val successCount = recognizedCards.count { it.card != null }
            val partialFailures = mutableListOf<String>()
            
            recognizedCards.forEachIndexed { index, recognizedCard ->
                if (recognizedCard.card != null) {
                    Log.d(TAG, "Card $index: ✅ SUCCESS - ${recognizedCard.card} (confidence: ${String.format("%.2f", recognizedCard.confidence)})")
                } else {
                    partialFailures.add("Position $index: Failed to recognize card")
                    Log.w(TAG, "Card $index: ❌ FAILED - (confidence: ${String.format("%.2f", recognizedCard.confidence)})")
                }
            }
            
            Log.d(TAG, "Hybrid success rate: $successCount/$EXPECTED_CARD_COUNT (${String.format("%.1f", (successCount.toFloat() / EXPECTED_CARD_COUNT) * 100)}%)")
            
            when {
                successCount == EXPECTED_CARD_COUNT -> {
                    Log.d(TAG, "🎉 HYBRID SUCCESS: All $successCount cards recognized!")
                    callback.onSuccess(recognizedCards)
                }
                successCount >= 3 -> {
                    val errorMessage = "Hybrid recognition: $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Failed: ${partialFailures.joinToString("; ")}"
                    Log.w(TAG, "⚠️ HYBRID PARTIAL SUCCESS: $errorMessage")
                    callback.onPartialSuccess(recognizedCards, errorMessage)
                }
                else -> {
                    Log.w(TAG, "Hybrid recognition got only $successCount/$EXPECTED_CARD_COUNT cards, falling back to ML Kit")
                    fallbackToMLKit(recognizedCards.map { it.detectedCard!! }, callback)
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing hybrid results", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Falls back to enhanced ML Kit voting system if hybrid approach fails.
     */
    private fun fallbackToMLKit(detectedCards: List<DetectedCard>, callback: RecognitionCallback) {
        Log.d(TAG, "Falling back to enhanced ML Kit voting system...")
        
        val preprocessedBitmaps = detectedCards.map { it.preprocessedBitmap }
        enhancedTextRecognizer.recognizeMultipleCardsWithVoting(preprocessedBitmaps, 
            object : EnhancedTextRecognizer.MultipleVotingCallback {
                override fun onAllComplete(votingResults: List<EnhancedTextRecognizer.VotingResult>) {
                    Log.d(TAG, "Enhanced ML Kit voting fallback recognition completed")
                    processEnhancedRecognitionResults(detectedCards, votingResults, callback)
                }
            })
    }
    
    /**
     * Process results from enhanced ML Kit voting system
     */
    private fun processEnhancedRecognitionResults(
        detectedCards: List<DetectedCard>,
        votingResults: List<EnhancedTextRecognizer.VotingResult>,
        callback: RecognitionCallback
    ) {
        try {
            Log.d(TAG, "=== PROCESSING ENHANCED VOTING RESULTS ===")
            Log.d(TAG, "Detected cards: ${detectedCards.size}, Voting results: ${votingResults.size}")
            
            // Log all voting results first
            votingResults.forEachIndexed { index, result ->
                Log.d(TAG, "Voting Result[$index]: '${result.recognizedText}' " +
                        "(${result.agreementCount}/${result.totalEngines} agreed, conf: ${result.confidence})")
                result.individualResults.forEach { individualResult ->
                    Log.d(TAG, "  ${individualResult.engine}: '${individualResult.text}' (conf: ${individualResult.confidence})")
                }
            }
            
            val recognizedCards = mutableListOf<RecognizedCard>()
            var successCount = 0
            var partialFailures = mutableListOf<String>()
            
            // Process each detected card with its voting result
            for (i in detectedCards.indices) {
                val detectedCard = detectedCards[i]
                val votingResult = if (i < votingResults.size) votingResults[i] else 
                    EnhancedTextRecognizer.VotingResult("", 0f, 0, 3, emptyList())
                
                Log.d(TAG, "=== PROCESSING CARD ${detectedCard.position} ===")
                Log.d(TAG, "Voting result: '${votingResult.recognizedText}' (agreement: ${votingResult.agreementCount}/${votingResult.totalEngines})")
                
                // Parse voting result to card with suit detection
                val parsedCard = if (votingResult.recognizedText.isNotEmpty()) {
                    Log.d(TAG, "Attempting to parse voting result: '${votingResult.recognizedText}'")
                    // First try to parse just the rank, then use color detection for suit
                    val rank = parseRankFromText(votingResult.recognizedText)
                    if (rank != null) {
                        val detectedSuit = suitDetector.detectSuit(detectedCard.bitmap)
                        val finalSuit = detectedSuit ?: suitDetector.getDefaultSuit(isRedCard(detectedCard.bitmap))
                        val card = Card(rank, finalSuit)
                        Log.d(TAG, "Parse SUCCESS: $card (rank from voting, suit from color)")
                        card
                    } else {
                        // Fallback to full card parsing
                        val card = CardParser.parseCard(votingResult.recognizedText)
                        if (card != null) {
                            Log.d(TAG, "Parse SUCCESS via CardParser: $card")
                        } else {
                            Log.w(TAG, "Parse FAILED: Unable to parse '${votingResult.recognizedText}'")
                        }
                        card
                    }
                } else {
                    Log.w(TAG, "Parse FAILED: Empty voting result")
                    null
                }
                
                // Calculate confidence based on voting consensus and parsing success
                val confidence = calculateEnhancedConfidence(votingResult, parsedCard)
                
                val recognizedCard = RecognizedCard(
                    position = detectedCard.position,
                    card = parsedCard,
                    rawText = votingResult.recognizedText,
                    confidence = confidence,
                    detectedCard = detectedCard
                )
                
                recognizedCards.add(recognizedCard)
                
                if (parsedCard != null) {
                    successCount++
                    Log.d(TAG, "Card ${detectedCard.position}: ✅ SUCCESS - ${parsedCard} (confidence: ${String.format("%.2f", confidence)})")
                } else {
                    partialFailures.add("Position ${detectedCard.position}: Failed to parse '${votingResult.recognizedText}' (${votingResult.agreementCount} engines agreed)")
                    Log.w(TAG, "Card ${detectedCard.position}: ❌ FAILED - '${votingResult.recognizedText}' (confidence: ${String.format("%.2f", confidence)})")
                }
            }
            
            // Handle results based on success rate
            Log.d(TAG, "=== FINAL ENHANCED VOTING RESULTS ===")
            Log.d(TAG, "Success rate: $successCount/$EXPECTED_CARD_COUNT (${String.format("%.1f", (successCount.toFloat() / EXPECTED_CARD_COUNT) * 100)}%)")
            
            when {
                successCount == EXPECTED_CARD_COUNT -> {
                    Log.d(TAG, "🎉 ENHANCED VOTING SUCCESS: All $successCount cards recognized!")
                    recognizedCards.forEach { card ->
                        Log.d(TAG, "  Card ${card.position}: ${card.card} (${String.format("%.2f", card.confidence)})")
                    }
                    callback.onSuccess(recognizedCards)
                }
                successCount > 0 -> {
                    val errorMessage = "Enhanced voting: $successCount of $EXPECTED_CARD_COUNT cards. " +
                            "Failed: ${partialFailures.joinToString("; ")}"
                    Log.w(TAG, "⚠️ ENHANCED VOTING PARTIAL SUCCESS: $errorMessage")
                    callback.onPartialSuccess(recognizedCards, errorMessage)
                }
                else -> {
                    // Last resort: try legacy ML Kit
                    Log.w(TAG, "Enhanced voting failed completely, trying legacy ML Kit as final fallback")
                    fallbackToLegacyMLKit(detectedCards, callback)
                }
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error processing enhanced recognition results", e)
            // Try legacy ML Kit as final fallback
            fallbackToLegacyMLKit(detectedCards, callback)
        }
    }
    
    /**
     * Calculate confidence for enhanced voting results
     */
    private fun calculateEnhancedConfidence(votingResult: EnhancedTextRecognizer.VotingResult, parsedCard: Card?): Float {
        var confidence = 0.0f
        
        // Base confidence from parsing success
        confidence += if (parsedCard != null) 0.5f else 0.0f
        
        // Voting consensus bonus
        val consensusRatio = votingResult.agreementCount.toFloat() / votingResult.totalEngines
        confidence += consensusRatio * 0.3f
        
        // ML Kit confidence factor
        confidence += votingResult.confidence * 0.2f
        
        // Text quality factor
        if (votingResult.recognizedText.isNotEmpty()) {
            val hasValidChars = votingResult.recognizedText.any { it in "AKQJ23456789T" }
            if (hasValidChars) confidence += 0.1f
        }
        
        return confidence.coerceIn(0.0f, 1.0f)
    }
    
    /**
     * Final fallback to legacy ML Kit if enhanced voting completely fails
     */
    private fun fallbackToLegacyMLKit(detectedCards: List<DetectedCard>, callback: RecognitionCallback) {
        Log.d(TAG, "Final fallback to legacy ML Kit text recognition...")
        
        val preprocessedBitmaps = detectedCards.map { it.preprocessedBitmap }
        textRecognizer.recognizeMultipleCards(preprocessedBitmaps, object : TextRecognizer.MultipleCardCallback {
            override fun onAllComplete(recognizedTexts: List<String>) {
                Log.d(TAG, "Legacy ML Kit fallback recognition completed")
                processRecognitionResults(detectedCards, recognizedTexts, callback)
            }
        })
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
        enhancedTextRecognizer.cleanup()
        tesseractRecognizer.cleanup()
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