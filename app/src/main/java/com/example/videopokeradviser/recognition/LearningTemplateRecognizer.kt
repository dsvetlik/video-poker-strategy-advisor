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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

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
        private const val METADATA_DIR = "metadata"
        
        // Smart confidence thresholds
        private const val MIN_CONFIDENCE_THRESHOLD = 0.6f
        private const val HIGH_CONFIDENCE_THRESHOLD = 0.8f
        private const val VERY_HIGH_CONFIDENCE_THRESHOLD = 0.9f
        private const val LOW_CONFIDENCE_THRESHOLD = 0.4f
        
        // Template weighting factors
        private const val LEARNED_TEMPLATE_BOOST = 1.15f
        private const val HIGH_QUALITY_BOOST = 1.1f
        private const val RECENT_TEMPLATE_BOOST = 1.05f
        private const val HIGH_USAGE_BOOST = 1.02f
        
        // Learning validation thresholds
        private const val DUPLICATE_SIMILARITY_THRESHOLD = 0.95f
        private const val VALIDATION_CONFIDENCE_THRESHOLD = 0.7f
        private const val MIN_TEMPLATE_VALIDATION_TESTS = 3
        
        // Machine detection parameters
        private const val BRIGHTNESS_IGT_THRESHOLD = 180
        private const val BRIGHTNESS_ARISTOCRAT_THRESHOLD = 120
        private const val BRIGHTNESS_WMS_THRESHOLD = 80
        
        // Template file extensions
        private const val TEMPLATE_EXTENSION = ".png"
        private const val METADATA_EXTENSION = ".json"
        
        // Date format for metadata
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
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
    
    @Serializable
    data class TemplateMetadata(
        val machineType: String,
        val manufacturer: String = "unknown",
        val machineModel: String = "unknown",
        val cardType: String, // "rank" or "suit"
        val cardValue: String, // rank name or suit name
        val dateCreated: String,
        val accuracyScore: Float = 0f,
        val usageCount: Int = 0,
        val lastUsed: String = "",
        val templateHash: String = "",
        val quality: String = "unknown" // "high", "medium", "low", "unknown"
    )
    
    // Template caches
    private val bootstrapRankTemplates = mutableMapOf<Rank, Mat>()
    private val bootstrapSuitTemplates = mutableMapOf<Suit, Mat>()
    private val learnedRankTemplates = mutableMapOf<String, MutableMap<Rank, Mat>>() // machine_type -> rank -> template
    private val learnedSuitTemplates = mutableMapOf<String, MutableMap<Suit, Mat>>() // machine_type -> suit -> template
    
    // Template metadata storage
    private val templateMetadata = mutableMapOf<String, TemplateMetadata>() // "machine_type/card_type/card_value" -> metadata
    
    init {
        loadBootstrapTemplates()
        loadLearnedTemplates()
        loadTemplateMetadata()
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
        val requiresUserCorrection = shouldTriggerUserCorrection(overallConfidence, rankMatches, suitMatches)
        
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
        machineType: String = "unknown",
        manufacturer: String = "unknown",
        machineModel: String = "unknown"
    ): Boolean {
        return try {
            Log.d(TAG, "Learning from user correction: $correctRank$correctSuit (machine: $machineType)")
            
            val cardMat = bitmapToMat(cardImage)
            
            // Validate template quality before learning
            if (!validateNewTemplate(cardMat, correctRank, correctSuit, machineType)) {
                Log.w(TAG, "Template validation failed, not learning from this correction")
                return false
            }
            
            // Check for duplicates before saving
            if (isDuplicateTemplate(cardMat, correctRank, correctSuit, machineType)) {
                Log.d(TAG, "Template is duplicate, updating existing metadata instead")
                updateExistingTemplateMetadata(correctRank, correctSuit, machineType)
                return true
            }
            
            // Generate template hash for duplicate detection
            val templateHash = generateTemplateHash(cardMat)
            val currentTime = dateFormat.format(Date())
            
            // Create metadata for rank template
            val rankMetadata = TemplateMetadata(
                machineType = machineType,
                manufacturer = manufacturer,
                machineModel = machineModel,
                cardType = "rank",
                cardValue = correctRank.name,
                dateCreated = currentTime,
                accuracyScore = 1.0f, // Start with high confidence since user provided
                usageCount = 1,
                lastUsed = currentTime,
                templateHash = templateHash,
                quality = assessTemplateQuality(cardMat)
            )
            
            // Create metadata for suit template
            val suitMetadata = TemplateMetadata(
                machineType = machineType,
                manufacturer = manufacturer,
                machineModel = machineModel,
                cardType = "suit",
                cardValue = correctSuit.name,
                dateCreated = currentTime,
                accuracyScore = 1.0f,
                usageCount = 1,
                lastUsed = currentTime,
                templateHash = templateHash,
                quality = assessTemplateQuality(cardMat)
            )
            
            // Save learned templates and metadata
            saveLearnedTemplate(cardMat, correctRank, null, machineType)
            saveLearnedTemplate(cardMat, null, correctSuit, machineType)
            saveTemplateMetadata(rankMetadata)
            saveTemplateMetadata(suitMetadata)
            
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
                    val weightedConfidence = applyTemplateWeighting(
                        matchResult.confidence, 
                        machineType, 
                        "rank", 
                        rank.name
                    )
                    matches.add(TemplateMatch(
                        rank = rank,
                        confidence = weightedConfidence,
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
                    val weightedConfidence = applyTemplateWeighting(
                        matchResult.confidence, 
                        machineType, 
                        "suit", 
                        suit.name
                    )
                    matches.add(TemplateMatch(
                        suit = suit,
                        confidence = weightedConfidence,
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
    
    /**
     * Check if a template is a duplicate of an existing template
     */
    private fun isDuplicateTemplate(
        newTemplate: Mat,
        rank: Rank,
        suit: Suit,
        machineType: String
    ): Boolean {
        // Check against existing learned templates for this machine type
        learnedRankTemplates[machineType]?.get(rank)?.let { existingTemplate ->
            val similarity = calculateTemplateSimilarity(newTemplate, existingTemplate)
            if (similarity >= DUPLICATE_SIMILARITY_THRESHOLD) {
                Log.d(TAG, "Found duplicate rank template with similarity: $similarity")
                return true
            }
        }
        
        learnedSuitTemplates[machineType]?.get(suit)?.let { existingTemplate ->
            val similarity = calculateTemplateSimilarity(newTemplate, existingTemplate)
            if (similarity >= DUPLICATE_SIMILARITY_THRESHOLD) {
                Log.d(TAG, "Found duplicate suit template with similarity: $similarity")
                return true
            }
        }
        
        return false
    }
    
    /**
     * Calculate similarity between two templates using normalized cross-correlation
     */
    private fun calculateTemplateSimilarity(template1: Mat, template2: Mat): Float {
        return try {
            val result = Mat()
            Imgproc.matchTemplate(template1, template2, result, Imgproc.TM_CCOEFF_NORMED)
            val minMaxLoc = Core.minMaxLoc(result)
            maxOf(0f, minMaxLoc.maxVal.toFloat())
        } catch (e: Exception) {
            Log.w(TAG, "Failed to calculate template similarity", e)
            0f
        }
    }
    
    /**
     * Generate a hash for template duplicate detection
     */
    private fun generateTemplateHash(template: Mat): String {
        return try {
            val data = ByteArray(template.total().toInt() * template.elemSize().toInt())
            template.get(0, 0, data)
            data.hashCode().toString()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to generate template hash", e)
            "unknown"
        }
    }
    
    /**
     * Assess the quality of a template based on image characteristics
     */
    private fun assessTemplateQuality(template: Mat): String {
        return try {
            // Convert to grayscale for analysis
            val gray = Mat()
            if (template.channels() > 1) {
                Imgproc.cvtColor(template, gray, Imgproc.COLOR_BGR2GRAY)
            } else {
                template.copyTo(gray)
            }
            
            // Calculate basic quality metrics
            val mean = Core.mean(gray)
            val stdDev = org.opencv.core.MatOfDouble()
            val meanMat = org.opencv.core.MatOfDouble()
            Core.meanStdDev(gray, meanMat, stdDev)
            
            val variance = stdDev.get(0, 0)[0]
            
            // Simple quality assessment based on contrast and clarity
            when {
                variance > 50 && mean.`val`[0] > 50 && mean.`val`[0] < 200 -> "high"
                variance > 30 -> "medium"
                else -> "low"
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to assess template quality", e)
            "unknown"
        }
    }
    
    /**
     * Update metadata for existing template (when duplicate is found)
     */
    private fun updateExistingTemplateMetadata(rank: Rank, suit: Suit, machineType: String) {
        val currentTime = dateFormat.format(Date())
        
        // Update rank metadata
        val rankKey = "$machineType/rank/${rank.name}"
        templateMetadata[rankKey]?.let { metadata ->
            val updatedMetadata = metadata.copy(
                usageCount = metadata.usageCount + 1,
                lastUsed = currentTime,
                accuracyScore = minOf(1.0f, metadata.accuracyScore + 0.1f) // Improve accuracy score gradually
            )
            templateMetadata[rankKey] = updatedMetadata
            saveTemplateMetadata(updatedMetadata)
        }
        
        // Update suit metadata
        val suitKey = "$machineType/suit/${suit.name}"
        templateMetadata[suitKey]?.let { metadata ->
            val updatedMetadata = metadata.copy(
                usageCount = metadata.usageCount + 1,
                lastUsed = currentTime,
                accuracyScore = (metadata.accuracyScore + 1.0f) / 2f
            )
            templateMetadata[suitKey] = updatedMetadata
            saveTemplateMetadata(updatedMetadata)
        }
    }
    
    /**
     * Save template metadata to filesystem
     */
    private fun saveTemplateMetadata(metadata: TemplateMetadata) {
        try {
            val metadataDir = File(context.filesDir, "$LEARNED_DIR/${metadata.machineType}/$METADATA_DIR")
            metadataDir.mkdirs()
            
            val fileName = "${metadata.cardType}_${metadata.cardValue}$METADATA_EXTENSION"
            val metadataFile = File(metadataDir, fileName)
            
            val json = Json.encodeToString(metadata)
            metadataFile.writeText(json)
            
            // Update in-memory cache
            val key = "${metadata.machineType}/${metadata.cardType}/${metadata.cardValue}"
            templateMetadata[key] = metadata
            
            Log.d(TAG, "Saved template metadata: $key")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save template metadata", e)
        }
    }
    
    /**
     * Load all template metadata from filesystem
     */
    private fun loadTemplateMetadata() {
        Log.d(TAG, "Loading template metadata...")
        
        val learnedDir = File(context.filesDir, LEARNED_DIR)
        if (!learnedDir.exists()) {
            return
        }
        
        for (machineTypeDir in learnedDir.listFiles() ?: emptyArray()) {
            if (machineTypeDir.isDirectory) {
                val machineType = machineTypeDir.name
                val metadataDir = File(machineTypeDir, METADATA_DIR)
                
                if (metadataDir.exists()) {
                    for (metadataFile in metadataDir.listFiles() ?: emptyArray()) {
                        if (metadataFile.name.endsWith(METADATA_EXTENSION)) {
                            try {
                                val json = metadataFile.readText()
                                val metadata = Json.decodeFromString<TemplateMetadata>(json)
                                val key = "${metadata.machineType}/${metadata.cardType}/${metadata.cardValue}"
                                templateMetadata[key] = metadata
                                Log.d(TAG, "Loaded template metadata: $key")
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to load metadata file: ${metadataFile.name}", e)
                            }
                        }
                    }
                }
            }
        }
        
        Log.d(TAG, "Template metadata loaded: ${templateMetadata.size} entries")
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
        val machineTypeStats = mutableMapOf<String, Any>()
        for ((machineType, templates) in learnedRankTemplates) {
            val suitTemplates = learnedSuitTemplates[machineType] ?: emptyMap()
            machineTypeStats[machineType] = mapOf(
                "ranks" to templates.size,
                "suits" to suitTemplates.size,
                "total_templates" to (templates.size + suitTemplates.size)
            )
        }
        
        return mapOf(
            "bootstrap_ranks" to bootstrapRankTemplates.size,
            "bootstrap_suits" to bootstrapSuitTemplates.size,
            "learned_machine_types" to learnedRankTemplates.keys.size,
            "total_learned_ranks" to learnedRankTemplates.values.sumOf { it.size },
            "total_learned_suits" to learnedSuitTemplates.values.sumOf { it.size },
            "total_metadata_entries" to templateMetadata.size,
            "machine_type_breakdown" to machineTypeStats,
            "high_quality_templates" to templateMetadata.values.count { it.quality == "high" },
            "medium_quality_templates" to templateMetadata.values.count { it.quality == "medium" },
            "low_quality_templates" to templateMetadata.values.count { it.quality == "low" }
        )
    }
    
    /**
     * Get detailed metadata for a specific template
     */
    fun getTemplateMetadata(machineType: String, cardType: String, cardValue: String): TemplateMetadata? {
        val key = "$machineType/$cardType/$cardValue"
        return templateMetadata[key]
    }
    
    /**
     * Get all machine types that have learned templates
     */
    fun getLearnedMachineTypes(): List<String> {
        return learnedRankTemplates.keys.toList()
    }
    
    /**
     * Smart confidence threshold system for determining when to trigger user corrections
     */
    private fun shouldTriggerUserCorrection(
        overallConfidence: Float,
        rankMatches: List<TemplateMatch>,
        suitMatches: List<TemplateMatch>
    ): Boolean {
        // Very high confidence - never trigger correction
        if (overallConfidence >= VERY_HIGH_CONFIDENCE_THRESHOLD) {
            return false
        }
        
        // Very low confidence - always trigger correction
        if (overallConfidence <= LOW_CONFIDENCE_THRESHOLD) {
            return true
        }
        
        // Medium confidence - use additional heuristics
        if (overallConfidence < HIGH_CONFIDENCE_THRESHOLD) {
            // Check if there are multiple close matches (ambiguous recognition)
            val hasAmbiguousRanks = rankMatches.size > 1 && 
                rankMatches.take(2).let { it[1].confidence / it[0].confidence > 0.8f }
            val hasAmbiguousSuits = suitMatches.size > 1 && 
                suitMatches.take(2).let { it[1].confidence / it[0].confidence > 0.8f }
            
            // Trigger correction if recognition is ambiguous
            return hasAmbiguousRanks || hasAmbiguousSuits
        }
        
        return false
    }
    
    /**
     * Apply intelligent template weighting based on quality, recency, and usage
     */
    private fun applyTemplateWeighting(
        baseConfidence: Float,
        machineType: String,
        cardType: String,
        cardValue: String
    ): Float {
        val metadataKey = "$machineType/$cardType/$cardValue"
        val metadata = templateMetadata[metadataKey]
        
        var weightedConfidence = baseConfidence * LEARNED_TEMPLATE_BOOST
        
        if (metadata != null) {
            // Boost high-quality templates
            if (metadata.quality == "high") {
                weightedConfidence *= HIGH_QUALITY_BOOST
            }
            
            // Boost recently used templates (within last 7 days)
            val daysSinceLastUse = try {
                val lastUsedDate = dateFormat.parse(metadata.lastUsed)
                val daysDiff = (Date().time - lastUsedDate.time) / (1000 * 60 * 60 * 24)
                daysDiff
            } catch (e: Exception) {
                Long.MAX_VALUE
            }
            
            if (daysSinceLastUse <= 7) {
                weightedConfidence *= RECENT_TEMPLATE_BOOST
            }
            
            // Boost frequently used templates (usage count > 5)
            if (metadata.usageCount > 5) {
                weightedConfidence *= HIGH_USAGE_BOOST
            }
            
            // Apply accuracy score weighting
            weightedConfidence *= (0.8f + (metadata.accuracyScore * 0.2f))
        }
        
        return minOf(1.0f, weightedConfidence) // Cap at 1.0
    }
    
    /**
     * Validate new templates before accepting them for learning
     */
    private fun validateNewTemplate(
        newTemplate: Mat,
        rank: Rank,
        suit: Suit,
        machineType: String
    ): Boolean {
        try {
            // Basic quality checks
            val quality = assessTemplateQuality(newTemplate)
            if (quality == "low") {
                Log.d(TAG, "Template validation failed: low quality")
                return false
            }
            
            // Test against existing bootstrap templates for consistency
            val rankValidation = validateAgainstBootstrap(newTemplate, rank, true)
            val suitValidation = validateAgainstBootstrap(newTemplate, suit, false)
            
            // Require reasonable similarity to bootstrap templates
            if (rankValidation < 0.3f && suitValidation < 0.3f) {
                Log.d(TAG, "Template validation failed: too different from bootstrap templates")
                return false
            }
            
            // Test against existing learned templates for this machine type
            if (hasLearnedTemplatesForMachine(machineType)) {
                val machineConsistency = validateAgainstMachineTemplates(newTemplate, rank, suit, machineType)
                if (machineConsistency < 0.4f) {
                    Log.d(TAG, "Template validation failed: inconsistent with machine templates")
                    return false
                }
            }
            
            Log.d(TAG, "Template validation passed for $rank$suit on $machineType")
            return true
            
        } catch (e: Exception) {
            Log.w(TAG, "Template validation error", e)
            return false
        }
    }
    
    /**
     * Validate template against bootstrap templates
     */
    private fun validateAgainstBootstrap(template: Mat, cardElement: Any, isRank: Boolean): Float {
        return try {
            val bootstrapTemplates = if (isRank) {
                bootstrapRankTemplates
            } else {
                bootstrapSuitTemplates
            }
            
            val targetTemplate = bootstrapTemplates[cardElement]
            if (targetTemplate != null) {
                calculateTemplateSimilarity(template, targetTemplate)
            } else {
                0.0f
            }
        } catch (e: Exception) {
            0.0f
        }
    }
    
    /**
     * Validate template against existing machine-specific templates
     */
    private fun validateAgainstMachineTemplates(
        template: Mat,
        rank: Rank,
        suit: Suit,
        machineType: String
    ): Float {
        return try {
            val rankTemplates = learnedRankTemplates[machineType]
            val suitTemplates = learnedSuitTemplates[machineType]
            
            var maxSimilarity = 0f
            var testCount = 0
            
            // Test against other rank templates for this machine
            rankTemplates?.forEach { (_, existingTemplate) ->
                if (testCount < MIN_TEMPLATE_VALIDATION_TESTS) {
                    val similarity = calculateTemplateSimilarity(template, existingTemplate)
                    maxSimilarity = maxOf(maxSimilarity, similarity)
                    testCount++
                }
            }
            
            // Test against other suit templates for this machine
            suitTemplates?.forEach { (_, existingTemplate) ->
                if (testCount < MIN_TEMPLATE_VALIDATION_TESTS) {
                    val similarity = calculateTemplateSimilarity(template, existingTemplate)
                    maxSimilarity = maxOf(maxSimilarity, similarity)
                    testCount++
                }
            }
            
            maxSimilarity
        } catch (e: Exception) {
            0.0f
        }
    }
    
    /**
     * Check if machine type has learned templates
     */
    private fun hasLearnedTemplatesForMachine(machineType: String): Boolean {
        val rankTemplates = learnedRankTemplates[machineType]?.size ?: 0
        val suitTemplates = learnedSuitTemplates[machineType]?.size ?: 0
        return (rankTemplates + suitTemplates) > 0
    }
    
    /**
     * Enhanced machine manufacturer detection with multiple visual characteristics
     */
    fun detectMachineManufacturer(cardImage: Bitmap): String {
        return try {
            val cardMat = bitmapToMat(cardImage)
            
            // Convert to grayscale for analysis
            val gray = Mat()
            if (cardMat.channels() > 1) {
                Imgproc.cvtColor(cardMat, gray, Imgproc.COLOR_BGR2GRAY)
            } else {
                cardMat.copyTo(gray)
            }
            
            // Analyze multiple visual characteristics
            val mean = Core.mean(gray)
            val brightness = mean.`val`[0]
            
            val stdDev = org.opencv.core.MatOfDouble()
            val meanMat = org.opencv.core.MatOfDouble()
            Core.meanStdDev(gray, meanMat, stdDev)
            val contrast = stdDev.get(0, 0)[0]
            
            // Enhanced heuristics based on brightness and contrast patterns
            when {
                brightness > BRIGHTNESS_IGT_THRESHOLD && contrast > 40 -> "IGT"
                brightness > BRIGHTNESS_ARISTOCRAT_THRESHOLD && contrast > 30 -> "Aristocrat" 
                brightness > BRIGHTNESS_WMS_THRESHOLD -> "WMS"
                contrast > 50 -> "Bally" // High contrast displays
                else -> "unknown"
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to detect machine manufacturer", e)
            "unknown"
        }
    }
    
    /**
     * Generate a suggested machine type based on visual analysis
     */
    fun suggestMachineType(cardImage: Bitmap): Pair<String, String> {
        val manufacturer = detectMachineManufacturer(cardImage)
        
        // Generate a more specific machine type based on manufacturer
        val machineType = when (manufacturer) {
            "IGT" -> "IGT-VideoPoker"
            "Aristocrat" -> "Aristocrat-VideoPoker"
            "WMS" -> "WMS-VideoPoker"
            else -> "unknown"
        }
        
        return Pair(manufacturer, machineType)
    }
    
    /**
     * Get smart learning recommendations based on current template library status
     */
    fun getSmartLearningRecommendations(): Map<String, Any> {
        val recommendations = mutableListOf<String>()
        val priorityCards = mutableListOf<String>()
        
        // Analyze template coverage gaps
        for (machineType in getLearnedMachineTypes()) {
            val progress = getLearningProgress(machineType)
            val missingRanks = progress["missing_ranks"] as? Set<*> ?: emptySet<Any>()
            val missingSuits = progress["missing_suits"] as? Set<*> ?: emptySet<Any>()
            
            // Prioritize commonly confused cards
            val commonlyConfusedRanks = setOf("ACE", "FOUR", "EIGHT", "THREE")
            val commonlyConfusedSuits = setOf("SPADES", "CLUBS")
            
            for (rank in missingRanks) {
                if (rank.toString() in commonlyConfusedRanks) {
                    priorityCards.add("$machineType: $rank (commonly confused)")
                } else {
                    recommendations.add("Learn $rank rank for $machineType")
                }
            }
            
            for (suit in missingSuits) {
                if (suit.toString() in commonlyConfusedSuits) {
                    priorityCards.add("$machineType: $suit (commonly confused)")
                } else {
                    recommendations.add("Learn $suit suit for $machineType")
                }
            }
        }
        
        return mapOf(
            "priority_learning" to priorityCards,
            "general_recommendations" to recommendations,
            "total_machine_types" to getLearnedMachineTypes().size,
            "overall_coverage" to calculateOverallCoverage()
        )
    }
    
    /**
     * Calculate overall template coverage across all machine types
     */
    private fun calculateOverallCoverage(): Float {
        val machineTypes = getLearnedMachineTypes()
        if (machineTypes.isEmpty()) return 0f
        
        val totalProgress = machineTypes.sumOf { machineType ->
            val progress = getLearningProgress(machineType)
            progress["overall_progress_percent"] as? Double ?: 0.0
        }
        
        return (totalProgress / machineTypes.size).toFloat()
    }
    
    /**
     * Get adaptive confidence thresholds based on template library maturity
     */
    fun getAdaptiveThresholds(machineType: String): Map<String, Float> {
        val progress = getLearningProgress(machineType)
        val overallProgress = progress["overall_progress_percent"] as? Double ?: 0.0
        val averageAccuracy = progress["average_accuracy"] as? Double ?: 0.0
        
        // Lower thresholds for mature template libraries
        val maturityFactor = (overallProgress / 100.0).toFloat()
        val accuracyFactor = averageAccuracy.toFloat()
        
        val adaptiveHighThreshold = HIGH_CONFIDENCE_THRESHOLD - (maturityFactor * 0.1f) - (accuracyFactor * 0.05f)
        val adaptiveMinThreshold = MIN_CONFIDENCE_THRESHOLD - (maturityFactor * 0.05f)
        
        return mapOf(
            "min_threshold" to maxOf(0.4f, adaptiveMinThreshold),
            "high_threshold" to maxOf(0.7f, adaptiveHighThreshold),
            "maturity_factor" to maturityFactor,
            "accuracy_factor" to accuracyFactor
        )
    }
    
    /**
     * Organize templates by manufacturer hierarchy
     */
    fun getTemplatesByManufacturer(): Map<String, Map<String, Map<String, Int>>> {
        val organizationMap = mutableMapOf<String, MutableMap<String, MutableMap<String, Int>>>()
        
        for ((key, metadata) in templateMetadata) {
            val manufacturer = metadata.manufacturer
            val machineType = metadata.machineType
            val cardType = metadata.cardType
            
            if (!organizationMap.containsKey(manufacturer)) {
                organizationMap[manufacturer] = mutableMapOf()
            }
            if (!organizationMap[manufacturer]!!.containsKey(machineType)) {
                organizationMap[manufacturer]!![machineType] = mutableMapOf()
            }
            if (!organizationMap[manufacturer]!![machineType]!!.containsKey(cardType)) {
                organizationMap[manufacturer]!![machineType]!![cardType] = 0
            }
            
            organizationMap[manufacturer]!![machineType]!![cardType] = 
                organizationMap[manufacturer]!![machineType]!![cardType]!! + 1
        }
        
        return organizationMap
    }
    
    /**
     * Get learning progress for a specific machine type
     */
    fun getLearningProgress(machineType: String): Map<String, Any> {
        val rankTemplates = learnedRankTemplates[machineType] ?: emptyMap()
        val suitTemplates = learnedSuitTemplates[machineType] ?: emptyMap()
        
        val totalPossibleRanks = Rank.values().size
        val totalPossibleSuits = Suit.values().size
        val learnedRanks = rankTemplates.size
        val learnedSuits = suitTemplates.size
        
        val rankProgress = (learnedRanks.toFloat() / totalPossibleRanks) * 100
        val suitProgress = (learnedSuits.toFloat() / totalPossibleSuits) * 100
        val overallProgress = ((learnedRanks + learnedSuits).toFloat() / (totalPossibleRanks + totalPossibleSuits)) * 100
        
        // Calculate average quality and usage statistics for this machine type
        val machineMetadata = templateMetadata.values.filter { it.machineType == machineType }
        val highQualityCount = machineMetadata.count { it.quality == "high" }
        val averageAccuracy = if (machineMetadata.isNotEmpty()) {
            machineMetadata.map { it.accuracyScore }.average()
        } else {
            0.0
        }
        
        val totalUsageCount = machineMetadata.sumOf { it.usageCount }
        val averageUsage = if (machineMetadata.isNotEmpty()) {
            totalUsageCount.toDouble() / machineMetadata.size
        } else {
            0.0
        }
        
        // Calculate template freshness (how recently templates were used)
        val recentTemplates = machineMetadata.count { metadata ->
            try {
                val lastUsedDate = dateFormat.parse(metadata.lastUsed)
                val daysSince = (Date().time - lastUsedDate.time) / (1000 * 60 * 60 * 24)
                daysSince <= 7
            } catch (e: Exception) {
                false
            }
        }
        
        return mapOf(
            "machine_type" to machineType,
            "learned_ranks" to learnedRanks,
            "learned_suits" to learnedSuits,
            "total_templates" to (learnedRanks + learnedSuits),
            "rank_progress_percent" to rankProgress,
            "suit_progress_percent" to suitProgress,
            "overall_progress_percent" to overallProgress,
            "high_quality_templates" to highQualityCount,
            "average_accuracy" to averageAccuracy,
            "average_usage" to averageUsage,
            "recent_templates" to recentTemplates,
            "template_freshness_percent" to if (machineMetadata.isNotEmpty()) {
                (recentTemplates.toFloat() / machineMetadata.size) * 100
            } else 0f,
            "missing_ranks" to (Rank.values().toSet() - rankTemplates.keys),
            "missing_suits" to (Suit.values().toSet() - suitTemplates.keys)
        )
    }
}