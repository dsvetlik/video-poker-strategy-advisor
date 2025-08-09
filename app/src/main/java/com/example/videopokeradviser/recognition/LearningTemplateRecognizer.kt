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
import kotlin.math.min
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
        private const val MIN_CONFIDENCE_THRESHOLD = 0.7f // Raised from 0.4f to eliminate false matches
        private const val HIGH_CONFIDENCE_THRESHOLD = 0.8f
        private const val VERY_HIGH_CONFIDENCE_THRESHOLD = 0.9f
        private const val LOW_CONFIDENCE_THRESHOLD = 0.7f // Raised from 0.4f
        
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
        val matchLocation: Point? = null,
        val matchingMethod: String = "", // Which OpenCV method was used
        val templatePath: String = "", // Path to matched template for debugging
        val debugInfo: Map<String, Any> = emptyMap() // Additional debug information
    )
    
    data class CardRecognitionResult(
        val bestMatch: TemplateMatch?,
        val rankMatches: List<TemplateMatch>,
        val suitMatches: List<TemplateMatch>,
        val overallConfidence: Float,
        val requiresUserCorrection: Boolean,
        val debugInfo: Map<String, Any> = emptyMap() // Debug information for UI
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
    private val learnedCardTemplates = mutableMapOf<String, MutableMap<String, Mat>>() // machine_type -> cardKey -> template
    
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
        Log.d(TAG, "=== STARTING CARD RECOGNITION ===")
        Log.d(TAG, "Input image: ${cardImage.width}x${cardImage.height}")
        
        val cardMat = bitmapToMat(cardImage)
        Log.d(TAG, "Converted to Mat: ${cardMat.size().width}x${cardMat.size().height}")
        
        // First try full card template matching
        Log.d(TAG, "Finding full card matches...")
        val cardMatch = findBestCardMatch(cardMat)
        
        if (cardMatch != null) {
            val requiresUserCorrection = shouldTriggerUserCorrection(cardMatch.confidence, emptyList(), emptyList())
            
            Log.d(TAG, "Full card match: ${cardMatch.rank}${cardMatch.suit} (confidence: ${String.format("%.2f", cardMatch.confidence)})")
            Log.d(TAG, "=== RECOGNITION RESULT: ${cardMatch.rank}${cardMatch.suit} (confidence: ${String.format("%.2f", cardMatch.confidence)}, needs_correction: $requiresUserCorrection) ===")
            
            val debugInfo = mapOf(
                "recognition_type" to "full_card_match",
                "template_source" to cardMatch.templateSource,
                "matching_method" to cardMatch.matchingMethod,
                "template_path" to cardMatch.templatePath,
                "all_method_results" to (cardMatch.debugInfo["all_results"] ?: emptyMap<String, Float>()),
                "learned_templates_count" to learnedCardTemplates.values.sumOf { it.size },
                "bootstrap_templates_count" to (bootstrapRankTemplates.size + bootstrapSuitTemplates.size)
            )
            
            cardMat.release()
            return CardRecognitionResult(
                bestMatch = cardMatch,
                rankMatches = emptyList(),
                suitMatches = emptyList(),
                overallConfidence = cardMatch.confidence,
                requiresUserCorrection = requiresUserCorrection,
                debugInfo = debugInfo
            )
        }
        
        // Fallback to separate rank+suit matching for bootstrap templates
        Log.d(TAG, "Full card match failed, falling back to rank+suit matching...")
        val rankMatches = findBestRankMatches(cardMat)
        Log.d(TAG, "Found ${rankMatches.size} rank matches: ${rankMatches.take(3).map { "${it.rank}(${String.format("%.2f", it.confidence)})" }}")
        
        val suitMatches = findBestSuitMatches(cardMat)
        Log.d(TAG, "Found ${suitMatches.size} suit matches: ${suitMatches.take(3).map { "${it.suit}(${String.format("%.2f", it.confidence)})" }}")
        
        val bestRankMatch = rankMatches.firstOrNull()
        val bestSuitMatch = suitMatches.firstOrNull()
        
        val bestMatch = if (bestRankMatch != null && bestSuitMatch != null) {
            val avgConfidence = (bestRankMatch.confidence + bestSuitMatch.confidence) / 2f
            Log.d(TAG, "Bootstrap fallback: ${bestRankMatch.rank}${bestSuitMatch.suit} (avg confidence: ${String.format("%.2f", avgConfidence)})")
            TemplateMatch(
                rank = bestRankMatch.rank,
                suit = bestSuitMatch.suit,
                confidence = avgConfidence,
                templateSource = "bootstrap:${bestRankMatch.templateSource}+${bestSuitMatch.templateSource}"
            )
        } else {
            Log.w(TAG, "No complete match found")
            null
        }
        
        val overallConfidence = bestMatch?.confidence ?: 0f
        val requiresUserCorrection = shouldTriggerUserCorrection(overallConfidence, rankMatches, suitMatches)
        
        Log.d(TAG, "=== RECOGNITION RESULT: ${bestMatch?.rank}${bestMatch?.suit} (confidence: ${String.format("%.2f", overallConfidence)}, needs_correction: $requiresUserCorrection) ===")
        
        val debugInfo = mapOf(
            "recognition_type" to "bootstrap_fallback",
            "template_source" to (bestMatch?.templateSource ?: "none"),
            "rank_matches_count" to rankMatches.size,
            "suit_matches_count" to suitMatches.size,
            "learned_templates_count" to learnedCardTemplates.values.sumOf { it.size },
            "bootstrap_templates_count" to (bootstrapRankTemplates.size + bootstrapSuitTemplates.size)
        )
        
        cardMat.release()
        return CardRecognitionResult(
            bestMatch = bestMatch,
            rankMatches = rankMatches,
            suitMatches = suitMatches,
            overallConfidence = overallConfidence,
            requiresUserCorrection = requiresUserCorrection,
            debugInfo = debugInfo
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
            Log.d(TAG, "Card image size: ${cardImage.width}x${cardImage.height}")
            
            val cardMat = bitmapToMat(cardImage)
            Log.d(TAG, "Converted to Mat: ${cardMat.rows()}x${cardMat.cols()} channels=${cardMat.channels()}")
            
            // Validate template quality before learning
            val validationResult = validateNewTemplate(cardMat, correctRank, correctSuit, machineType)
            Log.d(TAG, "Template validation result: $validationResult")
            
            if (!validationResult) {
                Log.w(TAG, "Template validation failed for $correctRank$correctSuit - this should not happen for clear cards!")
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
            
            // Create metadata for full card template
            val cardKey = "${correctRank.name}_${correctSuit.name}"
            val cardMetadata = TemplateMetadata(
                machineType = machineType,
                manufacturer = manufacturer,
                machineModel = machineModel,
                cardType = "card",
                cardValue = cardKey,
                dateCreated = currentTime,
                accuracyScore = 1.0f, // Start with high confidence since user provided
                usageCount = 1,
                lastUsed = currentTime,
                templateHash = templateHash,
                quality = assessTemplateQuality(cardMat)
            )
            
            // Save learned template and metadata
            saveLearnedTemplate(cardMat, correctRank, correctSuit, machineType)
            saveTemplateMetadata(cardMetadata)
            
            // Update in-memory caches
            updateLearnedTemplateCache(cardMat, correctRank, correctSuit, machineType)
            
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to learn from correction", e)
            false
        }
    }
    
    private fun findBestCardMatch(cardMat: Mat): TemplateMatch? {
        Log.d(TAG, "=== LEARNED TEMPLATE MATCHING DEBUG ===")
        Log.d(TAG, "Available machine types: ${learnedCardTemplates.keys}")
        Log.d(TAG, "Total learned templates: ${learnedCardTemplates.values.sumOf { it.size }}")
        Log.d(TAG, "MIN_CONFIDENCE_THRESHOLD: $MIN_CONFIDENCE_THRESHOLD")
        
        var bestMatch: TemplateMatch? = null
        var bestConfidence = 0f
        var totalTemplatesChecked = 0
        var templatesAboveThreshold = 0
        
        // Check learned full card templates
        for ((machineType, cardTemplates) in learnedCardTemplates) {
            Log.d(TAG, "Checking machine type: $machineType (${cardTemplates.size} templates)")
            
            for ((cardKey, template) in cardTemplates) {
                totalTemplatesChecked++
                Log.d(TAG, "Testing template: $machineType/$cardKey (template size: ${template.rows()}x${template.cols()})")
                
                val matchResult = performTemplateMatching(cardMat, template)
                Log.d(TAG, "  Raw confidence: ${String.format("%.3f", matchResult.confidence)} (threshold: $MIN_CONFIDENCE_THRESHOLD)")
                
                if (matchResult.confidence >= MIN_CONFIDENCE_THRESHOLD) {
                    templatesAboveThreshold++
                    val weightedConfidence = applyCardTemplateWeighting(
                        matchResult.confidence,
                        machineType,
                        cardKey
                    )
                    
                    Log.d(TAG, "  ✓ ABOVE THRESHOLD - Weighted confidence: ${String.format("%.3f", weightedConfidence)}")
                    
                    if (weightedConfidence > bestConfidence) {
                        val parts = cardKey.split("_")
                        if (parts.size == 2) {
                            try {
                                val rank = Rank.valueOf(parts[0])
                                val suit = Suit.valueOf(parts[1])
                                bestMatch = TemplateMatch(
                                    rank = rank,
                                    suit = suit,
                                    confidence = weightedConfidence,
                                    templateSource = "learned:$machineType",
                                    matchLocation = matchResult.location,
                                    matchingMethod = "CCOEFF_NORMED", // Will be updated with detailed results
                                    templatePath = "learned/$machineType/cards/$cardKey.png",
                                    debugInfo = mapOf(
                                        "base_confidence" to matchResult.confidence,
                                        "weighted_confidence" to weightedConfidence,
                                        "template_key" to cardKey,
                                        "machine_type" to machineType
                                    )
                                )
                                bestConfidence = weightedConfidence
                                Log.d(TAG, "  🎯 NEW BEST MATCH: $rank$suit (confidence: ${String.format("%.3f", weightedConfidence)})")
                            } catch (e: Exception) {
                                Log.w(TAG, "  ❌ Failed to parse card key: $cardKey", e)
                            }
                        } else {
                            Log.w(TAG, "  ❌ Invalid card key format: $cardKey")
                        }
                    } else {
                        Log.d(TAG, "  ⚠️ Above threshold but not better than current best (${String.format("%.3f", bestConfidence)})")
                    }
                } else {
                    Log.d(TAG, "  ❌ BELOW THRESHOLD - confidence ${String.format("%.3f", matchResult.confidence)} < $MIN_CONFIDENCE_THRESHOLD")
                }
            }
        }
        
        Log.d(TAG, "=== LEARNED TEMPLATE MATCHING SUMMARY ===")
        Log.d(TAG, "Templates checked: $totalTemplatesChecked")
        Log.d(TAG, "Templates above threshold: $templatesAboveThreshold")
        Log.d(TAG, "Best match: ${bestMatch?.rank}${bestMatch?.suit} (confidence: ${String.format("%.3f", bestConfidence)})")
        Log.d(TAG, "Final result: ${if (bestMatch != null) "SUCCESS" else "NO MATCH FOUND"}")
        
        return bestMatch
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
        
        // Note: Learned rank templates replaced by full card templates
        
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
        
        // Note: Learned suit templates replaced by full card templates
        
        return matches.sortedByDescending { it.confidence }
    }
    
    data class TemplateMatchResult(
        val confidence: Float,
        val location: Point
    )
    
    
    private fun performTemplateMatching(image: Mat, template: Mat): TemplateMatchResult {
        val result = Mat()
        val imageGray = Mat()
        val templateGray = Mat()
        
        try {
            // Convert to grayscale if needed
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
            
            // Size validation: template must be smaller than or equal to image
            val imageSize = imageGray.size()
            val templateSize = templateGray.size()
            
            Log.v(TAG, "Template matching: image(${imageSize.width}x${imageSize.height}) vs template(${templateSize.width}x${templateSize.height})")
            
            if (templateSize.width > imageSize.width || templateSize.height > imageSize.height) {
                Log.d(TAG, "RESIZING: Template size (${templateSize.width}x${templateSize.height}) larger than image (${imageSize.width}x${imageSize.height})")
                
                // Calculate scale factor to fit template within image
                val scaleX = imageSize.width / templateSize.width
                val scaleY = imageSize.height / templateSize.height
                val scale = minOf(scaleX, scaleY) * 0.9 // Leave 10% margin
                
                val newWidth = (templateSize.width * scale).toInt()
                val newHeight = (templateSize.height * scale).toInt()
                
                Log.d(TAG, "Resizing template to ${newWidth}x${newHeight} (scale: ${String.format("%.2f", scale)})")
                
                val resizedTemplate = Mat()
                Imgproc.resize(templateGray, resizedTemplate, org.opencv.core.Size(newWidth.toDouble(), newHeight.toDouble()))
                
                // Try multiple matching methods to find best result
                val matchingResult = tryMultipleMatchingMethods(imageGray, resizedTemplate)
                resizedTemplate.release()
                
                return TemplateMatchResult(
                    confidence = matchingResult.confidence,
                    location = Point(0.0, 0.0) // Location less important for confidence assessment
                )
            } else {
                // Normal case: template is smaller than image
                Log.v(TAG, "Normal template matching (template fits in image)")
                val matchingResult = tryMultipleMatchingMethods(imageGray, templateGray)
                
                return TemplateMatchResult(
                    confidence = matchingResult.confidence,
                    location = Point(0.0, 0.0)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Template matching failed: ${e.message}", e)
            return TemplateMatchResult(0f, Point(0.0, 0.0))
        } finally {
            result.release()
            imageGray.release()
            templateGray.release()
        }
    }
    
    data class MatchingResult(
        val confidence: Float,
        val methodName: String,
        val allResults: Map<String, Float>
    )
    
    /**
     * Try multiple OpenCV template matching methods and return detailed results
     * NOTE: CCORR_NORMED gives false high confidence (97-98%) - reverting to CCOEFF_NORMED only
     */
    private fun tryMultipleMatchingMethods(image: Mat, template: Mat): MatchingResult {
        val methods = listOf(
            Imgproc.TM_CCOEFF_NORMED   // REVERTED: TM_SQDIFF_NORMED gave 80-96% confidence to everything
            // Imgproc.TM_SQDIFF_NORMED // FAILED: Raw differences too small (0.037-0.193), converted to 80-96% confidence
            // Imgproc.TM_CCORR_NORMED,  // DISABLED: False 97-98% confidence scores
        )
        
        var bestConfidence = 0f
        var bestMethodName = ""
        val allResults = mutableMapOf<String, Float>()
        
        for (method in methods) {
            try {
                val result = Mat()
                Imgproc.matchTemplate(image, template, result, method)
                val minMaxLoc = Core.minMaxLoc(result)
                
                // For TM_SQDIFF_NORMED, lower values are better matches
                val confidence = if (method == Imgproc.TM_SQDIFF_NORMED) {
                    1.0f - minMaxLoc.minVal.toFloat() // Invert so higher is better
                } else {
                    minMaxLoc.maxVal.toFloat()
                }
                
                val methodName = when (method) {
                    Imgproc.TM_CCOEFF_NORMED -> "CCOEFF_NORMED"
                    Imgproc.TM_CCORR_NORMED -> "CCORR_NORMED"
                    Imgproc.TM_SQDIFF_NORMED -> "SQDIFF_NORMED"
                    else -> "UNKNOWN"
                }
                
                allResults[methodName] = confidence
                Log.v(TAG, "Method $methodName: confidence = ${String.format("%.3f", confidence)}")
                
                if (confidence > bestConfidence) {
                    bestConfidence = confidence
                    bestMethodName = methodName
                }
                
                result.release()
            } catch (e: Exception) {
                Log.w(TAG, "Template matching method failed: ${e.message}")
            }
        }
        
        Log.d(TAG, "Best matching method: $bestMethodName with confidence ${String.format("%.3f", bestConfidence)}")
        return MatchingResult(
            confidence = maxOf(0f, bestConfidence),
            methodName = bestMethodName,
            allResults = allResults
        )
    }
    
    private fun loadBootstrapTemplates() {
        Log.d(TAG, "Loading bootstrap templates...")
        
        // Load rank templates with correct file names
        val rankFileMap = mapOf(
            Rank.TWO to "2.png",
            Rank.THREE to "3.png", 
            Rank.FOUR to "4_only_black.png", // Using black version as default
            Rank.FIVE to "5_temp.png",
            Rank.SIX to "6_temp.png",
            Rank.SEVEN to "7_temp.png",
            Rank.EIGHT to "8.png",
            Rank.NINE to "9_temp.png",
            Rank.TEN to "10_temp.png",
            Rank.JACK to "J_temp.png",
            Rank.QUEEN to "Q_temp.png",
            Rank.KING to "K_temp.png",
            Rank.ACE to "A_temp.png"
        )
        
        for ((rank, fileName) in rankFileMap) {
            val templatePath = "$BOOTSTRAP_PATH/$RANKS_PATH/$fileName"
            loadTemplateFromAssets(templatePath)?.let { template ->
                bootstrapRankTemplates[rank] = template
                Log.d(TAG, "Loaded bootstrap rank template: ${rank.name} from $fileName")
            }
        }
        
        // Load suit templates with correct file names
        val suitFileMap = mapOf(
            Suit.CLUBS to "clubs.png",
            Suit.DIAMONDS to "diamonds.png", 
            Suit.SPADES to "spades.png"
            // Note: hearts.png is missing, will rely on learned templates
        )
        
        for ((suit, fileName) in suitFileMap) {
            val templatePath = "$BOOTSTRAP_PATH/$SUITS_PATH/$fileName"
            loadTemplateFromAssets(templatePath)?.let { template ->
                bootstrapSuitTemplates[suit] = template
                Log.d(TAG, "Loaded bootstrap suit template: ${suit.name} from $fileName")
            }
        }
        
        Log.w(TAG, "Missing bootstrap template: hearts.png - will rely on learned templates for Hearts")
        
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
        
        Log.d(TAG, "Learned templates loaded for ${learnedCardTemplates.size} machine types")
    }
    
    private fun loadLearnedTemplatesForMachine(machineType: String) {
        val machineDir = File(context.filesDir, "$LEARNED_DIR/$machineType")
        
        learnedCardTemplates[machineType] = mutableMapOf()
        
        // Load full card templates
        val cardsDir = File(machineDir, "cards")
        if (cardsDir.exists()) {
            for (file in cardsDir.listFiles() ?: emptyArray()) {
                if (file.name.endsWith(TEMPLATE_EXTENSION)) {
                    val cardKey = file.nameWithoutExtension
                    try {
                        val template = loadTemplateFromFile(file)
                        if (template != null) {
                            learnedCardTemplates[machineType]!![cardKey] = template
                            Log.d(TAG, "Loaded learned card template: $machineType/$cardKey")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to load card template: $cardKey", e)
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
        rank: Rank,
        suit: Suit,
        machineType: String
    ) {
        try {
            val machineDir = File(context.filesDir, "$LEARNED_DIR/$machineType/cards")
            machineDir.mkdirs()
            
            // Save full card template with format: RANK_SUIT.png (e.g., FIVE_SPADES.png)
            val cardKey = "${rank.name}_${suit.name}"
            val templateFile = File(machineDir, "$cardKey$TEMPLATE_EXTENSION")
            saveMatToFile(cardMat, templateFile)
            
            Log.d(TAG, "Saved learned card template: $machineType/$cardKey (${cardMat.rows()}x${cardMat.cols()})")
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
        // Initialize machine type map if needed
        if (!learnedCardTemplates.containsKey(machineType)) {
            learnedCardTemplates[machineType] = mutableMapOf()
        }
        
        // Store full card template in memory cache at original size
        val cardKey = "${rank.name}_${suit.name}"
        learnedCardTemplates[machineType]!![cardKey] = cardMat.clone()
        
        Log.d(TAG, "Updated learned template cache: $machineType/$cardKey (${cardMat.rows()}x${cardMat.cols()})")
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
        // Check against existing learned full card templates for this machine type
        val cardKey = "${rank.name}_${suit.name}"
        learnedCardTemplates[machineType]?.get(cardKey)?.let { existingTemplate ->
            val similarity = calculateTemplateSimilarity(newTemplate, existingTemplate)
            if (similarity >= DUPLICATE_SIMILARITY_THRESHOLD) {
                Log.d(TAG, "Found duplicate card template with similarity: $similarity")
                return true
            }
        }
        
        return false
    }
    
    /**
     * Calculate similarity between two templates using normalized cross-correlation
     * Uses original template matching approach with proper size handling
     */
    private fun calculateTemplateSimilarity(template1: Mat, template2: Mat): Float {
        return try {
            val result = Mat()
            val imageGray = Mat()
            val templateGray = Mat()
            
            // Convert to grayscale if needed
            if (template1.channels() > 1) {
                Imgproc.cvtColor(template1, imageGray, Imgproc.COLOR_BGR2GRAY)
            } else {
                template1.copyTo(imageGray)
            }
            
            if (template2.channels() > 1) {
                Imgproc.cvtColor(template2, templateGray, Imgproc.COLOR_BGR2GRAY)
            } else {
                template2.copyTo(templateGray)
            }
            
            // Determine which should be image vs template based on size
            val size1 = imageGray.size()
            val size2 = templateGray.size()
            
            val (image, template) = if (size1.width >= size2.width && size1.height >= size2.height) {
                Pair(imageGray, templateGray) // template1 is larger, use as image
            } else if (size2.width >= size1.width && size2.height >= size1.height) {
                Pair(templateGray, imageGray) // template2 is larger, use as image
            } else {
                // Neither completely contains the other, resize smaller one to match larger
                val largerTemplate = if (size1.width * size1.height > size2.width * size2.height) imageGray else templateGray
                val smallerTemplate = if (size1.width * size1.height > size2.width * size2.height) templateGray else imageGray
                val targetSize = largerTemplate.size()
                
                val resizedSmaller = Mat()
                Imgproc.resize(smallerTemplate, resizedSmaller, targetSize)
                
                // Use correlation coefficient for same-size comparison
                val comparison = Mat()
                Imgproc.matchTemplate(largerTemplate, resizedSmaller, comparison, Imgproc.TM_CCOEFF_NORMED)
                val minMaxLoc = Core.minMaxLoc(comparison)
                val similarity = maxOf(0f, minMaxLoc.maxVal.toFloat())
                
                resizedSmaller.release()
                comparison.release()
                imageGray.release()
                templateGray.release()
                return similarity
            }
            
            Log.v(TAG, "Template similarity: image(${image.size().width}x${image.size().height}) vs template(${template.size().width}x${template.size().height})")
            
            Imgproc.matchTemplate(image, template, result, Imgproc.TM_CCOEFF_NORMED)
            val minMaxLoc = Core.minMaxLoc(result)
            val similarity = maxOf(0f, minMaxLoc.maxVal.toFloat())
            
            result.release()
            imageGray.release()
            templateGray.release()
            
            similarity
        } catch (e: Exception) {
            Log.w(TAG, "Failed to calculate template similarity: ${e.message}", e)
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
        
        // Update full card metadata
        val cardKey = "${rank.name}_${suit.name}"
        val metadataKey = "$machineType/card/$cardKey"
        templateMetadata[metadataKey]?.let { metadata ->
            val updatedMetadata = metadata.copy(
                usageCount = metadata.usageCount + 1,
                lastUsed = currentTime,
                accuracyScore = minOf(1.0f, metadata.accuracyScore + 0.1f) // Improve accuracy score gradually
            )
            templateMetadata[metadataKey] = updatedMetadata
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
        for ((machineType, templates) in learnedCardTemplates) {
            machineTypeStats[machineType] = mapOf(
                "cards" to templates.size,
                "total_templates" to templates.size
            )
        }
        
        return mapOf(
            "bootstrap_ranks" to bootstrapRankTemplates.size,
            "bootstrap_suits" to bootstrapSuitTemplates.size,
            "learned_machine_types" to learnedCardTemplates.keys.size,
            "total_learned_cards" to learnedCardTemplates.values.sumOf { it.size },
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
        return learnedCardTemplates.keys.toList()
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
     * Apply weighting to full card template confidence scores
     */
    private fun applyCardTemplateWeighting(
        baseConfidence: Float,
        machineType: String,
        cardKey: String
    ): Float {
        var weightedConfidence = baseConfidence * LEARNED_TEMPLATE_BOOST
        
        // Apply metadata-based weighting if available
        val metadataKey = "$machineType/card/$cardKey"
        templateMetadata[metadataKey]?.let { metadata ->
            // Boost high-quality templates
            if (metadata.quality == "high") {
                weightedConfidence *= HIGH_QUALITY_BOOST
            }
            
            // Boost recent templates (used within last week)
            val daysSinceLastUse = try {
                val lastUsedDate = dateFormat.parse(metadata.lastUsed) ?: Date()
                val daysDiff = (Date().time - lastUsedDate.time) / (1000 * 60 * 60 * 24)
                daysDiff
            } catch (e: Exception) {
                Long.MAX_VALUE
            }
            
            if (daysSinceLastUse <= 7) {
                weightedConfidence *= RECENT_TEMPLATE_BOOST
            }
            
            // Boost frequently used templates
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
            // For user corrections, be much more permissive since user is explicitly telling us what the card is
            Log.d(TAG, "Validating user correction template for $rank$suit on $machineType")
            
            // Basic quality checks - only reject if completely unusable
            val quality = assessTemplateQuality(newTemplate)
            Log.d(TAG, "Template quality: $quality")
            
            // Only reject if quality is completely unusable (very low variance/contrast)
            // Don't reject "low" quality since user corrections should be trusted
            
            // Test against existing bootstrap templates for consistency
            val rankValidation = validateAgainstBootstrap(newTemplate, rank, true)
            val suitValidation = validateAgainstBootstrap(newTemplate, suit, false)
            
            Log.d(TAG, "Bootstrap validation - rank: $rankValidation, suit: $suitValidation")
            
            // For user corrections, trust the user completely since they're explicitly telling us what the card is
            // The user can see the card clearly and is correcting our mistake
            Log.d(TAG, "User correction - trusting user input (rank similarity=$rankValidation, suit similarity=$suitValidation)")
            
            // Only reject if image is completely corrupted/unreadable (extremely rare)
            if (rankValidation == 0.0f && suitValidation == 0.0f && quality == "unknown") {
                Log.w(TAG, "Template validation failed: image appears corrupted")
                return false
            }
            
            // For user corrections, don't validate against machine templates
            // User might be teaching us about a new machine type or correcting our previous mistakes
            Log.d(TAG, "Template validation passed for user correction")
            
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
            val cardTemplates = learnedCardTemplates[machineType]
            
            var maxSimilarity = 0f
            var testCount = 0
            
            // Test against other card templates for this machine
            cardTemplates?.forEach { (_, existingTemplate) ->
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
        val cardTemplates = learnedCardTemplates[machineType]?.size ?: 0
        return cardTemplates > 0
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
        val cardTemplates = learnedCardTemplates[machineType] ?: emptyMap()
        
        val totalPossibleCards = Rank.values().size * Suit.values().size // 52 cards
        val learnedCards = cardTemplates.size
        
        val cardProgress = (learnedCards.toFloat() / totalPossibleCards) * 100
        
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
            "learned_cards" to learnedCards,
            "total_possible_cards" to totalPossibleCards,
            "card_progress_percent" to cardProgress,
            "high_quality_templates" to highQualityCount,
            "average_accuracy" to averageAccuracy,
            "average_usage" to averageUsage,
            "recent_templates" to recentTemplates,
            "template_freshness_percent" to if (machineMetadata.isNotEmpty()) {
                (recentTemplates.toFloat() / machineMetadata.size) * 100
            } else 0f,
            "learned_card_keys" to cardTemplates.keys.toList()
        )
    }
    
    /**
     * Clear all learned templates and metadata for debugging purposes
     */
    fun clearAllLearnedTemplates(): Boolean {
        return try {
            Log.d(TAG, "Clearing all learned templates and metadata...")
            
            // Clear in-memory caches
            learnedCardTemplates.clear()
            templateMetadata.clear()
            
            Log.d(TAG, "Cleared in-memory template caches")
            
            // Clear learned template files
            val learnedDir = File(context.filesDir, LEARNED_DIR)
            if (learnedDir.exists()) {
                val deletedFiles = deleteDirectoryRecursively(learnedDir)
                Log.d(TAG, "Deleted $deletedFiles learned template files")
            }
            
            // Clear metadata files
            val metadataDir = File(context.filesDir, METADATA_DIR)
            if (metadataDir.exists()) {
                val deletedMetadata = deleteDirectoryRecursively(metadataDir)
                Log.d(TAG, "Deleted $deletedMetadata metadata files")
            }
            
            Log.d(TAG, "Successfully cleared all learned templates")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear learned templates", e)
            false
        }
    }
    
    /**
     * Clear learned templates for a specific machine type
     */
    fun clearLearnedTemplatesForMachine(machineType: String): Boolean {
        return try {
            Log.d(TAG, "Clearing learned templates for machine: $machineType")
            
            // Clear from in-memory caches
            learnedCardTemplates.remove(machineType)
            
            // Remove metadata entries for this machine
            val keysToRemove = templateMetadata.keys.filter { it.startsWith("$machineType/") }
            keysToRemove.forEach { templateMetadata.remove(it) }
            
            // Delete template files for this machine
            val learnedDir = File(context.filesDir, LEARNED_DIR)
            val machineDir = File(learnedDir, machineType)
            if (machineDir.exists()) {
                val deletedFiles = deleteDirectoryRecursively(machineDir)
                Log.d(TAG, "Deleted $deletedFiles template files for machine $machineType")
            }
            
            // Delete metadata files for this machine
            val metadataDir = File(context.filesDir, METADATA_DIR)
            val machineMetadataDir = File(metadataDir, machineType)
            if (machineMetadataDir.exists()) {
                val deletedMetadata = deleteDirectoryRecursively(machineMetadataDir)
                Log.d(TAG, "Deleted $deletedMetadata metadata files for machine $machineType")
            }
            
            Log.d(TAG, "Successfully cleared templates for machine: $machineType")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear templates for machine $machineType", e)
            false
        }
    }
    
    /**
     * Helper method to recursively delete a directory and count deleted files
     */
    private fun deleteDirectoryRecursively(directory: File): Int {
        var deletedCount = 0
        
        if (directory.exists()) {
            directory.listFiles()?.forEach { file ->
                if (file.isDirectory) {
                    deletedCount += deleteDirectoryRecursively(file)
                } else {
                    if (file.delete()) {
                        deletedCount++
                    }
                }
            }
            if (directory.delete()) {
                deletedCount++
            }
        }
        
        return deletedCount
    }
    
}