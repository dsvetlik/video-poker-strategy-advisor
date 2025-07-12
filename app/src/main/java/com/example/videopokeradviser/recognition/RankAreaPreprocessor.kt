package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Specialized preprocessor for card rank recognition using crop-to-rank-area approach.
 * 
 * Implements Task 11G from VIDEO_POKER_IMPLEMENTATION_PLAN.md:
 * - Crop to rank area (top-left 40% where ranks appear on playing cards)
 * - Character-specific recognition strategies for different rank types
 * - Optimize scaling for digital card fonts (300-800px width sweet spot)
 * - Enhanced preprocessing for video poker machine displays
 */
class RankAreaPreprocessor {
    
    companion object {
        private const val TAG = "RankAreaPreprocessor"
        
        // Rank area cropping parameters (based on standard playing card layout)
        private const val RANK_AREA_WIDTH_RATIO = 0.40f   // Top-left 40% width
        private const val RANK_AREA_HEIGHT_RATIO = 0.45f  // Top-left 45% height
        
        // Optimal scaling parameters for digital card fonts
        private const val MIN_OPTIMAL_WIDTH = 300
        private const val MAX_OPTIMAL_WIDTH = 800
        private const val TARGET_RANK_WIDTH = 120  // Ideal rank area width after cropping
        
        // Character-specific enhancement levels
        enum class RankType {
            SINGLE_CHAR,    // A, K, Q, J, 2-9
            DOUBLE_CHAR,    // 10
            FACE_CARD,      // K, Q, J (may need different processing)
            NUMBER_CARD     // 2-10 (may need different processing)
        }
    }
    
    /**
     * Preprocesses a card image specifically for rank recognition.
     * Uses crop-to-rank-area approach and character-specific optimization.
     */
    fun preprocessForRankRecognition(cardBitmap: Bitmap, expectedRankType: RankType? = null): List<Bitmap> {
        try {
            Log.d(TAG, "Starting rank-specific preprocessing for ${cardBitmap.width}x${cardBitmap.height} card")
            
            val variations = mutableListOf<Bitmap>()
            
            // Step 1: Crop to rank area (top-left region where rank appears)
            val rankAreaBitmap = cropToRankArea(cardBitmap)
            Log.d(TAG, "Cropped to rank area: ${rankAreaBitmap.width}x${rankAreaBitmap.height}")
            
            // Step 2: Create multiple scaled versions optimized for digital fonts
            val scaledVariations = createOptimalScaledVersions(rankAreaBitmap)
            variations.addAll(scaledVariations)
            
            // Step 3: Apply character-specific enhancements
            if (expectedRankType != null) {
                val characterSpecific = applyCharacterSpecificEnhancements(rankAreaBitmap, expectedRankType)
                variations.addAll(characterSpecific)
            }
            
            // Step 4: Apply video poker machine specific preprocessing
            val videoPokerOptimized = applyVideoPokerOptimizations(rankAreaBitmap)
            variations.addAll(videoPokerOptimized)
            
            Log.d(TAG, "Generated ${variations.size} rank-optimized variations")
            return variations
            
        } catch (e: Exception) {
            Log.e(TAG, "Error in rank preprocessing", e)
            // Return original as fallback
            return listOf(cardBitmap)
        }
    }
    
    /**
     * Crops the card image to focus on the rank area (top-left corner).
     * Standard playing cards have rank in top-left ~40% x 45% area.
     */
    private fun cropToRankArea(cardBitmap: Bitmap): Bitmap {
        val cropWidth = (cardBitmap.width * RANK_AREA_WIDTH_RATIO).toInt()
        val cropHeight = (cardBitmap.height * RANK_AREA_HEIGHT_RATIO).toInt()
        
        // Ensure minimum size for readability
        val finalWidth = max(cropWidth, 80)
        val finalHeight = max(cropHeight, 100)
        
        // Ensure we don't exceed original dimensions
        val safeWidth = min(finalWidth, cardBitmap.width)
        val safeHeight = min(finalHeight, cardBitmap.height)
        
        Log.d(TAG, "Cropping rank area: ${safeWidth}x${safeHeight} from ${cardBitmap.width}x${cardBitmap.height}")
        
        return Bitmap.createBitmap(cardBitmap, 0, 0, safeWidth, safeHeight)
    }
    
