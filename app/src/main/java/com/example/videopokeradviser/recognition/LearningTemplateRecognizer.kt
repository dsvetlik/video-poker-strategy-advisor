package com.example.videopokeradviser.recognition

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max

/**
 * Learning-based template recognition system for video poker cards.
 * 
 * Uses bootstrap templates and learned templates to identify card ranks and suits
 * through normalized cross-correlation matching. Supports learning from user 
 * corrections to improve accuracy over time.
 */
class LearningTemplateRecognizer(private val context: Context) {
    
    companion object {
        private const val TAG = "LearningTemplateRec"
        private const val BOOTSTRAP_PATH = "templates/bootstrap"
        private const val RANKS_PATH = "ranks"
        private const val SUITS_PATH = "suits"
        private const val LEARNED_DIR = "learned_templates"
        private const val MIN_CONFIDENCE_THRESHOLD = 0.6f
        private const val HIGH_CONFIDENCE_THRESHOLD = 0.8f
        
        // Template file extensions
        private const val TEMPLATE_EXTENSION = ".png"
    }
    
    data class TemplateMatch(
        val rank: Rank? = null,
        val suit: Suit? = null,
        val confidence: Float,
        val templateSource: String, // "bootstrap" or "learned:{machine_type}"
        val matchLocation: Point? = null
    )
    
    data class CardRecognitionResult(
        val bestMatch: TemplateMatch?,
        val rankMatches: List<TemplateMatch>,
        val suitMatches: List<TemplateMatch>,
        val overallConfidence: Float,
        val requiresUserCorrection: Boolean
    )
    
    // Template caches
    private val bootstrapRankTemplates = mutableMapOf<Rank, Mat>()
    private val bootstrapSuitTemplates = mutableMapOf<Suit, Mat>()
    private val learnedRankTemplates = mutableMapOf<String, MutableMap<Rank, Mat>>() // machine_type -> rank -> template
    private val learnedSuitTemplates = mutableMapOf<String, MutableMap<Suit, Mat>>() // machine_type -> suit -> template
    
    init {
        loadBootstrapTemplates()
        loadLearnedTemplates()
    }
    
    /**
     * Recognize a card from the provided image using template matching
     */
    fun recognizeCard(cardImage: Bitmap): CardRecognitionResult {
        val cardMat = bitmapToMat(cardImage)
        
        // Get all template matches for ranks and suits
        val rankMatches = findBestRankMatches(cardMat)
        val suitMatches = findBestSuitMatches(cardMat)
        
        // Determine best overall match
        val bestRankMatch = rankMatches.firstOrNull()
        val bestSuitMatch = suitMatches.firstOrNull()
        
        val bestMatch = if (bestRankMatch != null && bestSuitMatch != null) {
            TemplateMatch(
                rank = bestRankMatch.rank,
                suit = bestSuitMatch.suit,
                confidence = (bestRankMatch.confidence + bestSuitMatch.confidence) / 2f,
                templateSource = "combined:${bestRankMatch.templateSource}+${bestSuitMatch.templateSource}"
            )
        } else {
            null
        }
        
        val overallConfidence = bestMatch?.confidence ?: 0f
        val requiresUserCorrection = overallConfidence < HIGH_CONFIDENCE_THRESHOLD
        
        Log.d(TAG, "Card recognition result: confidence=$overallConfidence, requires_correction=$requiresUserCorrection")
        
        return CardRecognitionResult(
            bestMatch = bestMatch,
            rankMatches = rankMatches,
            suitMatches = suitMatches,
            overallConfidence = overallConfidence,
            requiresUserCorrection = requiresUserCorrection
        )
    }
    
    /**
     * Learn from user correction by saving the corrected card image as a new template
     */
    fun learnFromCorrection(
        cardImage: Bitmap,
        correctRank: Rank,
        correctSuit: Suit,
        machineType: String = "unknown"
    ): Boolean {
        return try {
            Log.d(TAG, "Learning from user correction: $correctRank$correctSuit (machine: $machineType)")
            
            val cardMat = bitmapToMat(cardImage)
            
            // Save learned templates
            saveLearnedTemplate(cardMat, correctRank, null, machineType)
            saveLearnedTemplate(cardMat, null, correctSuit, machineType)
            
            // Update in-memory caches
            updateLearnedTemplateCache(cardMat, correctRank, correctSuit, machineType)
            
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to learn from correction", e)
            false
        }
    }
    
    private fun findBestRankMatches(cardMat: Mat): List<TemplateMatch> {
        val matches = mutableListOf<TemplateMatch>()
        
        // Check bootstrap rank templates
        for ((rank, template) in bootstrapRankTemplates) {
            val matchResult = performTemplateMatching(cardMat, template)
            if (matchResult.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                matches.add(TemplateMatch(
                    rank = rank,
                    confidence = matchResult.confidence,
                    templateSource = "bootstrap",
                    matchLocation = matchResult.location
                ))
            }
        }
        
        // Check learned rank templates (prioritize learned over bootstrap)
        for ((machineType, rankTemplates) in learnedRankTemplates) {
            for ((rank, template) in rankTemplates) {
                val matchResult = performTemplateMatching(cardMat, template)
                if (matchResult.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                    matches.add(TemplateMatch(
                        rank = rank,
                        confidence = matchResult.confidence * 1.1f, // Boost learned templates
                        templateSource = "learned:$machineType",
                        matchLocation = matchResult.location
                    ))
                }
            }
        }
        
        return matches.sortedByDescending { it.confidence }
    }
    
