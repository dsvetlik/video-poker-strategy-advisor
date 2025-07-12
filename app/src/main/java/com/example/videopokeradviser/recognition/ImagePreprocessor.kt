package com.example.videopokeradviser.recognition

import android.graphics.*
import android.util.Log
import kotlin.math.max
import kotlin.math.min

class ImagePreprocessor {

    enum class PreprocessingLevel {
        LIGHT,      // Minimal processing for good lighting
        MEDIUM,     // Standard processing for average conditions
        AGGRESSIVE  // Heavy processing for poor lighting
    }

    companion object {
        private const val TAG = "ImagePreprocessor"
        
        // Contrast enhancement parameters
        private const val LIGHT_CONTRAST = 1.2f
        private const val MEDIUM_CONTRAST = 1.5f
        private const val AGGRESSIVE_CONTRAST = 2.0f
        
        // Brightness adjustment parameters
        private const val LIGHT_BRIGHTNESS = 10f
        private const val MEDIUM_BRIGHTNESS = 20f
        private const val AGGRESSIVE_BRIGHTNESS = 30f
        
        // Auto-detection thresholds
        private const val DARK_IMAGE_THRESHOLD = 100
        private const val BRIGHT_IMAGE_THRESHOLD = 180
    }

    fun preprocessCardImage(
        bitmap: Bitmap,
        level: PreprocessingLevel = PreprocessingLevel.MEDIUM
    ): Bitmap {
        return when (level) {
            PreprocessingLevel.LIGHT -> applyLightProcessing(bitmap)
            PreprocessingLevel.MEDIUM -> applyMediumProcessing(bitmap)
            PreprocessingLevel.AGGRESSIVE -> applyAggressiveProcessing(bitmap)
        }
    }

    fun preprocessCardImageAuto(bitmap: Bitmap): Bitmap {
        // Check if this is a digital interface (like video poker machine)
        if (isDigitalInterface(bitmap)) {
            return preprocessDigitalInterface(bitmap)
        }
        
        val level = detectOptimalProcessingLevel(bitmap)
        return preprocessCardImage(bitmap, level)
    }
    
    private fun isDigitalInterface(bitmap: Bitmap): Boolean {
        // Digital interfaces typically have:
        // 1. High contrast (bright cards on dark background)
        // 2. Clean, uniform lighting
        // 3. Distinct color separation
        
        val width = bitmap.width
        val height = bitmap.height
        val sampleSize = 100 // Sample every 100th pixel for performance
        
        var brightPixels = 0
        var darkPixels = 0
        var totalSampled = 0
        
        for (y in 0 until height step sampleSize) {
            for (x in 0 until width step sampleSize) {
                val pixel = bitmap.getPixel(x, y)
                val brightness = (Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)) / 3
                
                if (brightness > 200) brightPixels++
                else if (brightness < 80) darkPixels++
                totalSampled++
            }
        }
        
