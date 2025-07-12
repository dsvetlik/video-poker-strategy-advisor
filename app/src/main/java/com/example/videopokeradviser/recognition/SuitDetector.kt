package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.example.videopokeradviser.model.Suit
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Detects playing card suits using color analysis and shape characteristics.
 * This approach is more reliable than OCR for stylized suit symbols.
 */
class SuitDetector {
    
    companion object {
        private const val TAG = "SuitDetector"
        
        // Color thresholds for red vs black detection
        private const val RED_THRESHOLD = 0.6f
        private const val BLACK_THRESHOLD = 0.4f
        
        // Shape analysis parameters
        private const val SAMPLE_REGION_RATIO = 0.6f // Sample center 60% of card
    }
    
    /**
     * Detects the suit of a playing card from its image.
     * Uses color analysis to distinguish red (Hearts/Diamonds) from black (Spades/Clubs).
     * 
     * @param cardBitmap The bitmap image of the card
     * @return The detected suit, or null if detection fails
     */
    fun detectSuit(cardBitmap: Bitmap): Suit? {
        try {
            Log.d(TAG, "Detecting suit from ${cardBitmap.width}x${cardBitmap.height} card image")
            
            // First, determine if the card is red or black
            val isRed = isRedCard(cardBitmap)
            Log.d(TAG, "Color analysis: ${if (isRed) "RED" else "BLACK"} card detected")
            
            if (isRed) {
                // For red cards, distinguish between Hearts and Diamonds
                return distinguishRedSuits(cardBitmap)
            } else {
                // For black cards, distinguish between Spades and Clubs
                return distinguishBlackSuits(cardBitmap)
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error detecting suit", e)
            return null
        }
    }
    
    /**
     * Determines if a card is red (Hearts/Diamonds) or black (Spades/Clubs).
     */
    private fun isRedCard(bitmap: Bitmap): Boolean {
        val sampleRegion = getSampleRegion(bitmap)
        var redPixels = 0
        var blackPixels = 0
        var totalColoredPixels = 0
        
        Log.d(TAG, "Analyzing card colors in region: $sampleRegion")
        
        // Sample pixels in the suit symbol area
        for (y in sampleRegion.top until sampleRegion.bottom step 3) {
            for (x in sampleRegion.left until sampleRegion.right step 3) {
                if (x < bitmap.width && y < bitmap.height) {
                    val pixel = bitmap.getPixel(x, y)
                    val red = Color.red(pixel)
                    val green = Color.green(pixel)
                    val blue = Color.blue(pixel)
                    
                    // Skip very light pixels (likely background) and very dark pixels (text)
                    val brightness = (red + green + blue) / 3
                    if (brightness > 220 || brightness < 30) continue
                    
                    totalColoredPixels++
                    
                    // More sophisticated red detection
                    val isRed = red > 100 && red > green * 1.5 && red > blue * 1.5
                    val isBlack = red < 80 && green < 80 && blue < 80
                    
                    if (isRed) {
                        redPixels++
                        Log.v(TAG, "Red pixel at ($x,$y): R=$red G=$green B=$blue")
                    } else if (isBlack) {
                        blackPixels++
                        Log.v(TAG, "Black pixel at ($x,$y): R=$red G=$green B=$blue")
                    }
                }
            }
        }
        
        val redRatio = if (totalColoredPixels > 0) redPixels.toFloat() / totalColoredPixels else 0f
        val blackRatio = if (totalColoredPixels > 0) blackPixels.toFloat() / totalColoredPixels else 0f
        
        Log.d(TAG, "Color analysis: Red=$redPixels (${"%.2f".format(redRatio*100)}%), Black=$blackPixels (${"%.2f".format(blackRatio*100)}%), Total colored=$totalColoredPixels")
        
        val isRed = redRatio > 0.1f && redRatio > blackRatio
        Log.d(TAG, "Final decision: ${if (isRed) "RED" else "BLACK"} card")
        
        return isRed
    }
    
    /**
     * Distinguishes between Hearts and Diamonds for red cards.
     */
    private fun distinguishRedSuits(bitmap: Bitmap): Suit {
        // For now, use shape analysis or default to Hearts
        // Hearts tend to have more curved shapes, Diamonds more angular
        val isHeartShape = analyzeForHeartShape(bitmap)
        
        return if (isHeartShape) {
            Log.d(TAG, "Red card identified as HEARTS")
            Suit.HEARTS
        } else {
            Log.d(TAG, "Red card identified as DIAMONDS")
            Suit.DIAMONDS
        }
    }
    
    /**
     * Distinguishes between Spades and Clubs for black cards.
     */
    private fun distinguishBlackSuits(bitmap: Bitmap): Suit {
        // For now, use shape analysis or default to Spades
        // Spades tend to have pointed tops, Clubs have rounded tops
        val isSpadeShape = analyzeForSpadeShape(bitmap)
        
        return if (isSpadeShape) {
            Log.d(TAG, "Black card identified as SPADES")
            Suit.SPADES
        } else {
            Log.d(TAG, "Black card identified as CLUBS")
            Suit.CLUBS
        }
    }
    
    /**
     * Analyzes shape characteristics to identify Hearts.
     * Hearts have distinctive curved tops and pointed bottoms.
     */
    private fun analyzeForHeartShape(bitmap: Bitmap): Boolean {
        val sampleRegion = getSampleRegion(bitmap)
        
        // Sample the top half vs bottom half darkness
        var topDarkPixels = 0
        var bottomDarkPixels = 0
        var topPixels = 0
        var bottomPixels = 0
        
        val midY = (sampleRegion.top + sampleRegion.bottom) / 2
        
        for (y in sampleRegion.top until sampleRegion.bottom step 3) {
            for (x in sampleRegion.left until sampleRegion.right step 3) {
                if (x < bitmap.width && y < bitmap.height) {
                    val pixel = bitmap.getPixel(x, y)
                    val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                    
                    if (y < midY) {
                        topPixels++
                        if (brightness < 128) topDarkPixels++
                    } else {
                        bottomPixels++
                        if (brightness < 128) bottomDarkPixels++
                    }
                }
            }
        }
        
        val topDarkRatio = if (topPixels > 0) topDarkPixels.toFloat() / topPixels else 0f
        val bottomDarkRatio = if (bottomPixels > 0) bottomDarkPixels.toFloat() / bottomPixels else 0f
        
        // Hearts typically have more dark area in the top (two humps)
        Log.d(TAG, "Heart analysis - Top dark ratio: $topDarkRatio, Bottom: $bottomDarkRatio")
        return topDarkRatio > bottomDarkRatio * 0.8f
    }
    
    /**
     * Analyzes shape characteristics to identify Spades.
     * Spades have pointed tops and wider bottoms.
     */
    private fun analyzeForSpadeShape(bitmap: Bitmap): Boolean {
        val sampleRegion = getSampleRegion(bitmap)
        
        // Sample top center for pointed shape (Spades) vs rounded (Clubs)
        val centerX = (sampleRegion.left + sampleRegion.right) / 2
        val topY = sampleRegion.top + (sampleRegion.bottom - sampleRegion.top) / 4
        
        var pointedScore = 0
        val sampleWidth = 6
        
        // Check for pointed top by sampling pixels around the top center
        for (dx in -sampleWidth..sampleWidth) {
            val x = centerX + dx
            if (x >= 0 && x < bitmap.width && topY >= 0 && topY < bitmap.height) {
                val pixel = bitmap.getPixel(x, topY)
                val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                
                // If center is dark and edges are light, it's more pointed (Spade-like)
                if (abs(dx) < 2 && brightness < 128) pointedScore++
                if (abs(dx) > 3 && brightness > 128) pointedScore++
            }
        }
        
        Log.d(TAG, "Spade analysis - Pointed score: $pointedScore")
        return pointedScore > 4 // Threshold for pointed shape
    }
    
    /**
     * Gets the region of the card where the suit symbol is likely located.
     * Focuses on the upper-left area where the suit symbol appears.
     */
    private fun getSampleRegion(bitmap: Bitmap): android.graphics.Rect {
        val width = bitmap.width
        val height = bitmap.height
        
        // Focus on upper-left quadrant where suit symbols are typically located
        val left = width / 8
        val top = height / 6
        val right = width / 2
        val bottom = height / 2
        
        return android.graphics.Rect(left, top, right, bottom)
    }
    
    /**
     * Fallback method that returns a suit based on statistical probability.
     * Can be enhanced with machine learning or template matching in the future.
     */
    fun getDefaultSuit(isRed: Boolean): Suit {
        return if (isRed) {
            // Slightly favor Hearts as they're more common in some games
            Suit.HEARTS
        } else {
            // Slightly favor Spades
            Suit.SPADES
        }
    }
}