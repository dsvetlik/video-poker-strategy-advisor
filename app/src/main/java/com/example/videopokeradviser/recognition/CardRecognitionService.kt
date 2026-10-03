package com.example.videopokeradviser.recognition

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.videopokeradviser.model.Card

/**
 * Reads the dealt hand out of a photo via [ClaudeVisionRecognizer].
 *
 * The whole frame goes to the model - no card regions are cropped first. An earlier version
 * cropped with OpenCV, but region detection returned the pay table and fragments of banner
 * ads as "cards" on ~39% of real captures, and the model reads the uncropped screen better
 * anyway (it can tell the dealt hand from the pay table by context).
 *
 * When recognition fails the callback reports it, and the UI falls back to manual entry.
 */
class CardRecognitionService(private val context: Context) {

    companion object {
        private const val TAG = "CardRecognitionService"
        private const val EXPECTED_CARD_COUNT = 5

        /** Cards the model flagged as uncertain land below the UI's 0.7 review threshold. */
        private const val CONFIDENCE_CERTAIN = 1.0f
        private const val CONFIDENCE_UNSURE = 0.5f
    }

    private val visionRecognizer = ClaudeVisionRecognizer()

    interface RecognitionCallback {
        fun onSuccess(recognizedCards: List<RecognizedCard>)
        fun onFailure(exception: Exception)
        fun onPartialSuccess(recognizedCards: List<RecognizedCard>, errorMessage: String)
    }

    data class RecognizedCard(
        val position: Int,
        val card: Card?,
        val rawText: String,
        val confidence: Float
    )

    /** Most recent pay table the model read off the screen, if any. */
    var lastDetectedPaytable: String? = null
        private set

    /**
     * Recognizes the dealt hand in [bitmap]. Blocks on a network call, so callers must
     * invoke this off the main thread; results arrive on the calling thread.
     */
    fun recognizeCardsFromImage(bitmap: Bitmap, callback: RecognitionCallback) {
        try {
            Log.d(TAG, "=== STARTING CARD RECOGNITION ===")
            Log.d(TAG, "Input image: ${bitmap.width}x${bitmap.height} pixels")

            val vision = visionRecognizer.recognize(bitmap).getOrElse { error ->
                Log.e(TAG, "Vision recognition failed: ${error.message}")
                callback.onFailure(error as? Exception ?: Exception(error.message, error))
                return
            }

            lastDetectedPaytable = vision.paytable
            Log.d(TAG, "Pay table: ${vision.paytable ?: "not detected"}, variant: ${vision.gameVariant ?: "unknown"}")

            val recognizedCards = vision.cards.mapIndexed { index, visionCard ->
                RecognizedCard(
                    position = index,
                    card = visionCard.card,
                    rawText = visionCard.card.toString(),
                    confidence = if (visionCard.certain) CONFIDENCE_CERTAIN else CONFIDENCE_UNSURE
                )
            }

            recognizedCards.forEach {
                Log.d(TAG, "Position ${it.position}: ${it.card} (confidence ${it.confidence})")
            }

            val unsure = recognizedCards.filter { it.confidence < CONFIDENCE_CERTAIN }
            if (unsure.isEmpty()) {
                Log.d(TAG, "All $EXPECTED_CARD_COUNT cards read confidently")
                callback.onSuccess(recognizedCards)
            } else {
                val positions = unsure.joinToString(", ") { "#${it.position + 1}" }
                callback.onPartialSuccess(
                    recognizedCards,
                    "Not fully sure about card(s) $positions - please check them"
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error during card recognition", e)
            callback.onFailure(e)
        }
    }

    fun getRecognitionStats(recognizedCards: List<RecognizedCard>): RecognitionStats {
        val totalCards = recognizedCards.size
        val successfulCards = recognizedCards.count { it.card != null }
        val averageConfidence = if (recognizedCards.isNotEmpty()) {
            recognizedCards.map { it.confidence }.average().toFloat()
        } else {
            0.0f
        }

        return RecognitionStats(
            totalCards = totalCards,
            successfulCards = successfulCards,
            successRate = if (totalCards > 0) successfulCards.toFloat() / totalCards else 0.0f,
            averageConfidence = averageConfidence
        )
    }

    data class RecognitionStats(
        val totalCards: Int,
        val successfulCards: Int,
        val successRate: Float,
        val averageConfidence: Float
    )
}
