package com.example.videopokeradviser.recognition

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.videopokeradviser.BuildConfig
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import com.example.videopokeradviser.strategy.PayRow
import com.example.videopokeradviser.strategy.PayTableReader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Recognizes the five dealt cards by sending the photo to the Claude vision API.
 *
 * Replaces the old template-matching + Tesseract pipeline, which topped out around
 * 30-40% accuracy because document-trained OCR and pixel correlation can't handle the
 * variety of video poker machine fonts and photo conditions.
 *
 * Calls are synchronous - callers already run recognition on a background executor.
 */
class ClaudeVisionRecognizer {

    companion object {
        private const val TAG = "ClaudeVisionRecognizer"

        /**
         * Chosen by measurement (tools/recognition_eval.py, 23 captures x 3 runs). Haiku 4.5
         * read a spade as a club on 13 of 345 cards, always at certain=true, and got the pay
         * table of a bonus game wrong in 22 of 36 runs, misreading the small numbers;
         * rewording the prompt did not close the gap. Sonnet 5.5 made no card errors and 3
         * pay table errors. Haiku 5.5 made none of either, at about a fourteenth of Sonnet's
         * cost per scan. Measure before changing this.
         */
        private const val MODEL = "claude-haiku-5-5"

        private const val API_URL = "https://api.anthropic.com/v1/messages"
        private const val ANTHROPIC_VERSION = "2023-06-01"

        /**
         * Haiku 5.5 thinks before it answers, and the thinking counts against this limit: a
         * reply is about 350 tokens but a scan used up to 1024 in total, which is where the
         * limit used to be. Replies cut off there failed as "could not read the reply as
         * JSON", most often on machines with long pay tables.
         */
        private const val MAX_TOKENS = 4096

        /** Long edge the API downscales to anyway - sending more is wasted upload. */
        private const val MAX_LONG_EDGE = 1568
        private const val JPEG_QUALITY = 85

        private const val EXPECTED_CARD_COUNT = 5

        private val RANK_SYMBOLS =
            listOf("2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A")
        private val SUIT_NAMES = listOf("hearts", "diamonds", "clubs", "spades")

        private const val SYSTEM_PROMPT =
            "You read casino video poker screens: the five dealt cards and the pay table."

        // Keep in step with the "app" variant in tools/recognition_eval.py, which is how a
        // change to this prompt gets measured.
        private const val USER_PROMPT =
            "Identify the 5 cards in the dealt hand, in left-to-right order. " +
                "Ignore any cards shown in advertisements, the pay table, or on neighbouring machines. " +
                "Set certain=false for any card you are not fully sure of." +
                "\n\nThen read the pay table, top to bottom. For every row give the hand and the number " +
                "printed in the first payout column (the lowest bet), exactly as printed. Do not skip " +
                "rows. Four of a kind is often split into several rows by rank and by kicker - use the " +
                "matching hand for each, and four_of_a_kind only for a single row covering every rank. " +
                "The kicker_bonus hands are only for a row that itself names the fifth card, such as " +
                "\"aces with 2, 3, 4\"; a plain \"4 aces\" or \"4 2s, 3s, 4s\" row is four_aces or " +
                "four_2s_3s_4s. " +
                "Use other for any row that is not in the list, such as four of a kind in jacks, queens " +
                "and kings, or a hand involving wild cards. Return an empty list if no pay table is " +
                "legible. game_name is the name of the game as the machine labels it, if it does; the " +
                "last row of the pay table is a hand, not the game's name."

        private val JSON = Json { ignoreUnknownKeys = true }

        /**
         * Parses the model's JSON reply into cards. Pure - no Android or network
         * dependencies - so it can be unit tested on the JVM.
         */
        fun parseResponse(text: String): Result<VisionResult> {
            val cleaned = stripCodeFences(text)
            val root = try {
                JSON.parseToJsonElement(cleaned).jsonObject
            } catch (e: Exception) {
                return Result.failure(
                    RecognitionException("Could not read the model's reply as JSON", e)
                )
            }

            val cardsArray = root["cards"] as? JsonArray
                ?: return Result.failure(RecognitionException("Reply had no \"cards\" list"))

            if (cardsArray.size != EXPECTED_CARD_COUNT) {
                // Shown to the user on the retry screen, so it says what to do about it.
                val problem = if (cardsArray.isEmpty()) {
                    "No dealt hand found in the photo"
                } else {
                    "Found ${cardsArray.size} cards instead of $EXPECTED_CARD_COUNT - fit the whole hand in the frame"
                }
                return Result.failure(RecognitionException(problem))
            }

            val cards = cardsArray.mapIndexed { index, element ->
                val obj = element as? JsonObject
                    ?: return Result.failure(RecognitionException("Card ${index + 1} was not an object"))

                val rankText = obj["rank"]?.jsonPrimitive?.contentOrNullSafe()
                    ?: return Result.failure(RecognitionException("Card ${index + 1} had no rank"))
                val suitText = obj["suit"]?.jsonPrimitive?.contentOrNullSafe()
                    ?: return Result.failure(RecognitionException("Card ${index + 1} had no suit"))

                val rank = Rank.fromText(rankText)
                    ?: return Result.failure(
                        RecognitionException("Card ${index + 1} had an unknown rank \"$rankText\"")
                    )
                val suit = Suit.fromText(suitText)
                    ?: return Result.failure(
                        RecognitionException("Card ${index + 1} had an unknown suit \"$suitText\"")
                    )

                // Absent "certain" is treated as uncertain so the card gets flagged for review.
                val certain = obj["certain"]?.jsonPrimitive?.booleanOrNullSafe() ?: false
                VisionCard(Card(rank, suit), certain)
            }

            return Result.success(
                VisionResult(
                    cards = cards,
                    gameName = (root["game_name"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.contentOrNullSafe(),
                    payTable = parsePayTable(root["pay_table"])
                )
            )
        }

        /**
         * A row that cannot be read is dropped rather than failing the scan: the cards are
         * still good, and [PayTableReader] treats a table with a row missing as incomplete.
         */
        private fun parsePayTable(element: kotlinx.serialization.json.JsonElement?): List<PayRow> {
            val rows = element as? JsonArray ?: return emptyList()
            return rows.mapNotNull { row ->
                val obj = row as? JsonObject ?: return@mapNotNull null
                val hand = (obj["hand"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullSafe()
                val pays = (obj["pays"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                if (hand == null || pays == null) null else PayRow(hand, pays)
            }
        }

        /** Tolerates a model that wraps its JSON in a markdown fence despite the schema. */
        private fun stripCodeFences(text: String): String {
            val trimmed = text.trim()
            if (!trimmed.startsWith("```")) return trimmed
            return trimmed
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        }

        private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
            if (this is kotlinx.serialization.json.JsonNull) null else content.takeIf { it.isNotBlank() }

        private fun kotlinx.serialization.json.JsonPrimitive.booleanOrNullSafe(): Boolean? =
            content.toBooleanStrictOrNull()
    }

    data class VisionCard(val card: Card, val certain: Boolean)

    data class VisionResult(
        val cards: List<VisionCard>,
        /** The game as the machine labels it, for display; the pay table decides the game. */
        val gameName: String?,
        val payTable: List<PayRow>
    )

    class RecognitionException(message: String, cause: Throwable? = null) :
        Exception(message, cause)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Sends [bitmap] to Claude and returns the five cards it reads.
     * Blocks until the call completes - do not call from the main thread.
     */
    fun recognize(bitmap: Bitmap): Result<VisionResult> {
        val apiKey = BuildConfig.ANTHROPIC_API_KEY
        if (apiKey.isBlank()) {
            // Fail loudly here rather than letting the server return a confusing 401.
            return Result.failure(
                RecognitionException(
                    "API key not configured - add ANTHROPIC_API_KEY to local.properties and rebuild"
                )
            )
        }

        return try {
            val base64Image = encodeForUpload(bitmap)
            Log.d(TAG, "Sending ${base64Image.length} base64 chars to $MODEL")

            val responseText = postMessage(apiKey, base64Image).getOrElse { return Result.failure(it) }
            Log.d(TAG, "Model reply: $responseText")

            parseResponse(responseText)
        } catch (e: Exception) {
            Log.e(TAG, "Vision recognition failed", e)
            Result.failure(e)
        }
    }

    /** Downscales to [MAX_LONG_EDGE], JPEG-compresses and base64-encodes without newlines. */
    private fun encodeForUpload(bitmap: Bitmap): String {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        val scaled = if (longEdge > MAX_LONG_EDGE) {
            val factor = MAX_LONG_EDGE.toFloat() / longEdge
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * factor).roundToInt().coerceAtLeast(1),
                (bitmap.height * factor).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (scaled !== bitmap) scaled.recycle()

        // NO_WRAP matters: the API rejects base64 containing newlines.
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Returns the text of the model's first content block, or a readable failure. */
    private fun postMessage(apiKey: String, base64Image: String): Result<String> {
        val body = buildRequestJson(base64Image)
            .toString()
            .toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url(API_URL)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("content-type", "application/json")
            .post(body)
            .build()

        // One retry for the transient cases; 4xx other than 429 is never retried.
        var lastFailure: Throwable? = null
        repeat(2) { attempt ->
            try {
                httpClient.newCall(request).execute().use { response ->
                    val payload = response.body?.string().orEmpty()

                    if (response.isSuccessful) {
                        return extractText(payload)
                    }

                    val retryable = response.code == 429 || response.code >= 500
                    val failure = RecognitionException(describeHttpError(response.code, payload))
                    if (!retryable || attempt == 1) return Result.failure(failure)

                    lastFailure = failure
                    val waitSeconds = response.header("retry-after")?.toLongOrNull()?.coerceAtMost(10) ?: 2
                    Log.w(TAG, "HTTP ${response.code}; retrying in ${waitSeconds}s")
                    Thread.sleep(waitSeconds * 1000)
                }
            } catch (e: IOException) {
                val failure = RecognitionException("No network connection - check signal and try again", e)
                if (attempt == 1) return Result.failure(failure)
                lastFailure = failure
                Thread.sleep(1000)
            }
        }
        return Result.failure(lastFailure ?: RecognitionException("Recognition request failed"))
    }

    private fun extractText(payload: String): Result<String> {
        return try {
            val root = JSON.parseToJsonElement(payload).jsonObject
            if (root["stop_reason"]?.jsonPrimitive?.content == "max_tokens") {
                return Result.failure(RecognitionException("The reply was cut off - try again"))
            }
            val text = root["content"]?.jsonArray
                ?.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.content == "text" }
                ?.jsonObject?.get("text")?.jsonPrimitive?.content
            if (text.isNullOrBlank()) {
                Result.failure(RecognitionException("Model returned no text to read"))
            } else {
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(RecognitionException("Could not read the API response", e))
        }
    }

    private fun describeHttpError(code: Int, payload: String): String = when (code) {
        401 -> "Invalid API key - check ANTHROPIC_API_KEY in local.properties"
        403 -> "API key is not permitted to use this model"
        429 -> "Rate limited - wait a moment and try again"
        in 500..599 -> "Claude API is temporarily unavailable (HTTP $code)"
        else -> "Recognition request failed (HTTP $code): ${payload.take(200)}"
    }

    private fun buildRequestJson(base64Image: String): JsonObject = buildJsonObject {
        put("model", MODEL)
        put("max_tokens", MAX_TOKENS)
        put("system", SYSTEM_PROMPT)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    addJsonObject {
                        put("type", "image")
                        putJsonObject("source") {
                            put("type", "base64")
                            put("media_type", "image/jpeg")
                            put("data", base64Image)
                        }
                    }
                    addJsonObject {
                        put("type", "text")
                        put("text", USER_PROMPT)
                    }
                }
            }
        }
        putJsonObject("output_config") {
            putJsonObject("format") {
                put("type", "json_schema")
                put("schema", cardsSchema())
            }
        }
    }

    /**
     * Schema the reply is constrained to. Array length can't be enforced here, so
     * [parseResponse] checks the card count itself.
     */
    private fun cardsSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("cards") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("rank") {
                            put("type", "string")
                            put("enum", buildJsonArray { RANK_SYMBOLS.forEach { add(it) } })
                        }
                        putJsonObject("suit") {
                            put("type", "string")
                            put("enum", buildJsonArray { SUIT_NAMES.forEach { add(it) } })
                        }
                        putJsonObject("certain") { put("type", "boolean") }
                    }
                    putJsonArray("required") {
                        add("rank"); add("suit"); add("certain")
                    }
                    put("additionalProperties", false)
                }
            }
            putJsonObject("game_name") { nullableString() }
            putJsonObject("pay_table") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("hand") {
                            put("type", "string")
                            put("enum", buildJsonArray { PayTableReader.HANDS.forEach { add(it) } })
                        }
                        putJsonObject("pays") { put("type", "number") }
                    }
                    putJsonArray("required") {
                        add("hand"); add("pays")
                    }
                    put("additionalProperties", false)
                }
            }
        }
        putJsonArray("required") {
            add("cards"); add("game_name"); add("pay_table")
        }
        put("additionalProperties", false)
    }

    /** `anyOf` rather than a type array - the schema validator supports it reliably. */
    private fun kotlinx.serialization.json.JsonObjectBuilder.nullableString() {
        putJsonArray("anyOf") {
            addJsonObject { put("type", "string") }
            addJsonObject { put("type", "null") }
        }
    }
}