        // Digital interfaces have high contrast (lots of very bright and very dark pixels)
        val contrastRatio = (brightPixels + darkPixels).toFloat() / totalSampled
        return contrastRatio > 0.6f // 60% of pixels are either very bright or very dark
    }
    
    private fun preprocessDigitalInterface(bitmap: Bitmap): Bitmap {
        // Optimized processing for digital text recognition
        Log.d("ImagePreprocessor", "Applying digital interface preprocessing for ML Kit...")
        
        // For ML Kit text recognition on digital poker cards, we need:
        // 1. Strong contrast to make rank/suit text stand out from white background
        // 2. Larger image for better text recognition
        // 3. Enhanced edge definition for small text
        
        // Step 1: Scale up small card regions significantly for better ML Kit performance
        val scaledBitmap = if (bitmap.width < 300 || bitmap.height < 300) {
            val scaleFactor = kotlin.math.max(300f / bitmap.width, 300f / bitmap.height)
            val newWidth = (bitmap.width * scaleFactor).toInt()
            val newHeight = (bitmap.height * scaleFactor).toInt()
            Log.d("ImagePreprocessor", "Scaling up from ${bitmap.width}x${bitmap.height} to ${newWidth}x${newHeight}")
            Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
        } else {
            bitmap
        }
        
        // Step 2: Enhanced contrast and brightness for better text recognition
        val enhanced = enhanceContrast(scaledBitmap, 1.8f, 0f) // Strong contrast, no brightness boost
        
        // Step 3: Convert to grayscale to help ML Kit focus on text shapes
        val grayscale = convertToGrayscale(enhanced)
        
        // Step 4: Light sharpening to enhance text edges
        val result = sharpenImage(grayscale)
        
        // Clean up intermediate bitmaps
        if (enhanced != scaledBitmap) enhanced.recycle()
        if (grayscale != enhanced) grayscale.recycle()
        
        Log.d("ImagePreprocessor", "Digital preprocessing complete: ${result.width}x${result.height}")
        return result
    }

    fun enhanceContrast(bitmap: Bitmap, contrast: Float = MEDIUM_CONTRAST, brightness: Float = MEDIUM_BRIGHTNESS): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val enhancedBitmap = Bitmap.createBitmap(width, height, bitmap.config)
        
        val canvas = Canvas(enhancedBitmap)
        val paint = Paint()
        
        // Create color matrix for contrast and brightness adjustment
        val colorMatrix = ColorMatrix().apply {
            set(floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return enhancedBitmap
    }

    fun convertToGrayscale(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val grayscaleBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        
        val canvas = Canvas(grayscaleBitmap)
        val paint = Paint()
        
        // Create grayscale color matrix
        val colorMatrix = ColorMatrix().apply {
            setSaturation(0f) // Remove all color saturation
        }
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return grayscaleBitmap
    }

    fun sharpenImage(bitmap: Bitmap): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val sharpenedBitmap = Bitmap.createBitmap(width, height, bitmap.config)
        
        val canvas = Canvas(sharpenedBitmap)
        val paint = Paint()
        
        // Sharpening color matrix
        val colorMatrix = ColorMatrix(floatArrayOf(
            0f, -1f, 0f, 0f, 0f,
            -1f, 5f, -1f, 0f, 0f,
            0f, -1f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
            0f, 0f, 0f, 0f, 1f
        ))
        
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        
        return sharpenedBitmap
    }

    fun reduceNoise(bitmap: Bitmap): Bitmap {
        // Simple blur to reduce noise - can help with text recognition
        val width = bitmap.width
        val height = bitmap.height
        val blurredBitmap = Bitmap.createBitmap(width, height, bitmap.config)
        
        val canvas = Canvas(blurredBitmap)
        val paint = Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
        }
        
        // Apply slight blur using matrix
        val matrix = Matrix()
        canvas.drawBitmap(bitmap, matrix, paint)
        
        return blurredBitmap
    }

    private fun applyLightProcessing(bitmap: Bitmap): Bitmap {
        // Light processing: just slight contrast enhancement
        return enhanceContrast(bitmap, LIGHT_CONTRAST, LIGHT_BRIGHTNESS)
    }

    private fun applyMediumProcessing(bitmap: Bitmap): Bitmap {
        // Medium processing: contrast + grayscale
        val enhanced = enhanceContrast(bitmap, MEDIUM_CONTRAST, MEDIUM_BRIGHTNESS)
        val grayscale = convertToGrayscale(enhanced)
        enhanced.recycle() // Clean up intermediate bitmap
        return grayscale
    }

    private fun applyAggressiveProcessing(bitmap: Bitmap): Bitmap {
        // Aggressive processing: contrast + grayscale + sharpening
        val enhanced = enhanceContrast(bitmap, AGGRESSIVE_CONTRAST, AGGRESSIVE_BRIGHTNESS)
        val grayscale = convertToGrayscale(enhanced)
        val sharpened = sharpenImage(grayscale)
        
        // Clean up intermediate bitmaps
        enhanced.recycle()
        grayscale.recycle()
        
        return sharpened
    }

    private fun detectOptimalProcessingLevel(bitmap: Bitmap): PreprocessingLevel {
        val avgBrightness = calculateAverageBrightness(bitmap)
        
        return when {
            avgBrightness < DARK_IMAGE_THRESHOLD -> PreprocessingLevel.AGGRESSIVE
            avgBrightness > BRIGHT_IMAGE_THRESHOLD -> PreprocessingLevel.LIGHT
            else -> PreprocessingLevel.MEDIUM
        }
    }

    private fun calculateAverageBrightness(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        var totalBrightness = 0L
        var pixelCount = 0
        
        // Sample every 10th pixel for performance
        for (y in 0 until height step 10) {
            for (x in 0 until width step 10) {
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                
                // Calculate brightness using luminance formula
                val brightness = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
                totalBrightness += brightness
                pixelCount++
            }
        }
        
        return if (pixelCount > 0) (totalBrightness / pixelCount).toInt() else 128
    }

    fun preprocessMultipleCards(cardBitmaps: List<Bitmap>, level: PreprocessingLevel = PreprocessingLevel.MEDIUM): List<Bitmap> {
        return cardBitmaps.map { bitmap ->
            preprocessCardImage(bitmap, level)
        }
    }

    fun preprocessMultipleCardsAuto(cardBitmaps: List<Bitmap>): List<Bitmap> {
        return cardBitmaps.map { bitmap ->
            preprocessCardImageAuto(bitmap)
        }
    }
}