package com.example.videopokeradviser.recognition

import android.graphics.*
import android.util.Log

/**
 * Advanced image preprocessing specifically optimized for digital video poker cards.
 * Uses multiple techniques to enhance text recognition for ML Kit.
 */
class AdvancedImagePreprocessor {
    
    companion object {
        private const val TAG = "AdvancedPreprocessor"
    }
    
    /**
     * Applies multiple preprocessing techniques optimized for digital card text.
     */
    fun preprocessForMLKit(cardBitmap: Bitmap): List<Bitmap> {
        val variations = mutableListOf<Bitmap>()
        
        // Original (baseline)
        variations.add(cardBitmap.copy(cardBitmap.config, false))
        
        // 1. High contrast for red text (like 2♦)
        variations.add(enhanceRedText(cardBitmap))
        
        // 2. High contrast for black text (like 4♣)
        variations.add(enhanceBlackText(cardBitmap))
        
        // 3. Focus on corner text region only
        variations.add(extractCornerText(cardBitmap))
        
        // 4. Invert colors (sometimes helps ML Kit)
        variations.add(invertColors(cardBitmap))
        
        // 5. Extreme scaling for tiny text
        variations.add(extremeScaling(cardBitmap))
        
        // 6. Edge cleanup - remove card borders that might confuse ML Kit
        variations.add(cleanCardEdges(cardBitmap))
        
        Log.d(TAG, "Generated ${variations.size} preprocessing variations")
        return variations
    }
    
    private fun enhanceRedText(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val red = Color.red(pixel)
            val green = Color.green(pixel)
            val blue = Color.blue(pixel)
            
            // Enhance red text: if red component is dominant, make it pure black
            if (red > 150 && red > green + 50 && red > blue + 50) {
                pixels[i] = Color.BLACK
            } else {
                pixels[i] = Color.WHITE
            }
        }
        
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }
    
    private fun enhanceBlackText(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
            
            // Enhance black text: if dark, make pure black; if light, make pure white
            pixels[i] = if (brightness < 128) Color.BLACK else Color.WHITE
        }
        
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }
    
    private fun extractCornerText(bitmap: Bitmap): Bitmap {
        // Focus on top-left corner where rank/suit typically appear
        val cornerWidth = (bitmap.width * 0.3f).toInt()
        val cornerHeight = (bitmap.height * 0.4f).toInt()
        
        return Bitmap.createBitmap(bitmap, 0, 0, cornerWidth, cornerHeight)
    }
    
    private fun invertColors(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        
        for (i in pixels.indices) {
            val pixel = pixels[i]
            pixels[i] = Color.rgb(
                255 - Color.red(pixel),
                255 - Color.green(pixel),
                255 - Color.blue(pixel)
            )
        }
        
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }
    
    private fun extremeScaling(bitmap: Bitmap): Bitmap {
        // Scale up 10x for very small text
        val scaleFactor = 10.0f
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scaleFactor).toInt(),
            (bitmap.height * scaleFactor).toInt(),
            false // Use nearest neighbor for sharp edges
        )
    }
    
    private fun cleanCardEdges(bitmap: Bitmap): Bitmap {
        // Remove card borders and focus on center content
        val margin = (bitmap.width * 0.1f).toInt() // Remove 10% border
        val centerWidth = bitmap.width - 2 * margin
        val centerHeight = bitmap.height - 2 * margin
        
        if (centerWidth > 0 && centerHeight > 0) {
            return Bitmap.createBitmap(bitmap, margin, margin, centerWidth, centerHeight)
        }
        
        // Fallback if margins too large
        return bitmap.copy(bitmap.config, false)
    }
}