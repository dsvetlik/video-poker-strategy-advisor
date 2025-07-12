package com.example.videopokeradviser.recognition

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageSegMode
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Tesseract-based text recognizer optimized for playing card text recognition.
 * Provides superior accuracy for digital card fonts and constrained character sets.
 */
class TesseractRecognizer(private val context: Context) {
    
    companion object {
        private const val TAG = "TesseractRecognizer"
        private const val TESSDATA_PATH = "tessdata"
        private const val LANGUAGE = "eng"
        
        // Playing card specific character whitelist
        private const val CARD_WHITELIST = "AKQJ23456789"
        
        // Tesseract Page Segmentation Modes
        private const val PSM_SINGLE_CHAR = 10
        private const val PSM_SINGLE_WORD = 8
        private const val PSM_SINGLE_BLOCK = 6
        
        // Confidence thresholds - made more aggressive for enhanced voting fallback
        private const val HIGH_CONFIDENCE_THRESHOLD = 90f // Raised to 90 - only truly confident results
        private const val MEDIUM_CONFIDENCE_THRESHOLD = 60f // New threshold for medium confidence
        private const val MIN_CONFIDENCE_THRESHOLD = 20f // Keep minimum threshold
    }
    
    private var tessBaseAPI: TessBaseAPI? = null
    private var isInitialized = false
    
    /**
     * Interface for handling text recognition results - matches TextRecognizer interface
     */
    interface RecognitionCallback {
        fun onSuccess(recognizedText: String)
        fun onFailure(exception: Exception)
    }
    
    /**
     * Interface for handling multiple card recognition results - matches TextRecognizer interface
     */
    interface MultipleCardCallback {
        fun onAllComplete(recognizedTexts: List<String>)
    }
    
    /**
     * Initializes Tesseract with optimized settings for playing cards.
     * Must be called before any recognition operations.
     */
    fun initialize(): Boolean {
        if (isInitialized) {
            return true
        }
        
        try {
            Log.d(TAG, "Initializing Tesseract OCR...")
            
            // Copy tessdata to internal storage if needed
            val tessDataDir = File(context.filesDir, TESSDATA_PATH)
            if (!tessDataDir.exists()) {
                tessDataDir.mkdirs()
                copyTessDataFiles(tessDataDir)
            }
            
            // Initialize Tesseract
            tessBaseAPI = TessBaseAPI()
            val initSuccess = tessBaseAPI?.init(context.filesDir.absolutePath, LANGUAGE) ?: false
            
            if (initSuccess) {
                // Configure for playing card recognition
                configureForCards()
                isInitialized = true
                Log.d(TAG, "Tesseract initialized successfully")
                return true
            } else {
                Log.e(TAG, "Failed to initialize Tesseract")
                return false
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing Tesseract", e)
            return false
        }
    }
    
    /**
     * Configures Tesseract with optimal settings for playing card text recognition.
     */
    private fun configureForCards() {
        tessBaseAPI?.apply {
            // Set character whitelist to only card characters
            setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, CARD_WHITELIST)
            
            // Set page segmentation mode for single words (card ranks)
            @Suppress("WrongConstant")
            pageSegMode = PSM_SINGLE_WORD
            
            // Additional optimizations
            setVariable("tessedit_char_unblacklist", CARD_WHITELIST)
            setVariable("classify_enable_learning", "0")
            setVariable("classify_enable_adaptive_matcher", "0")
            
            Log.d(TAG, "Configured Tesseract for card recognition:")
            Log.d(TAG, "  - Character whitelist: $CARD_WHITELIST")
            Log.d(TAG, "  - Page segmentation mode: $PSM_SINGLE_WORD")
        }
    }
    
    /**
     * Copies tessdata files from assets to internal storage.
     */
    private fun copyTessDataFiles(tessDataDir: File) {
        try {
            val assetManager = context.assets
            val files = assetManager.list(TESSDATA_PATH) ?: emptyArray()
            
            for (filename in files) {
                val inStream = assetManager.open("$TESSDATA_PATH/$filename")
                val outFile = File(tessDataDir, filename)
                val outStream = FileOutputStream(outFile)
                
                val buffer = ByteArray(1024)
                var read: Int
                while (inStream.read(buffer).also { read = it } != -1) {
                    outStream.write(buffer, 0, read)
                }
                
                inStream.close()
                outStream.close()
                
                Log.d(TAG, "Copied tessdata file: $filename")
            }
        } catch (e: IOException) {
            Log.e(TAG, "Error copying tessdata files", e)
            throw e
        }
    }
    