    private fun findBestSuitMatches(cardMat: Mat): List<TemplateMatch> {
        val matches = mutableListOf<TemplateMatch>()
        
        // Check bootstrap suit templates
        for ((suit, template) in bootstrapSuitTemplates) {
            val matchResult = performTemplateMatching(cardMat, template)
            if (matchResult.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                matches.add(TemplateMatch(
                    suit = suit,
                    confidence = matchResult.confidence,
                    templateSource = "bootstrap",
                    matchLocation = matchResult.location
                ))
            }
        }
        
        // Check learned suit templates (prioritize learned over bootstrap)
        for ((machineType, suitTemplates) in learnedSuitTemplates) {
            for ((suit, template) in suitTemplates) {
                val matchResult = performTemplateMatching(cardMat, template)
                if (matchResult.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                    matches.add(TemplateMatch(
                        suit = suit,
                        confidence = matchResult.confidence * 1.1f, // Boost learned templates
                        templateSource = "learned:$machineType",
                        matchLocation = matchResult.location
                    ))
                }
            }
        }
        
        return matches.sortedByDescending { it.confidence }
    }
    
    data class TemplateMatchResult(
        val confidence: Float,
        val location: Point
    )
    
    private fun performTemplateMatching(image: Mat, template: Mat): TemplateMatchResult {
        val result = Mat()
        
        try {
            // Ensure both images are in the same format
            val imageGray = Mat()
            val templateGray = Mat()
            
            if (image.channels() > 1) {
                Imgproc.cvtColor(image, imageGray, Imgproc.COLOR_BGR2GRAY)
            } else {
                image.copyTo(imageGray)
            }
            
            if (template.channels() > 1) {
                Imgproc.cvtColor(template, templateGray, Imgproc.COLOR_BGR2GRAY)
            } else {
                template.copyTo(templateGray)
            }
            
            // Perform template matching using normalized cross-correlation
            Imgproc.matchTemplate(imageGray, templateGray, result, Imgproc.TM_CCOEFF_NORMED)
            val minMaxLocResult = Core.minMaxLoc(result)
            
            val confidence = maxOf(0f, minMaxLocResult.maxVal.toFloat())
            
            return TemplateMatchResult(
                confidence = confidence,
                location = minMaxLocResult.maxLoc
            )
        } catch (e: Exception) {
            Log.w(TAG, "Template matching failed", e)
            return TemplateMatchResult(0f, Point(0.0, 0.0))
        } finally {
            result.release()
        }
    }
    
    private fun loadBootstrapTemplates() {
        Log.d(TAG, "Loading bootstrap templates...")
        
        // Load rank templates
        for (rank in Rank.values()) {
            val templatePath = "$BOOTSTRAP_PATH/$RANKS_PATH/${rank.name}$TEMPLATE_EXTENSION"
            loadTemplateFromAssets(templatePath)?.let { template ->
                bootstrapRankTemplates[rank] = template
                Log.d(TAG, "Loaded bootstrap rank template: ${rank.name}")
            }
        }
        
        // Load suit templates  
        for (suit in Suit.values()) {
            val templatePath = "$BOOTSTRAP_PATH/$SUITS_PATH/${suit.name.lowercase()}$TEMPLATE_EXTENSION"
            loadTemplateFromAssets(templatePath)?.let { template ->
                bootstrapSuitTemplates[suit] = template
                Log.d(TAG, "Loaded bootstrap suit template: ${suit.name}")
            }
        }
        
        Log.d(TAG, "Bootstrap templates loaded: ${bootstrapRankTemplates.size} ranks, ${bootstrapSuitTemplates.size} suits")
    }
    
    private fun loadTemplateFromAssets(assetPath: String): Mat? {
        return try {
            val inputStream = context.assets.open(assetPath)
            val bytes = inputStream.readBytes()
            inputStream.close()
            
            // Decode bytes to bitmap then convert to Mat
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            bitmapToMat(bitmap)
        } catch (e: IOException) {
            Log.w(TAG, "Could not load template from assets: $assetPath", e)
            null
        }
    }
    
    private fun loadLearnedTemplates() {
        Log.d(TAG, "Loading learned templates...")
        
        val learnedDir = File(context.filesDir, LEARNED_DIR)
        if (!learnedDir.exists()) {
            learnedDir.mkdirs()
            Log.d(TAG, "Created learned templates directory")
            return
        }
        
        // Load learned templates from filesystem
        for (machineTypeDir in learnedDir.listFiles() ?: emptyArray()) {
            if (machineTypeDir.isDirectory) {
                val machineType = machineTypeDir.name
                loadLearnedTemplatesForMachine(machineType)
            }
        }
        
        Log.d(TAG, "Learned templates loaded for ${learnedRankTemplates.size} machine types")
    }
    
