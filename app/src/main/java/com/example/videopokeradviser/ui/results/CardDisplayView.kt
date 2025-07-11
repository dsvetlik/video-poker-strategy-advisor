package com.example.videopokeradviser.ui.results

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.LayoutInflater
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

    init {
        binding = ViewCardDisplayBinding.inflate(LayoutInflater.from(context), this, true)
    }

    fun setCard(card: Card?) {
        this.card = card
        updateCardDisplay()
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
        binding.holdIndicator.visibility = if (isHold) VISIBLE else GONE
        binding.discardIndicator.visibility = if (isDiscard) VISIBLE else GONE
        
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

    fun getCard(): Card? = card
    fun isHolding(): Boolean = isHold
    fun isDiscarding(): Boolean = isDiscard
}