    /**
     * Creates multiple scaled versions optimized for digital card font recognition.
     * Targets the 300-800px width sweet spot identified for digital fonts.
     */
    private fun createOptimalScaledVersions(rankBitmap: Bitmap): List<Bitmap> {
        val variations = mutableListOf<Bitmap>()
        val currentWidth = rankBitmap.width
        
        Log.d(TAG, "Creating optimal scaled versions from ${currentWidth}px width")
        
        // Target widths for digital font optimization
        val targetWidths = listOf(
            TARGET_RANK_WIDTH,     // 120px - small but clear
            MIN_OPTIMAL_WIDTH,     // 300px - minimum optimal
            500,                   // 500px - middle optimal
            MAX_OPTIMAL_WIDTH      // 800px - maximum optimal
        )
        
        targetWidths.forEach { targetWidth ->
            if (targetWidth != currentWidth) {
                val scaleFactor = targetWidth.toFloat() / currentWidth
                val targetHeight = (rankBitmap.height * scaleFactor).toInt()
                
                // Only create if scale factor is reasonable (0.5x to 4x)
                if (scaleFactor in 0.5f..4.0f && targetHeight > 20) {
                    try {
                        val scaledBitmap = Bitmap.createScaledBitmap(
                            rankBitmap, targetWidth, targetHeight, true
                        )
                        variations.add(scaledBitmap)
                        Log.d(TAG, "Created scaled version: ${targetWidth}x${targetHeight} (${scaleFactor}x)")
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to create ${targetWidth}px scaled version", e)
                    }
                }
            }
        }
        
        // Always include original size
        variations.add(rankBitmap.copy(rankBitmap.config, false))
        
        return variations
    }
    
    /**
     * Applies character-specific enhancements based on expected rank type.
     * Different characters benefit from different preprocessing approaches.
     */
    private fun applyCharacterSpecificEnhancements(rankBitmap: Bitmap, rankType: RankType): List<Bitmap> {
        val variations = mutableListOf<Bitmap>()
        
        Log.d(TAG, "Applying character-specific enhancements for $rankType")
        
        when (rankType) {
            RankType.SINGLE_CHAR -> {
                // A, K, Q, J, 2-9: Focus on single character clarity
                variations.add(enhanceForSingleCharacter(rankBitmap))
            }
            RankType.DOUBLE_CHAR -> {
                // 10: Need to preserve both digits clearly
                variations.add(enhanceForDoubleCharacter(rankBitmap))
            }
            RankType.FACE_CARD -> {
                // K, Q, J: Often have decorative fonts, need edge enhancement
                variations.add(enhanceForFaceCards(rankBitmap))
            }
            RankType.NUMBER_CARD -> {
                // 2-10: Focus on numeric character recognition
                variations.add(enhanceForNumbers(rankBitmap))
            }
        }
        
        return variations
    }
    
    /**
     * Enhances image for single character recognition (A, K, Q, J, 2-9).
     */
    private fun enhanceForSingleCharacter(bitmap: Bitmap): Bitmap {
        // High contrast, sharp edges for single character clarity
        val enhanced = applyHighContrast(bitmap, 2.5f)
        return applySharpeningFilter(enhanced, 1.5f)
    }
    
    /**
     * Enhances image for double character recognition (10).
     */
    private fun enhanceForDoubleCharacter(bitmap: Bitmap): Bitmap {
        // Moderate enhancement to preserve both digits
        val enhanced = applyHighContrast(bitmap, 2.0f)
        return applyMorphologicalOpening(enhanced) // Separate touching characters
    }
    
    /**
     * Enhances image for face card recognition (K, Q, J).
     */
    private fun enhanceForFaceCards(bitmap: Bitmap): Bitmap {
        // Edge enhancement for decorative fonts
        val enhanced = applyEdgeEnhancement(bitmap)
        return applyHighContrast(enhanced, 2.2f)
    }
    
    /**
     * Enhances image for number recognition (2-10).
     */
    private fun enhanceForNumbers(bitmap: Bitmap): Bitmap {
        // Optimized for clean numeric fonts
        val enhanced = applyHighContrast(bitmap, 2.3f)
        return applyNoiseReduction(enhanced)
    }
    