    /**
     * Recognizes text from a bitmap image using Tesseract OCR.
     * Optimized for playing card rank recognition.
     */
    fun recognizeText(bitmap: Bitmap, callback: RecognitionCallback) {
        if (!isInitialized) {
            if (!initialize()) {
                callback.onFailure(Exception("Tesseract not initialized"))
                return
            }
        }
        
        try {
            Log.d(TAG, "Starting Tesseract recognition on ${bitmap.width}x${bitmap.height} image")
            
            // Try multiple strategies for optimal recognition
            recognizeWithMultipleStrategies(bitmap, callback)
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in Tesseract recognition", e)
            callback.onFailure(e)
        }
    }
    
    /**
     * Attempts recognition with multiple strategies for best results.
     */
    private fun recognizeWithMultipleStrategies(bitmap: Bitmap, callback: RecognitionCallback) {
        Log.d(TAG, "Starting multi-strategy recognition on ${bitmap.width}x${bitmap.height} image")
        
        // Strategy 1: Focus on rank region only (top-left corner)
        val rankRegion = extractRankRegion(bitmap)
        val result1 = recognizeWithPSM(rankRegion, PSM_SINGLE_WORD)
        rankRegion.recycle()
        if (result1.isNotEmpty() && isValidCardRank(result1)) {
            Log.d(TAG, "SUCCESS with rank region extraction: '$result1'")
            callback.onSuccess(result1)
            return
        }
        
        // Strategy 2: Enhanced preprocessing on rank region
        val rankRegion2 = extractRankRegion(bitmap)
        val enhancedRank = enhanceForTesseract(rankRegion2)
        rankRegion2.recycle()
        val result2 = recognizeWithPSM(enhancedRank, PSM_SINGLE_WORD)
        enhancedRank.recycle()
        if (result2.isNotEmpty() && isValidCardRank(result2)) {
            Log.d(TAG, "SUCCESS with enhanced rank region: '$result2'")
            callback.onSuccess(result2)
            return
        }
        
        // Strategy 3: Large scaled rank region
        val rankRegion3 = extractRankRegion(bitmap)
        val largeRank = Bitmap.createScaledBitmap(rankRegion3, rankRegion3.width * 6, rankRegion3.height * 6, true)
        rankRegion3.recycle()
        val result3 = recognizeWithPSM(largeRank, PSM_SINGLE_WORD)
        largeRank.recycle()
        if (result3.isNotEmpty() && isValidCardRank(result3)) {
            Log.d(TAG, "SUCCESS with large rank region: '$result3'")
            callback.onSuccess(result3)
            return
        }
        
        // Strategy 4: Single character mode on enhanced rank region
        val rankRegion4 = extractRankRegion(bitmap)
        val enhancedRank2 = enhanceForTesseract(rankRegion4)
        rankRegion4.recycle()
        val result4 = recognizeWithPSM(enhancedRank2, PSM_SINGLE_CHAR)
        enhancedRank2.recycle()
        if (result4.isNotEmpty() && isValidCardRank(result4)) {
            Log.d(TAG, "SUCCESS with enhanced rank single char: '$result4'")
            callback.onSuccess(result4)
            return
        }
        
        // Strategy 5: Fallback to full card (original approach)
        Log.d(TAG, "Rank region strategies failed, trying full card")
        val enhancedBitmap = enhanceForTesseract(bitmap)
        val result5 = recognizeWithPSM(enhancedBitmap, PSM_SINGLE_WORD)
        enhancedBitmap.recycle()
        if (result5.isNotEmpty() && isValidCardRank(result5)) {
            Log.d(TAG, "SUCCESS with full card fallback: '$result5'")
            callback.onSuccess(result5)
            return
        }
        
        // Return best result even if not perfectly valid
        val allResults = listOf(result1, result2, result3, result4, result5)
        val bestResult = allResults
            .filter { it.isNotEmpty() }
            .maxByOrNull { if (isValidCardRank(it)) it.length + 10 else it.length } ?: ""
            
        Log.w(TAG, "All strategies completed. Results: $allResults, Best: '$bestResult'")
        callback.onSuccess(bestResult)
    }
    
    /**
     * Extracts just the rank region (top-left corner) from a card image.
     * This eliminates suit symbols that can confuse Tesseract.
     */
    private fun extractRankRegion(cardBitmap: Bitmap): Bitmap {
        // Extract roughly the top-left quarter where the rank appears
        val regionWidth = (cardBitmap.width * 0.35).toInt()  // 35% of card width
        val regionHeight = (cardBitmap.height * 0.4).toInt() // 40% of card height
        
        val x = (cardBitmap.width * 0.05).toInt()  // Start 5% from left edge
        val y = (cardBitmap.height * 0.05).toInt() // Start 5% from top edge
        
        Log.d(TAG, "Extracting rank region: ${regionWidth}x${regionHeight} from ${cardBitmap.width}x${cardBitmap.height}")
        
        return Bitmap.createBitmap(cardBitmap, x, y, regionWidth, regionHeight)
    }
    
