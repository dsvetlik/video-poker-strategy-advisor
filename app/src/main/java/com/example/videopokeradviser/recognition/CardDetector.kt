package com.example.videopokeradviser.recognition

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import kotlin.math.abs

data class DetectedCard(
    val boundingRect: Rect,
    val bitmap: Bitmap,
    val preprocessedBitmap: Bitmap,
    val position: Int // 0-4 for left to right ordering
)

class CardDetector {
    
    private val imagePreprocessor = ImagePreprocessor()
    
    companion object {
        // Card aspect ratio (width:height) - playing cards are typically 2.5:3.5
        private const val IDEAL_CARD_ASPECT_RATIO = 2.5f / 3.5f
        private const val ASPECT_RATIO_TOLERANCE = 0.4f
        
        // Minimum card size relative to image (to filter out small rectangles)
        private const val MIN_CARD_AREA_RATIO = 0.02f
        
        // Maximum card size relative to image (to filter out huge rectangles)
        private const val MAX_CARD_AREA_RATIO = 0.4f
        
        // Expected number of cards
        private const val EXPECTED_CARD_COUNT = 5
        
        // Edge detection threshold
        private const val EDGE_THRESHOLD = 50
    }
    
    fun detectCards(inputBitmap: Bitmap): List<DetectedCard> {
        try {
            // For now, implement a simple grid-based approach
            // This will be improved later with more sophisticated edge detection
            return detectCardsSimpleGrid(inputBitmap)
            
        } catch (e: Exception) {
            e.printStackTrace()
            return emptyList()
        }
    }
    
    private fun detectCardsSimpleGrid(inputBitmap: Bitmap): List<DetectedCard> {
        val detectedCards = mutableListOf<DetectedCard>()
        
        // Simple grid approach: divide image into 5 vertical sections
        // This assumes cards are laid out horizontally across the image
        val cardWidth = inputBitmap.width / 5
        val cardHeight = (cardWidth * (3.5f / 2.5f)).toInt() // Standard card aspect ratio
        
        // Center the cards vertically
        val startY = (inputBitmap.height - cardHeight) / 2
        
        for (i in 0 until EXPECTED_CARD_COUNT) {
            try {
                val startX = i * cardWidth
                
                // Add some padding to avoid edge issues
                val padding = cardWidth * 0.1f
                val adjustedX = (startX + padding).toInt()
                val adjustedY = maxOf(0, startY)
                val adjustedWidth = (cardWidth - 2 * padding).toInt()
                val adjustedHeight = minOf(cardHeight, inputBitmap.height - adjustedY)
                
                // Ensure we don't go outside bitmap bounds
                if (adjustedX + adjustedWidth <= inputBitmap.width && 
                    adjustedY + adjustedHeight <= inputBitmap.height &&
                    adjustedWidth > 0 && adjustedHeight > 0) {
                    
                    val cardBitmap = Bitmap.createBitmap(
                        inputBitmap,
                        adjustedX,
                        adjustedY,
                        adjustedWidth,
                        adjustedHeight
                    )
                    
                    // Apply preprocessing to improve text recognition
                    val preprocessedBitmap = imagePreprocessor.preprocessCardImageAuto(cardBitmap)
                    
                    val rect = Rect(adjustedX, adjustedY, adjustedX + adjustedWidth, adjustedY + adjustedHeight)
                    detectedCards.add(DetectedCard(rect, cardBitmap, preprocessedBitmap, i))
                }
                
            } catch (e: Exception) {
                e.printStackTrace()
                // Skip this card if extraction fails
            }
        }
        
        return detectedCards
    }
    
    // TODO: Implement more sophisticated edge detection using Android Canvas and Paint
    // This can be improved later with proper edge detection algorithms
    private fun detectEdges(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        val edgePixels = IntArray(width * height)
        
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val idx = y * width + x
                
                // Simple edge detection using gradient
                val left = Color.red(pixels[idx - 1])
                val right = Color.red(pixels[idx + 1])
                val top = Color.red(pixels[(y - 1) * width + x])
                val bottom = Color.red(pixels[(y + 1) * width + x])
                
                val gradX = abs(right - left)
                val gradY = abs(bottom - top)
                val magnitude = gradX + gradY
                
                edgePixels[idx] = if (magnitude > EDGE_THRESHOLD) {
                    Color.WHITE
                } else {
                    Color.BLACK
                }
            }
        }
        
        val edgeBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        edgeBitmap.setPixels(edgePixels, 0, width, 0, 0, width, height)
        return edgeBitmap
    }
}