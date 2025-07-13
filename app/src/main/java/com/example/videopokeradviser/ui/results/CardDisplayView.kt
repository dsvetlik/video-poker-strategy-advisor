package com.example.videopokeradviser.ui.results

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.ViewCardDisplayBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Suit

class CardDisplayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val binding: ViewCardDisplayBinding
    private var card: Card? = null
    private var isHold: Boolean = false
    private var isDiscard: Boolean = false
    private var confidence: Float = 0f
    private var cardIndex: Int = -1
    private var onFixButtonClickListener: ((Int) -> Unit)? = null

    init {
        binding = ViewCardDisplayBinding.inflate(LayoutInflater.from(context), this, true)
    }

    fun setCard(card: Card?) {
        this.card = card
        updateCardDisplay()
    }
    
    fun setCardWithConfidence(card: Card?, confidence: Float, index: Int) {
        this.card = card
        this.confidence = confidence
        this.cardIndex = index
        updateCardDisplay()
        updateConfidenceDisplay()
    }
    
    fun setOnFixButtonClickListener(listener: (Int) -> Unit) {
        this.onFixButtonClickListener = listener
        binding.fixButton.setOnClickListener {
            listener(cardIndex)
        }
        
        // Make the entire card clickable for correction
        binding.cardBackground.setOnClickListener {
            listener(cardIndex)
        }
        this.setOnClickListener {
            listener(cardIndex)
        }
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
        card?.let { c ->
            binding.rankText.text = c.rank.symbol
            binding.suitText.text = c.suit.symbol
            
            // Set color based on suit
            val textColor = when (c.suit) {
                Suit.HEARTS, Suit.DIAMONDS -> Color.RED
                Suit.SPADES, Suit.CLUBS -> Color.BLACK
            }
            
            binding.rankText.setTextColor(textColor)
            binding.suitText.setTextColor(textColor)
            
            // Make card visible
            binding.cardBackground.alpha = 1.0f
        } ?: run {
            // Handle missing/unknown card
            binding.rankText.text = "?"
            binding.suitText.text = "?"
            binding.rankText.setTextColor(Color.GRAY)
            binding.suitText.setTextColor(Color.GRAY)
            binding.cardBackground.alpha = 0.5f
        }
    }

    private fun updateIndicators() {
        // Hold/Discard indicators take precedence over confidence indicators
        val showHoldDiscard = isHold || isDiscard
        
        binding.holdIndicator.visibility = if (isHold) VISIBLE else GONE
        binding.discardIndicator.visibility = if (isDiscard) VISIBLE else GONE
        
        // Always show confidence indicators unless explicitly in hold/discard mode
        if (!showHoldDiscard && confidence > 0f) {
            binding.confidenceContainer.visibility = VISIBLE
            binding.confidenceIcon.visibility = VISIBLE
        } else if (showHoldDiscard) {
            binding.confidenceContainer.visibility = GONE
            binding.confidenceIcon.visibility = GONE
        }
        
        // Add visual emphasis for hold/discard states
        when {
            isHold -> {
                binding.cardBackground.setCardBackgroundColor(
                    ContextCompat.getColor(context, android.R.color.holo_green_light)
                )
                binding.cardBackground.alpha = 1.0f
            }
            isDiscard -> {
                binding.cardBackground.setCardBackgroundColor(Color.WHITE)
                binding.cardBackground.alpha = 0.7f
            }
            else -> {
                binding.cardBackground.setCardBackgroundColor(Color.WHITE)
                binding.cardBackground.alpha = 1.0f
            }
        }
    }
    
    private fun updateConfidenceDisplay() {
        // Always show confidence container when confidence is set
        binding.confidenceContainer.visibility = VISIBLE
        
        // Update confidence badge
        val confidencePercent = (confidence * 100).toInt()
        binding.confidenceBadge.text = "$confidencePercent%"
        
        // Update colors and visibility based on confidence level
        when {
            confidence >= 0.8f -> {
                // High confidence - green check icon
                binding.confidenceIcon.visibility = VISIBLE
                binding.confidenceIcon.setImageResource(R.drawable.ic_check_circle)
                binding.confidenceIcon.setColorFilter(ContextCompat.getColor(context, android.R.color.holo_green_dark))
                binding.fixButton.visibility = GONE
                binding.confidenceBadge.setTextColor(ContextCompat.getColor(context, android.R.color.holo_green_dark))
            }
            confidence >= 0.6f -> {
                // Medium confidence - orange warning icon
                binding.confidenceIcon.visibility = VISIBLE
                binding.confidenceIcon.setImageResource(R.drawable.ic_warning_circle)
                binding.confidenceIcon.setColorFilter(ContextCompat.getColor(context, android.R.color.holo_orange_dark))
                binding.fixButton.visibility = GONE
                binding.confidenceBadge.setTextColor(ContextCompat.getColor(context, android.R.color.holo_orange_dark))
            }
            else -> {
                // Low confidence - red warning icon + Fix button
                binding.confidenceIcon.visibility = VISIBLE
                binding.confidenceIcon.setImageResource(R.drawable.ic_warning_circle)
                binding.confidenceIcon.setColorFilter(ContextCompat.getColor(context, android.R.color.holo_red_dark))
                binding.fixButton.visibility = VISIBLE
                binding.confidenceBadge.setTextColor(ContextCompat.getColor(context, android.R.color.holo_red_dark))
            }
        }
        
        // Don't show confidence indicators during hold/discard selection
        updateIndicators()
    }

    fun getCard(): Card? = card
    fun isHolding(): Boolean = isHold
    fun isDiscarding(): Boolean = isDiscard
    fun getConfidence(): Float = confidence
    fun getCardIndex(): Int = cardIndex
}