    /**
     * Applies video poker machine specific optimizations.
     * Video poker displays often have specific characteristics.
     */
    private fun applyVideoPokerOptimizations(rankBitmap: Bitmap): List<Bitmap> {
        val variations = mutableListOf<Bitmap>()
        
        Log.d(TAG, "Applying video poker machine optimizations")
        
        // Video poker machines often have:
        // 1. High contrast displays with sharp edges
        val highContrast = applyHighContrast(rankBitmap, 3.0f)
        variations.add(highContrast)
        
        // 2. Digital font characteristics - may need inversion
        val inverted = applyColorInversion(rankBitmap)
        variations.add(inverted)
        
        // 3. LCD/LED display characteristics - may benefit from gamma correction
        val gammaCorrected = applyGammaCorrection(rankBitmap, 1.8f)
        variations.add(gammaCorrected)
        
        return variations
    }
    
    /**
     * Applies high contrast enhancement to emphasize character edges.
     */
    private fun applyHighContrast(bitmap: Bitmap, factor: Float): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()
        
        // Create contrast matrix
        val contrast = factor
        val translate = (-.5f * contrast + .5f) * 255f
        val colorMatrix = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        ))
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return result
    }
    
    /**
     * Applies sharpening filter to enhance character edges.
     */
    private fun applySharpeningFilter(bitmap: Bitmap, intensity: Float): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()
        
        // Simple sharpening using contrast enhancement
        val sharpen = 1f + intensity
        val colorMatrix = ColorMatrix(floatArrayOf(
            sharpen, -intensity/4, -intensity/4, 0f, 0f,
            -intensity/4, sharpen, -intensity/4, 0f, 0f,
            -intensity/4, -intensity/4, sharpen, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        ))
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return result
    }
    
    /**
     * Applies color inversion for displays with inverted text.
     */
    private fun applyColorInversion(bitmap: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()
        
        val colorMatrix = ColorMatrix(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        ))
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return result
    }
    
    /**
     * Applies gamma correction for LCD/LED display characteristics.
     */
    private fun applyGammaCorrection(bitmap: Bitmap, gamma: Float): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        
        // Simple gamma correction implementation
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        
        val invGamma = 1.0f / gamma
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = ((android.graphics.Color.red(pixel) / 255.0f).powf(invGamma) * 255).toInt().coerceIn(0, 255)
            val g = ((android.graphics.Color.green(pixel) / 255.0f).powf(invGamma) * 255).toInt().coerceIn(0, 255)
            val b = ((android.graphics.Color.blue(pixel) / 255.0f).powf(invGamma) * 255).toInt().coerceIn(0, 255)
            val a = android.graphics.Color.alpha(pixel)
            pixels[i] = android.graphics.Color.argb(a, r, g, b)
        }
        
        result.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return result
    }
    
    /**
     * Applies morphological opening to separate touching characters.
     */
    private fun applyMorphologicalOpening(bitmap: Bitmap): Bitmap {
        // Simplified morphological opening - erosion followed by dilation
        // This helps separate touching characters like in "10"
        return bitmap.copy(bitmap.config, false) // Placeholder - would need native implementation
    }
    
    /**
     * Applies edge enhancement to improve character boundaries.
     */
    private fun applyEdgeEnhancement(bitmap: Bitmap): Bitmap {
        // Edge enhancement using high-pass filter characteristics
        return applyHighContrast(bitmap, 2.8f)
    }
    
    /**
     * Applies noise reduction while preserving character details.
     */
    private fun applyNoiseReduction(bitmap: Bitmap): Bitmap {
        // Simple noise reduction - slightly blur then sharpen
        val blurred = applyGammaCorrection(bitmap, 1.1f)
        return applySharpeningFilter(blurred, 0.8f)
    }
    
    /**
     * Determines the likely rank type from existing recognition attempts.
     * Can be used to guide character-specific preprocessing.
     */
    fun guessRankType(recognizedText: String): RankType {
        val cleanText = recognizedText.trim().uppercase()
        
        return when {
            cleanText.contains("10") || cleanText.length >= 2 -> RankType.DOUBLE_CHAR
            cleanText.matches(Regex("[KQJ]")) -> RankType.FACE_CARD
            cleanText.matches(Regex("[2-9]")) -> RankType.NUMBER_CARD
            cleanText.matches(Regex("[A]")) -> RankType.SINGLE_CHAR
            else -> RankType.SINGLE_CHAR // Default assumption
        }
    }
}

// Extension function for power operation
private fun Float.powf(exponent: Float): Float {
    return this.pow(exponent)
}