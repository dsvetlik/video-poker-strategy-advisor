package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import java.util.*

/**
 * OpenCV-based card detector that uses contour detection to find cards dynamically.
 * This approach works with any video poker machine layout without hardcoded positions.
 */
class OpenCVCardDetector {
    
    companion object {
        private const val TAG = "OpenCVCardDetector"
        
        // Initialize OpenCV when class is loaded
        init {
            if (!OpenCVLoader.initDebug()) {
                Log.e(TAG, "Unable to load OpenCV!")
            } else {
                Log.d(TAG, "OpenCV loaded successfully")
            }
        }
        
        // Card detection parameters
        private const val MIN_CARD_AREA = 10000.0 // Minimum area for a card
        private const val MAX_CARD_AREA = 500000.0 // Maximum area for a card
        private const val CARD_ASPECT_RATIO = 0.71f // Standard playing card ratio (2.5:3.5)
        private const val ASPECT_RATIO_TOLERANCE = 0.2f
    }
    
    /**
     * Detects playing cards in the image using OpenCV contour detection.
     * This method finds white rectangular regions that match card characteristics.
     */
    fun detectCards(inputBitmap: Bitmap): List<DetectedCard> {
        try {
            Log.d(TAG, "=== OPENCV CARD DETECTION START ===")
            Log.d(TAG, "Input bitmap: ${inputBitmap.width}x${inputBitmap.height}")
            
            // Convert Bitmap to OpenCV Mat
            val originalMat = Mat()
            Utils.bitmapToMat(inputBitmap, originalMat)
            
            // Convert to grayscale
            val grayMat = Mat()
            Imgproc.cvtColor(originalMat, grayMat, Imgproc.COLOR_RGBA2GRAY)
            
            // Apply Gaussian blur to reduce noise (matches Python script)
            val blurredMat = Mat()
            Imgproc.GaussianBlur(grayMat, blurredMat, Size(5.0, 5.0), 0.0)
            
            // Apply adaptive threshold using Otsu method (matches Python script)
            val thresholdMat = Mat()
            Imgproc.threshold(blurredMat, thresholdMat, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
            
            // Apply morphological operations to clean up
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
            Imgproc.morphologyEx(thresholdMat, thresholdMat, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.morphologyEx(thresholdMat, thresholdMat, Imgproc.MORPH_OPEN, kernel)
            
            // Find contours
            val contours = ArrayList<MatOfPoint>()
            val hierarchy = Mat()
            Imgproc.findContours(
                thresholdMat,
                contours,
                hierarchy,
                Imgproc.RETR_EXTERNAL,
                Imgproc.CHAIN_APPROX_SIMPLE
            )
            
            Log.d(TAG, "Found ${contours.size} contours")
            
            // Filter contours to find cards
            val cardContours = filterCardContours(contours)
            Log.d(TAG, "Filtered to ${cardContours.size} card contours")
            
            // Sort cards left to right
            val sortedContours = cardContours.sortedBy { Imgproc.boundingRect(it).x }
            
            // Convert to DetectedCard objects
            val detectedCards = mutableListOf<DetectedCard>()
            sortedContours.forEachIndexed { index, contour ->
                val rect = Imgproc.boundingRect(contour)
                
                // Extract card region from original image
                val cardMat = Mat(originalMat, rect)
                val cardBitmap = Bitmap.createBitmap(rect.width, rect.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(cardMat, cardBitmap)
                
                // Create Android Rect
                val androidRect = Rect(rect.x, rect.y, rect.x + rect.width, rect.y + rect.height)
                
                Log.d(TAG, "Card $index: ${androidRect}")
                
                detectedCards.add(
                    DetectedCard(
                        boundingRect = androidRect,
                        bitmap = cardBitmap,
                        preprocessedBitmap = cardBitmap, // No preprocessing for now
                        position = index
                    )
                )
                
                // Clean up
                cardMat.release()
            }
            
            // Clean up OpenCV resources
            originalMat.release()
            grayMat.release()
            thresholdMat.release()
            kernel.release()
            hierarchy.release()
            
            Log.d(TAG, "=== OPENCV DETECTION COMPLETE: Found ${detectedCards.size} cards ===")
            return detectedCards
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in OpenCV card detection", e)
            return emptyList()
        }
    }
    
    /**
     * Filters contours to find only those that match card characteristics.
     */
    private fun filterCardContours(contours: List<MatOfPoint>): List<MatOfPoint> {
        val cardContours = mutableListOf<MatOfPoint>()
        
        for (contour in contours) {
            val rect = Imgproc.boundingRect(contour)
            val area = rect.width * rect.height.toDouble()
            val aspectRatio = rect.width.toFloat() / rect.height
            
            Log.v(TAG, "Contour: area=$area, aspect=$aspectRatio, rect=$rect")
            
            // Check if contour matches card characteristics
            if (area in MIN_CARD_AREA..MAX_CARD_AREA) {
                if (Math.abs(aspectRatio - CARD_ASPECT_RATIO) < ASPECT_RATIO_TOLERANCE) {
                    Log.d(TAG, "Found card contour: ${rect}")
                    cardContours.add(contour)
                }
            }
        }
        
        // If we found exactly 5 cards, great!
        if (cardContours.size == 5) {
            return cardContours
        }
        
        // If we found more than 5, take the 5 largest
        if (cardContours.size > 5) {
            Log.w(TAG, "Found ${cardContours.size} cards, taking 5 largest")
            return cardContours
                .sortedByDescending { Imgproc.contourArea(it) }
                .take(5)
        }
        
        // If we found fewer than 5, relax criteria and try again
        if (cardContours.size < 5) {
            Log.w(TAG, "Only found ${cardContours.size} cards, relaxing criteria")
            return findCardsWithRelaxedCriteria(contours)
        }
        
        return cardContours
    }
    
    /**
     * Tries to find cards with more relaxed criteria if initial detection fails.
     */
    private fun findCardsWithRelaxedCriteria(contours: List<MatOfPoint>): List<MatOfPoint> {
        // Sort by area and take top candidates
        val candidates = contours
            .filter { 
                val area = Imgproc.contourArea(it)
                area > 5000 // Very relaxed minimum
            }
            .sortedByDescending { Imgproc.contourArea(it) }
            .take(10) // Take top 10 candidates
        
        // Try to find 5 cards with similar sizes
        if (candidates.size >= 5) {
            // Group by similar area
            val grouped = candidates.groupBy { 
                val area = Imgproc.contourArea(it)
                (area / 10000).toInt() // Group by 10k area bins
            }
            
            // Find the group with 5 or more cards
            val bestGroup = grouped.values
                .filter { it.size >= 5 }
                .maxByOrNull { it.size }
            
            if (bestGroup != null) {
                return bestGroup.take(5)
            }
        }
        
        // Last resort: just take what we have
        return candidates.take(5)
    }
}