    /**
     * Enhances bitmap specifically for Tesseract recognition with advanced preprocessing.
     */
    private fun enhanceForTesseract(bitmap: Bitmap): Bitmap {
        Log.d(TAG, "Enhancing ${bitmap.width}x${bitmap.height} bitmap for Tesseract")
        
        // Strategy 1: Binary thresholding with optimal threshold
        val enhanced = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        
        // First pass: Find optimal threshold using Otsu's method approximation
        val histogram = IntArray(256)
        var totalPixels = 0
        
        for (y in 0 until enhanced.height) {
            for (x in 0 until enhanced.width) {
                val pixel = enhanced.getPixel(x, y)
                val gray = ((Color.red(pixel) * 0.299 + Color.green(pixel) * 0.587 + Color.blue(pixel) * 0.114).toInt())
                histogram[gray]++
                totalPixels++
            }
        }
        
        // Find threshold that maximizes separation between text and background
        val threshold = findOptimalThreshold(histogram, totalPixels)
        Log.d(TAG, "Optimal threshold: $threshold")
        
        // Second pass: Apply binary threshold and morphological operations
        for (y in 0 until enhanced.height) {
            for (x in 0 until enhanced.width) {
                val pixel = enhanced.getPixel(x, y)
                val gray = ((Color.red(pixel) * 0.299 + Color.green(pixel) * 0.587 + Color.blue(pixel) * 0.114).toInt())
                
                // Binary threshold - make text pure black, background pure white
                val newGray = if (gray < threshold) 0 else 255
                val newPixel = Color.rgb(newGray, newGray, newGray)
                enhanced.setPixel(x, y, newPixel)
            }
        }
        
        // Morphological operations to clean up noise and strengthen text
        return applyMorphologicalOperations(enhanced)
    }
    
    /**
     * Finds optimal threshold using simplified Otsu's method.
     */
    private fun findOptimalThreshold(histogram: IntArray, totalPixels: Int): Int {
        var bestThreshold = 128
        var bestVariance = 0.0
        
        for (t in 1 until 255) {
            var sumB = 0.0
            var wB = 0
            var wF = 0
            
            // Calculate background and foreground weights and means
            for (i in 0 until t) {
                wB += histogram[i]
                sumB += i * histogram[i]
            }
            
            wF = totalPixels - wB
            if (wB == 0 || wF == 0) continue
            
            val mB = sumB / wB
            val mF = (histogram.indices.sumOf { it * histogram[it] } - sumB) / wF
            
            // Between-class variance
            val variance = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            
            if (variance > bestVariance) {
                bestVariance = variance
                bestThreshold = t
            }
        }
        
        return bestThreshold
    }
    
    /**
     * Applies morphological operations to clean up the binary image.
     */
    private fun applyMorphologicalOperations(bitmap: Bitmap): Bitmap {
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        
        // Apply erosion followed by dilation (morphological opening)
        // This removes small noise while preserving text structure
        val kernel = arrayOf(
            intArrayOf(0, 1, 0),
            intArrayOf(1, 1, 1),
            intArrayOf(0, 1, 0)
        )
        
        val temp = erode(result, kernel)
        val final = dilate(temp, kernel)
        
        temp.recycle()
        return final
    }
    
    /**
     * Erosion morphological operation.
     */
    private fun erode(bitmap: Bitmap, kernel: Array<IntArray>): Bitmap {
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val kHeight = kernel.size
        val kWidth = kernel[0].size
        val kCenterY = kHeight / 2
        val kCenterX = kWidth / 2
        
        for (y in kCenterY until bitmap.height - kCenterY) {
            for (x in kCenterX until bitmap.width - kCenterX) {
                var minVal = 255
                
                for (ky in 0 until kHeight) {
                    for (kx in 0 until kWidth) {
                        if (kernel[ky][kx] == 1) {
                            val pixel = bitmap.getPixel(x + kx - kCenterX, y + ky - kCenterY)
                            val gray = Color.red(pixel) // Already grayscale
                            minVal = minOf(minVal, gray)
                        }
                    }
                }
                
                result.setPixel(x, y, Color.rgb(minVal, minVal, minVal))
            }
        }
        
        return result
    }
    
