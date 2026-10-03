package com.example.videopokeradviser.ui.results

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.ViewCardDisplayBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Suit
import kotlin.math.roundToInt

/**
 * One card of the hand. The advice is shown on the card itself, the way the machine shows
 * it: held cards get a HOLD label and an outline, discards are dimmed.
 */
class CardDisplayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val binding = ViewCardDisplayBinding.inflate(LayoutInflater.from(context), this, true)
    private var card: Card? = null
    private var isHold: Boolean = false
    private var isDiscard: Boolean = false
    private var confidence: Float = 1f
    private var cardIndex: Int = -1

    fun setCardWithConfidence(card: Card?, confidence: Float, index: Int) {
        this.card = card
        this.confidence = confidence
        this.cardIndex = index
        updateCardDisplay()
        updateIndicators()
    }

    /** The whole card is the tap target for correcting it. */
    fun setOnCardClickListener(listener: (Int) -> Unit) {
        binding.cardBackground.setOnClickListener { listener(cardIndex) }
    }

    fun setHoldState(hold: Boolean) {
        isHold = hold
        if (hold) {
            isDiscard = false
        }
        updateIndicators()
    }

    fun setDiscardState(discard: Boolean) {
        isDiscard = discard
        if (discard) {
            isHold = false
        }
        updateIndicators()
    }

    fun clearState() {
        isHold = false
        isDiscard = false
        updateIndicators()
    }

    private fun updateCardDisplay() {
        val shown = card
        if (shown != null) {
            binding.rankText.text = shown.rank.symbol
            binding.suitText.text = shown.suit.symbol

            val textColor = ContextCompat.getColor(
                context,
                when (shown.suit) {
                    Suit.HEARTS, Suit.DIAMONDS -> R.color.suit_red
                    Suit.SPADES, Suit.CLUBS -> R.color.suit_black
                }
            )
            binding.rankText.setTextColor(textColor)
            binding.suitText.setTextColor(textColor)
        } else {
            // Unknown card, waiting to be entered by hand
            binding.rankText.text = "?"
            binding.suitText.text = ""
            binding.rankText.setTextColor(ContextCompat.getColor(context, R.color.outline))
        }
    }

    private fun updateIndicators() {
        binding.holdIndicator.visibility = if (isHold) VISIBLE else INVISIBLE
        binding.cardBackground.strokeWidth =
            if (isHold) (HOLD_STROKE_DP * resources.displayMetrics.density).roundToInt() else 0

        binding.cardBackground.alpha = when {
            card == null -> 0.5f
            isDiscard -> 0.4f
            else -> 1.0f
        }

        // Stays visible whatever the hold state: a card the model was unsure of must remain
        // flagged once the recommendation is showing. It sits outside the card, so it is not
        // dimmed along with a discard.
        val needsReview = card != null && confidence < REVIEW_THRESHOLD
        binding.reviewIcon.visibility = if (needsReview) VISIBLE else GONE

        binding.cardBackground.contentDescription = buildString {
            append(card?.getDisplayName() ?: "Unknown card")
            if (isHold) append(", hold")
            if (isDiscard) append(", discard")
            if (needsReview) append(", uncertain")
        }
    }

    companion object {
        /** Below this the card is flagged for the user to check. */
        const val REVIEW_THRESHOLD = 0.7f

        private const val HOLD_STROKE_DP = 3
    }
}
