package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Handles ML Kit text recognition for card text detection.
 * Provides methods to recognize text from card images and handle recognition callbacks.
 */
class TextRecognizer {
    
    companion object {
        private const val TAG = "TextRecognizer"
    }
    
    // Use Latin script recognizer which may work better for playing cards
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.Builder().build())
    
    /**
     * Interface for handling text recognition results
     */
    interface RecognitionCallback {
        fun onSuccess(recognizedText: String)
        fun onFailure(exception: Exception)
    }
    
    /**
     * Recognizes text from a bitmap image using ML Kit with optimized strategy
     * Based on testing: original and lightly scaled images work better than heavy preprocessing
     * @param bitmap The image containing text to recognize
     * @param callback Callback to handle recognition results
     */
    fun recognizeText(bitmap: Bitmap, callback: RecognitionCallback) {
        Log.d(TAG, "Starting optimized recognition strategy")
        
        // Strategy 1: Try original image first (proven most successful)
        tryOriginalImage(bitmap) { result1 ->
            if (result1.isNotEmpty()) {
                Log.d(TAG, "SUCCESS with original image: '$result1'")
                callback.onSuccess(result1)
                return@tryOriginalImage
            }
            
            // Strategy 2: Try moderate scaling (3x) - also proven successful
            tryScaledOnlyImage(bitmap) { result2 ->
                if (result2.isNotEmpty()) {
                    Log.d(TAG, "SUCCESS with scaled image: '$result2'")
                    callback.onSuccess(result2)
                    return@tryScaledOnlyImage
                }
                
                // Strategy 3: Try advanced preprocessing as last resort
                val preprocessor = AdvancedImagePreprocessor()
                val variations = preprocessor.preprocessForMLKit(bitmap)
                
                Log.d(TAG, "Fallback to ${variations.size} preprocessing variations")
                tryRecognitionWithVariations(variations, 0, callback)
            }
        }
    }
    
    private fun tryRecognitionWithVariations(
        variations: List<Bitmap>, 
        currentIndex: Int, 
        callback: RecognitionCallback
    ) {
        if (currentIndex >= variations.size) {
            Log.w(TAG, "All preprocessing variations failed")
            callback.onSuccess("")
            return
        }
        
        val variation = variations[currentIndex]
        Log.d(TAG, "Trying variation $currentIndex: ${variation.width}x${variation.height}")
        
        recognizeTextDirect(variation, object : RecognitionCallback {
            override fun onSuccess(result: String) {
                if (result.isNotEmpty() && result.trim().length >= 1) {
                    Log.d(TAG, "SUCCESS with variation $currentIndex: '$result'")
                    // Clean up remaining variations
                    for (i in currentIndex + 1 until variations.size) {
                        variations[i].recycle()
                    }
                    callback.onSuccess(result)
                } else {
                    Log.d(TAG, "Variation $currentIndex failed, trying next...")
                    variation.recycle()
                    tryRecognitionWithVariations(variations, currentIndex + 1, callback)
                }
            }
            
            override fun onFailure(exception: Exception) {
                Log.d(TAG, "Variation $currentIndex failed with exception, trying next...")
                variation.recycle()
                tryRecognitionWithVariations(variations, currentIndex + 1, callback)
            }
        })
    }
    
    /**
     * Direct ML Kit recognition without preprocessing variations
     */
    private fun recognizeTextDirect(bitmap: Bitmap, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "Direct ML Kit recognition on ${bitmap.width}x${bitmap.height} image")
            
            // SAFE SCALING: Limit maximum dimensions to prevent OOM
            val maxDimension = 2000 // Safe maximum for mobile devices
            val currentMax = maxOf(bitmap.width, bitmap.height)
            
            val processedBitmap = if (currentMax > maxDimension) {
                // Scale down if too large
                val scaleFactor = maxDimension.toFloat() / currentMax
                Log.d(TAG, "Image too large, scaling down by ${scaleFactor}x")
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scaleFactor).toInt(),
                    (bitmap.height * scaleFactor).toInt(),
                    true
                )
            } else if (currentMax < 300) {
                // Scale up only if very small, with safety limits
                val scaleFactor = minOf(2.0f, 600.0f / currentMax) // Max 2x scaling
                Log.d(TAG, "Image small, scaling up by ${scaleFactor}x")
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scaleFactor).toInt(),
                    (bitmap.height * scaleFactor).toInt(),
                    true
                )
            } else {
                // Use original size
                Log.d(TAG, "Using original image size")
                bitmap
            }
            Log.d(TAG, "Processing image: ${processedBitmap.width}x${processedBitmap.height}")
            
            val image = InputImage.fromBitmap(processedBitmap, 0)
            
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val recognizedText = visionText.text
                    Log.d(TAG, "ML Kit result: '$recognizedText' (length: ${recognizedText.length})")
                    
                    // Log detailed text blocks for debugging
                    if (visionText.textBlocks.isEmpty()) {
                        Log.w(TAG, "ML Kit found NO text blocks in image")
                        // Try fallback with enhanced preprocessing
                        tryFallbackRecognition(bitmap, callback)
                    } else {
                        Log.d(TAG, "ML Kit found ${visionText.textBlocks.size} text blocks:")
                        visionText.textBlocks.forEachIndexed { index, block ->
                            Log.d(TAG, "  Block $index: '${block.text}'")
                            block.lines.forEach { line ->
                                Log.d(TAG, "    Line: '${line.text}'")
                                line.elements.forEach { element ->
                                    Log.d(TAG, "      Element: '${element.text}'")
                                }
                            }
                        }
                        
                        // If we have empty or very short text, also try fallback
                        // Clean up processed bitmap if we created a new one
                        if (processedBitmap != bitmap) {
                            processedBitmap.recycle()
                        }
                        callback.onSuccess(recognizedText)
                    }
                }
                .addOnFailureListener { exception ->
                    Log.e(TAG, "ML Kit text recognition failed", exception)
                    // Clean up processed bitmap before failure callback
                    if (processedBitmap != bitmap) {
                        processedBitmap.recycle()
                    }
                    callback.onFailure(exception)
                }
        } catch (e: Exception) {
            Log.e(TAG, "Error creating InputImage", e)
            callback.onFailure(e)
        }
    }
    
    private fun tryFallbackRecognition(originalBitmap: Bitmap, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "Attempting multiple fallback strategies...")
            
            // Strategy 1: Try the original image without ANY preprocessing
            Log.d(TAG, "Fallback 1: Trying original unprocessed image...")
            tryOriginalImage(originalBitmap) { result1 ->
                if (result1.isNotEmpty()) {
                    Log.d(TAG, "Fallback 1 SUCCESS: '$result1'")
                    callback.onSuccess(result1)
                    return@tryOriginalImage
                }
                
                // Strategy 2: Try with just scaling (no other processing)
                Log.d(TAG, "Fallback 2: Trying scaled-only image...")
                tryScaledOnlyImage(originalBitmap) { result2 ->
                    if (result2.isNotEmpty()) {
                        Log.d(TAG, "Fallback 2 SUCCESS: '$result2'")
                        callback.onSuccess(result2)
                        return@tryScaledOnlyImage
                    }
                    
                    // Strategy 3: Try aggressive processing (previous approach)
                    Log.d(TAG, "Fallback 3: Trying aggressive processing...")
                    tryAggressiveProcessing(originalBitmap, callback)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in fallback recognition", e)
            callback.onSuccess("")
        }
    }
    
    private fun tryOriginalImage(originalBitmap: Bitmap, callback: (String) -> Unit) {
        val fallbackImage = InputImage.fromBitmap(originalBitmap, 0)
        recognizer.process(fallbackImage)
            .addOnSuccessListener { visionText ->
                val text = visionText.text
                Log.d(TAG, "Original image result: '$text' (length: ${text.length})")
                callback(text)
            }
            .addOnFailureListener { exception ->
                Log.e(TAG, "Original image recognition failed", exception)
                callback("")
            }
    }
    
    private fun tryScaledOnlyImage(originalBitmap: Bitmap, callback: (String) -> Unit) {
        val scaleFactor = 3.0f
        val scaledBitmap = Bitmap.createScaledBitmap(
            originalBitmap,
            (originalBitmap.width * scaleFactor).toInt(),
            (originalBitmap.height * scaleFactor).toInt(),
            true
        )
        
        val fallbackImage = InputImage.fromBitmap(scaledBitmap, 0)
        recognizer.process(fallbackImage)
            .addOnSuccessListener { visionText ->
                val text = visionText.text
                Log.d(TAG, "Scaled-only result: '$text' (length: ${text.length})")
                scaledBitmap.recycle()
                callback(text)
            }
            .addOnFailureListener { exception ->
                Log.e(TAG, "Scaled-only recognition failed", exception)
                scaledBitmap.recycle()
                callback("")
            }
    }
    
    private fun tryAggressiveProcessing(originalBitmap: Bitmap, callback: RecognitionCallback) {
        try {
            // Create an enhanced version with more aggressive processing
            val imagePreprocessor = ImagePreprocessor()
            val enhancedBitmap = imagePreprocessor.enhanceContrast(originalBitmap, 2.5f, 0f)
            val sharpenedBitmap = imagePreprocessor.sharpenImage(enhancedBitmap)
            
            // Scale up even more for very small text
            val scaleFactor = 2.0f
            val scaledBitmap = Bitmap.createScaledBitmap(
                sharpenedBitmap,
                (sharpenedBitmap.width * scaleFactor).toInt(),
                (sharpenedBitmap.height * scaleFactor).toInt(),
                true
            )
            
            val fallbackImage = InputImage.fromBitmap(scaledBitmap, 0)
            
            recognizer.process(fallbackImage)
                .addOnSuccessListener { visionText ->
                    val fallbackText = visionText.text
                    Log.d(TAG, "Aggressive processing result: '$fallbackText' (length: ${fallbackText.length})")
                    
                    // Clean up bitmaps
                    enhancedBitmap.recycle()
                    sharpenedBitmap.recycle()
                    scaledBitmap.recycle()
                    
                    callback.onSuccess(fallbackText)
                }
                .addOnFailureListener { exception ->
                    Log.e(TAG, "Aggressive processing also failed", exception)
                    
                    // Clean up bitmaps
                    enhancedBitmap.recycle()
                    sharpenedBitmap.recycle()
                    scaledBitmap.recycle()
                    
                    callback.onSuccess("") // Return empty string rather than failing completely
                }
        } catch (e: Exception) {
            Log.e(TAG, "Error in aggressive processing", e)
            callback.onSuccess("")
        }
    }
    
    /**
     * Recognizes text from multiple card images
     * @param cardBitmaps List of card bitmaps to process
     * @param callback Callback that receives a list of recognized text for each card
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
                            callback.onAllComplete(results.filterNotNull())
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
     * Interface for handling multiple card recognition results
     */
    interface MultipleCardCallback {
        fun onAllComplete(recognizedTexts: List<String>)
    }
    
    /**
     * Cleans up the text recognizer resources
     */
    fun cleanup() {
        recognizer.close()
    }
}