    private fun loadLearnedTemplatesForMachine(machineType: String) {
        val machineDir = File(context.filesDir, "$LEARNED_DIR/$machineType")
        
        learnedRankTemplates[machineType] = mutableMapOf()
        learnedSuitTemplates[machineType] = mutableMapOf()
        
        // Load rank templates
        val ranksDir = File(machineDir, RANKS_PATH)
        if (ranksDir.exists()) {
            for (file in ranksDir.listFiles() ?: emptyArray()) {
                if (file.name.endsWith(TEMPLATE_EXTENSION)) {
                    val rankName = file.nameWithoutExtension
                    try {
                        val rank = Rank.valueOf(rankName)
                        val template = loadTemplateFromFile(file)
                        if (template != null) {
                            learnedRankTemplates[machineType]!![rank] = template
                            Log.d(TAG, "Loaded learned rank template: $machineType/$rankName")
                        }
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "Unknown rank in learned templates: $rankName")
                    }
                }
            }
        }
        
        // Load suit templates
        val suitsDir = File(machineDir, SUITS_PATH)
        if (suitsDir.exists()) {
            for (file in suitsDir.listFiles() ?: emptyArray()) {
                if (file.name.endsWith(TEMPLATE_EXTENSION)) {
                    val suitName = file.nameWithoutExtension.uppercase()
                    try {
                        val suit = Suit.valueOf(suitName)
                        val template = loadTemplateFromFile(file)
                        if (template != null) {
                            learnedSuitTemplates[machineType]!![suit] = template
                            Log.d(TAG, "Loaded learned suit template: $machineType/$suitName")
                        }
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "Unknown suit in learned templates: $suitName")
                    }
                }
            }
        }
    }
    
    private fun loadTemplateFromFile(file: File): Mat? {
        return try {
            val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
            bitmapToMat(bitmap)
        } catch (e: Exception) {
            Log.w(TAG, "Could not load template from file: ${file.absolutePath}", e)
            null
        }
    }
    
    private fun saveLearnedTemplate(
        cardMat: Mat,
        rank: Rank?,
        suit: Suit?,
        machineType: String
    ) {
        try {
            val machineDir = File(context.filesDir, "$LEARNED_DIR/$machineType")
            
            if (rank != null) {
                val ranksDir = File(machineDir, RANKS_PATH)
                ranksDir.mkdirs()
                val templateFile = File(ranksDir, "${rank.name}$TEMPLATE_EXTENSION")
                saveMatToFile(cardMat, templateFile)
                Log.d(TAG, "Saved learned rank template: $machineType/${rank.name}")
            }
            
            if (suit != null) {
                val suitsDir = File(machineDir, SUITS_PATH)
                suitsDir.mkdirs()
                val templateFile = File(suitsDir, "${suit.name.lowercase()}$TEMPLATE_EXTENSION")
                saveMatToFile(cardMat, templateFile)
                Log.d(TAG, "Saved learned suit template: $machineType/${suit.name}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save learned template", e)
        }
    }
    
    private fun saveMatToFile(mat: Mat, file: File) {
        val bitmap = matToBitmap(mat)
        val fos = FileOutputStream(file)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        fos.close()
    }
    
    private fun updateLearnedTemplateCache(
        cardMat: Mat,
        rank: Rank,
        suit: Suit,
        machineType: String
    ) {
        // Initialize machine type maps if needed
        if (!learnedRankTemplates.containsKey(machineType)) {
            learnedRankTemplates[machineType] = mutableMapOf()
        }
        if (!learnedSuitTemplates.containsKey(machineType)) {
            learnedSuitTemplates[machineType] = mutableMapOf()
        }
        
        // Store templates in memory cache
        learnedRankTemplates[machineType]!![rank] = cardMat.clone()
        learnedSuitTemplates[machineType]!![suit] = cardMat.clone()
        
        Log.d(TAG, "Updated learned template cache: $machineType/$rank$suit")
    }
    
    private fun bitmapToMat(bitmap: Bitmap): Mat {
        val mat = Mat(bitmap.height, bitmap.width, CvType.CV_8UC4)
        Utils.bitmapToMat(bitmap, mat)
        return mat
    }
    
    private fun matToBitmap(mat: Mat): Bitmap {
        val bitmap = Bitmap.createBitmap(mat.cols(), mat.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(mat, bitmap)
        return bitmap
    }
    
    /**
     * Get statistics about loaded templates
     */
    fun getTemplateStats(): Map<String, Any> {
        return mapOf(
            "bootstrap_ranks" to bootstrapRankTemplates.size,
            "bootstrap_suits" to bootstrapSuitTemplates.size,
            "learned_machine_types" to learnedRankTemplates.keys.size,
            "total_learned_ranks" to learnedRankTemplates.values.sumOf { it.size },
            "total_learned_suits" to learnedSuitTemplates.values.sumOf { it.size }
        )
    }
}