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
    
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    
    /**
     * Interface for handling text recognition results
     */
    interface RecognitionCallback {
        fun onSuccess(recognizedText: String)
        fun onFailure(exception: Exception)
    }
    
    /**
     * Recognizes text from a bitmap image using ML Kit
     * @param bitmap The image containing text to recognize
     * @param callback Callback to handle recognition results
     */
    fun recognizeText(bitmap: Bitmap, callback: RecognitionCallback) {
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val recognizedText = visionText.text
                    Log.d(TAG, "Text recognition successful: '$recognizedText'")
                    callback.onSuccess(recognizedText)
                }
                .addOnFailureListener { exception ->
                    Log.e(TAG, "Text recognition failed", exception)
                    callback.onFailure(exception)
                }
        } catch (e: Exception) {
            Log.e(TAG, "Error creating InputImage", e)
            callback.onFailure(e)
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