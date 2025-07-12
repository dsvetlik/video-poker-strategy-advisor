package com.example.videopokeradviser.recognition

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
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
        private const val TAG = "CardDetector"
        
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
            Log.d(TAG, "=== CARD DETECTION START ===")
            Log.d(TAG, "Input bitmap: ${inputBitmap.width}x${inputBitmap.height}")
            
            // Detect orientation and handle accordingly
            val isLandscape = inputBitmap.width > inputBitmap.height
            Log.d(TAG, "Detected orientation: ${if (isLandscape) "LANDSCAPE" else "PORTRAIT"}")
            
            // For now, implement a simple grid-based approach
            // This will be improved later with more sophisticated edge detection
            val result = detectCardsSimpleGrid(inputBitmap, isLandscape)
            
            Log.d(TAG, "Card detection completed: Found ${result.size} cards")
            return result
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in card detection", e)
            e.printStackTrace()
            return emptyList()
        }
    }
    
    private fun detectCardsSimpleGrid(inputBitmap: Bitmap, isLandscape: Boolean = true): List<DetectedCard> {
        val detectedCards = mutableListOf<DetectedCard>()
        
        Log.d(TAG, "Detecting card area for ${if (isLandscape) "landscape" else "portrait"} orientation...")
        // Enhanced grid approach: detect card area first, then divide into 5 sections
        val cardArea = detectCardArea(inputBitmap, isLandscape)
        Log.d(TAG, "Card area detected: (${cardArea.left}, ${cardArea.top}, ${cardArea.right}, ${cardArea.bottom})")
        Log.d(TAG, "Card area size: ${cardArea.width()}x${cardArea.height()}")
        
        // Calculate card dimensions based on detected area and orientation
        val (cardWidth, cardHeight) = if (isLandscape) {
            // Landscape: Cards arranged horizontally in a row
            val width = cardArea.width() / 5
            val height = (width * (3.5f / 2.5f)).toInt() // Standard card aspect ratio
            Pair(width, height)
        } else {
            // Portrait: Cards might be arranged vertically or in a different layout
            // For video poker, cards are usually still horizontal even in portrait mode
            // but the card area detection needs to be different
            val width = cardArea.width() / 5
            val height = (width * (3.5f / 2.5f)).toInt()
            Pair(width, height)
        }
        Log.d(TAG, "Individual card size for ${if (isLandscape) "landscape" else "portrait"}: ${cardWidth}x${cardHeight}")
        
        // For digital interfaces, focus on the core card area where text appears
        // Don't expand too much to avoid picking up interface elements
        val expandedCardHeight = kotlin.math.min(cardHeight * 1.2f, cardArea.height().toFloat()).toInt()
        Log.d(TAG, "Focused card height for better text recognition: $expandedCardHeight")
        
        // Use detected card area for positioning
        val startY = cardArea.top + (cardArea.height() - cardHeight) / 2
        Log.d(TAG, "Cards will be positioned at Y: $startY")
        
        for (i in 0 until EXPECTED_CARD_COUNT) {
            try {
                // FIXED POSITIONING: Based on Python debug tool analysis
                // Python showed: Card areas at 835, 1395, 1955, 2515, 3075 with 560px spacing
                // Our card area: left + i * cardWidth should align with Python positioning
                
                // Reduce offset and add precise centering adjustment
                val gridOffset = cardWidth * 0.15f // Much smaller offset - just for fine centering
                val startX = cardArea.left + i * cardWidth + gridOffset.toInt()
                
                // Tighter focusing on individual card content to avoid mixing with neighbors
                val padding = cardWidth * 0.08f // Slightly more padding to avoid card edges
                val adjustedX = (startX + padding).toInt()
                val adjustedY = kotlin.math.max(0, startY + 20) // Start slightly lower to avoid paytable text
                val adjustedWidth = (cardWidth - 2 * padding).toInt()
                val adjustedHeight = kotlin.math.min(expandedCardHeight - 40, inputBitmap.height - adjustedY) // Slightly shorter to focus on card face
                
                Log.d(TAG, "Card $i: Planned bounds ($adjustedX, $adjustedY, ${adjustedX + adjustedWidth}, ${adjustedY + adjustedHeight})")
                
                // Ensure we don't go outside bitmap bounds
                if (adjustedX + adjustedWidth <= inputBitmap.width && 
                    adjustedY + adjustedHeight <= inputBitmap.height &&
                    adjustedWidth > 0 && adjustedHeight > 0) {
                    
                    Log.d(TAG, "Card $i: Extracting bitmap region...")
                    val cardBitmap = Bitmap.createBitmap(
                        inputBitmap,
                        adjustedX,
                        adjustedY,
                        adjustedWidth,
                        adjustedHeight
                    )
                    
                    // TEMPORARY: Skip preprocessing since it's destroying card content
                    Log.d(TAG, "Card $i: Skipping preprocessing (using original)")
                    val preprocessedBitmap = cardBitmap // Use original without preprocessing
                    
                    // Debug: Log card image details
                    Log.d(TAG, "Card $i original: ${cardBitmap.width}x${cardBitmap.height}")
                    Log.d(TAG, "Card $i processed: ${preprocessedBitmap.width}x${preprocessedBitmap.height}")
                    
                    val rect = Rect(adjustedX, adjustedY, adjustedX + adjustedWidth, adjustedY + adjustedHeight)
                    detectedCards.add(DetectedCard(rect, cardBitmap, preprocessedBitmap, i))
                    Log.d(TAG, "Card $i: ✅ Successfully extracted")
                } else {
                    Log.w(TAG, "Card $i: ❌ Bounds check failed - outside image bounds")
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Card $i: ❌ Exception during extraction", e)
                e.printStackTrace()
                // Skip this card if extraction fails
            }
        }
        
        return detectedCards
    }
    
    private fun detectCardArea(bitmap: Bitmap, isLandscape: Boolean = true): Rect {
        // For digital video poker interfaces, cards are typically in a rectangular area
        // that's centered horizontally and in the middle-to-upper portion vertically
        
        val width = bitmap.width
        val height = bitmap.height
        Log.d(TAG, "Detecting card area in ${width}x${height} image...")
        
        // Look for the card area by analyzing horizontal and vertical intensity
        val cardAreaBounds = findCardAreaBounds(bitmap)
        
        // Fallback to reasonable estimates if detection fails
        return cardAreaBounds ?: run {
            Log.d(TAG, "Card area detection failed, using LIBERAL fallback to ensure we capture card text")
            // Be more liberal with the card area to ensure we don't miss text
            val cardAreaWidth = (width * 0.7f).toInt()   // Wider to ensure all cards are captured
            val cardAreaHeight = (height * 0.3f).toInt() // Taller to ensure text is captured
            val startX = (width - cardAreaWidth) / 2
            val startY = (height * 0.35f).toInt() // Position for video poker card area
            
            val fallbackRect = Rect(startX, startY, startX + cardAreaWidth, startY + cardAreaHeight)
            Log.d(TAG, "LIBERAL fallback card area: ${fallbackRect}")
            fallbackRect
        }
    }
    
    private fun findCardAreaBounds(bitmap: Bitmap): Rect? {
        val width = bitmap.width
        val height = bitmap.height
        Log.d(TAG, "Analyzing pixel brightness to find card area...")
        
        // For video poker machines, cards are typically in a specific area
        // Based on your image (4080x3060), let's focus on where cards actually appear
        
        // Latest logs show we're at Y:1320-2088 which is good, but still getting interface text
        // Need to be even more precise - target just the white card faces
        val cardAreaLeft = (width * 0.2f).toInt()    // Slightly wider to catch all cards
        val cardAreaRight = (width * 0.8f).toInt()   // Slightly wider to catch all cards
        val cardAreaTop = (height * 0.4f).toInt()    // Focus on card face area
        val cardAreaBottom = (height * 0.6f).toInt() // Narrower vertical range
        
        Log.d(TAG, "Focusing on likely card region: ($cardAreaLeft, $cardAreaTop, $cardAreaRight, $cardAreaBottom)")
        
        // Convert to grayscale and analyze pixel intensity in the focused area
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        // Find card regions within the focused area
        var leftBound = cardAreaRight
        var rightBound = cardAreaLeft
        var topBound = cardAreaBottom
        var bottomBound = cardAreaTop
        var cardPixelCount = 0
        
        // Look for white rectangular regions (cards) in the focused area
        for (y in cardAreaTop until cardAreaBottom) {
            for (x in cardAreaLeft until cardAreaRight) {
                val pixel = pixels[y * width + x]
                val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                
                // Look for very bright areas (white card faces) - be very selective to avoid interface
                if (brightness > 240) { // Even higher threshold to target only pure white card faces
                    leftBound = kotlin.math.min(leftBound, x)
                    rightBound = kotlin.math.max(rightBound, x)
                    topBound = kotlin.math.min(topBound, y)
                    bottomBound = kotlin.math.max(bottomBound, y)
                    cardPixelCount++
                }
            }
        }
        
        Log.d(TAG, "Found $cardPixelCount card pixels in focused area")
        Log.d(TAG, "Card bounds: left=$leftBound, right=$rightBound, top=$topBound, bottom=$bottomBound")
        
        // Validate that we found a reasonable card area
        if (rightBound > leftBound && bottomBound > topBound && cardPixelCount > 1000) {
            val detectedWidth = rightBound - leftBound
            val detectedHeight = bottomBound - topBound
            
            // Ensure reasonable aspect ratio for card area (cards should be wider than tall)
            val aspectRatio = detectedWidth.toFloat() / detectedHeight
            Log.d(TAG, "Card area aspect ratio: $aspectRatio (width: $detectedWidth, height: $detectedHeight)")
            
            if (aspectRatio > 2.0f && aspectRatio < 8.0f) { // Cards laid out horizontally
                // Minimal padding to stay focused on cards
                val padding = width * 0.02f
                val result = Rect(
                    kotlin.math.max(cardAreaLeft, (leftBound - padding).toInt()),
                    kotlin.math.max(cardAreaTop, (topBound - padding).toInt()),
                    kotlin.math.min(cardAreaRight, (rightBound + padding).toInt()),
                    kotlin.math.min(cardAreaBottom, (bottomBound + padding).toInt())
                )
                Log.d(TAG, "Focused card area found: $result")
                return result
            } else {
                Log.w(TAG, "Detected area has invalid aspect ratio: $aspectRatio")
            }
        }
        
        Log.d(TAG, "No suitable card area found in focused region")
        return null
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