    /**
     * Dilation morphological operation.
     */
    private fun dilate(bitmap: Bitmap, kernel: Array<IntArray>): Bitmap {
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val kHeight = kernel.size
        val kWidth = kernel[0].size
        val kCenterY = kHeight / 2
        val kCenterX = kWidth / 2
        
        for (y in kCenterY until bitmap.height - kCenterY) {
            for (x in kCenterX until bitmap.width - kCenterX) {
                var maxVal = 0
                
                for (ky in 0 until kHeight) {
                    for (kx in 0 until kWidth) {
                        if (kernel[ky][kx] == 1) {
                            val pixel = bitmap.getPixel(x + kx - kCenterX, y + ky - kCenterY)
                            val gray = Color.red(pixel) // Already grayscale
                            maxVal = maxOf(maxVal, gray)
                        }
                    }
                }
                
                result.setPixel(x, y, Color.rgb(maxVal, maxVal, maxVal))
            }
        }
        
        return result
    }
    
    /**
     * Performs recognition with a specific page segmentation mode.
     */
    private fun recognizeWithPSM(bitmap: Bitmap, psmMode: Int): String {
        return try {
            tessBaseAPI?.let { api ->
                Log.d(TAG, "Setting PSM mode to $psmMode for ${bitmap.width}x${bitmap.height} bitmap")
                @Suppress("WrongConstant")
                api.pageSegMode = psmMode
                api.setImage(bitmap)
                
                val rawResult = api.utF8Text ?: ""
                val confidence = api.meanConfidence()
                val cleanResult = rawResult.trim().replace(Regex("[^$CARD_WHITELIST]"), "").uppercase()
                
                Log.d(TAG, "PSM $psmMode - Raw: '$rawResult', Clean: '$cleanResult', Confidence: $confidence")
                
                // Apply confidence filtering
                if (confidence < MIN_CONFIDENCE_THRESHOLD) {
                    Log.w(TAG, "PSM $psmMode - Confidence too low ($confidence < $MIN_CONFIDENCE_THRESHOLD), rejecting result")
                    return ""
                }
                
                // Log confidence level
                when {
                    confidence >= HIGH_CONFIDENCE_THRESHOLD -> Log.d(TAG, "PSM $psmMode - HIGH confidence result: '$cleanResult'")
                    confidence >= MEDIUM_CONFIDENCE_THRESHOLD -> Log.d(TAG, "PSM $psmMode - MEDIUM confidence result: '$cleanResult'")
                    confidence >= MIN_CONFIDENCE_THRESHOLD -> Log.d(TAG, "PSM $psmMode - LOW confidence result: '$cleanResult'")
                }
                
                // Save debug info for problematic images
                if (cleanResult.isEmpty() && rawResult.isNotEmpty()) {
                    Log.w(TAG, "PSM $psmMode - Text was filtered out. Raw: '$rawResult', Filtered: '$cleanResult'")
                }
                
                cleanResult
            } ?: ""
        } catch (e: Exception) {
            Log.e(TAG, "Error with PSM $psmMode", e)
            ""
        }
    }
    
    /**
     * Validates if the recognized text is a valid card rank.
     */
    private fun isValidCardRank(text: String): Boolean {
        val cleanText = text.trim().uppercase()
        return cleanText.length <= 2 && cleanText.all { it in CARD_WHITELIST }
    }
    
    /**
     * Recognizes text from multiple card images.
     */
    fun recognizeMultipleCards(
        cardBitmaps: List<Bitmap>,
        callback: MultipleCardCallback
    ) {
        val results = mutableListOf<String?>()
        var processedCount = 0
        
        // Initialize results list with nulls
        repeat(cardBitmaps.size) { results.add(null) }
        
        cardBitmaps.forEachIndexed { index, bitmap ->
            recognizeText(bitmap, object : RecognitionCallback {
                override fun onSuccess(recognizedText: String) {
                    synchronized(results) {
                        results[index] = recognizedText
                        processedCount++
                        
                        if (processedCount == cardBitmaps.size) {
                            callback.onAllComplete(results.map { it ?: "" })
                        }
                    }
                }
                
                override fun onFailure(exception: Exception) {
                    synchronized(results) {
                        results[index] = "" // Empty string for failed recognition
                        processedCount++
                        
                        if (processedCount == cardBitmaps.size) {
                            callback.onAllComplete(results.map { it ?: "" })
                        }
                    }
                }
            })
        }
    }
    
    /**
     * Cleans up Tesseract resources.
     */
    fun cleanup() {
        tessBaseAPI?.recycle()
        tessBaseAPI = null
        isInitialized = false
        Log.d(TAG, "Tesseract resources cleaned up")
    }
}