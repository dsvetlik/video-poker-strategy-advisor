package com.example.videopokeradviser.ui.results

import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.FragmentResultsBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.recognition.CardRecognitionService
import com.example.videopokeradviser.ui.correction.UserCorrectionFragment
import com.example.videopokeradviser.strategy.*
import kotlinx.coroutines.launch

class ResultsFragment : Fragment() {

    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!
    
    private var recognizedCards: List<CardRecognitionService.RecognizedCard> = emptyList()
    private var detectedCardBitmaps: Map<Int, Bitmap?> = emptyMap()
    private var cardConfidences: List<Float> = emptyList()
    private var strategyRecommendation: StrategyRecommendation? = null
    private val cardDisplayViews = mutableListOf<CardDisplayView>()
    private var showingAlternatives = false
    private val strategyEngine = StrategyEngine()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentResultsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupClickListeners()
        
        // Get arguments passed from CameraFragment
        arguments?.let { args ->
            val validCards = args.getParcelableArrayList<Card>("recognized_cards")
            val displayCards = args.getParcelableArrayList<Card>("display_cards")
            val confidences = args.getFloatArray("card_confidences")?.toList() ?: emptyList()
            val cardIsValid = args.getBooleanArray("card_is_valid")?.toList() ?: emptyList()
            val hasFailedCards = args.getBoolean("has_failed_cards", false)
            val totalCardCount = args.getInt("total_card_count", 5)
            val validCardCount = args.getInt("valid_card_count", validCards?.size ?: 0)
            
            // Use display cards for UI (includes placeholders), valid cards for strategy
            val cardsToDisplay = displayCards ?: validCards
            
            if (cardsToDisplay != null) {
                cardConfidences = confidences
                
                // Store card bitmaps for correction interface
                val cardBitmaps = args.getParcelableArrayList<Bitmap>("card_bitmaps") ?: emptyList()
                detectedCardBitmaps = cardBitmaps.mapIndexed { index, bitmap -> index to bitmap }.toMap()
                
                displayRecognizedCards(cardsToDisplay, confidences, cardIsValid)
                
                // Only calculate strategy if we have exactly 5 valid cards with high confidence
                if (validCardCount == 5 && allCardsHaveHighConfidence(confidences)) {
                    calculateAndDisplayStrategy(validCards!!)
                } else {
                    showPartialRecognitionMessage(validCardCount, totalCardCount)
                }
                
                showLearningHelpIfNeeded()
            }
        }
    }

    private fun setupClickListeners() {
        binding.analyzeAgainButton.setOnClickListener {
            // Navigate back to camera
            parentFragmentManager.popBackStack()
        }
        
        binding.showAlternativesButton.setOnClickListener {
            toggleAlternatives()
        }
        
        binding.helpLearnButton.setOnClickListener {
            navigateToGeneralCardCorrection()
        }
    }

    private fun displayRecognizedCards(cards: List<Card>, confidences: List<Float> = emptyList(), cardIsValid: List<Boolean> = emptyList()) {
        // Clear existing views
        binding.cardsContainer.removeAllViews()
        cardDisplayViews.clear()
        
        // Create card display views
        cards.forEachIndexed { index, card ->
            val cardView = CardDisplayView(requireContext())
            val confidence = confidences.getOrNull(index) ?: 1.0f
            val isValid = cardIsValid.getOrNull(index) ?: true
            
            if (isValid) {
                // Show recognized card normally
                cardView.setCardWithConfidence(card, confidence, index)
            } else {
                // Show as unrecognized (null card) with very low confidence to trigger fix button
                cardView.setCardWithConfidence(null, 0.1f, index)
            }
            
            // Debug logging
            android.util.Log.d("ResultsFragment", "Card $index: ${if (isValid) "VALID" else "INVALID"} - $card (confidence: ${String.format("%.2f", confidence)})")
            
            cardView.setOnFixButtonClickListener { cardIndex ->
                navigateToCardCorrection(cardIndex)
            }
            
            val layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                weight = 1f
                setMargins(4, 0, 4, 0)
            }
            
            binding.cardsContainer.addView(cardView, layoutParams)
            cardDisplayViews.add(cardView)
        }
    }

    private fun calculateAndDisplayStrategy(cards: List<Card>) {
        if (cards.size != 5) {
            showError("Invalid hand: Need exactly 5 cards")
            return
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val recommendation = strategyEngine.getOptimalStrategy(cards)
                strategyRecommendation = recommendation
                displayStrategy(recommendation)
                updateCardHoldStates(recommendation.decision)
                
            } catch (e: Exception) {
                showError("Error calculating strategy: ${e.message}")
            }
        }
    }

    private fun displayStrategy(recommendation: StrategyRecommendation) {
        // Main recommendation
        binding.holdMessage.text = recommendation.getHoldMessage()
        binding.expectedValueText.text = recommendation.getExpectedValueMessage()
        binding.reasoningText.text = recommendation.decision.reasoning
        
        // Current hand information
        binding.currentHandText.text = recommendation.currentHand.getDisplayString()
        binding.currentPayoutText.text = recommendation.getCurrentPayoutMessage(recommendation.payoutTable)
    }

    private fun updateCardHoldStates(decision: HoldDiscardDecision) {
        cardDisplayViews.forEachIndexed { index, cardView ->
            when {
                decision.isHoldPosition(index) -> cardView.setHoldState(true)
                decision.isDiscardPosition(index) -> cardView.setDiscardState(true)
                else -> cardView.clearState()
            }
        }
    }

    private fun toggleAlternatives() {
        showingAlternatives = !showingAlternatives
        
        if (showingAlternatives) {
            showAlternatives()
            binding.showAlternativesButton.text = "Hide Alternatives"
        } else {
            binding.alternativesCard.visibility = View.GONE
            binding.showAlternativesButton.text = "Show Alternatives"
        }
    }

    private fun showAlternatives() {
        strategyRecommendation?.let { recommendation ->
            binding.alternativesCard.visibility = View.VISIBLE
            binding.alternativesContainer.removeAllViews()
            
            val alternatives = recommendation.getEVComparison(5).drop(1).take(4)
            
            alternatives.forEach { detailedEV ->
                val alternativeView = createAlternativeView(detailedEV, recommendation.originalCards)
                binding.alternativesContainer.addView(alternativeView)
            }
        }
    }

    private fun createAlternativeView(detailedEV: ExpectedValueCalculator.DetailedEV, originalCards: List<Card>): View {
        val inflater = LayoutInflater.from(requireContext())
        val view = inflater.inflate(R.layout.item_alternative_strategy, binding.alternativesContainer, false)
        
        val holdText = view.findViewById<TextView>(R.id.alternativeHoldText)
        val evText = view.findViewById<TextView>(R.id.alternativeEVText)
        val reasoningText = view.findViewById<TextView>(R.id.alternativeReasoningText)
        
        val decision = HoldDiscardDecision.fromHoldCombination(detailedEV.holdCombination, originalCards)
        
        holdText.text = decision.getDecisionSummary()
        evText.text = "EV: ${String.format("%.2f", detailedEV.totalExpectedValue)} coins"
        reasoningText.text = decision.reasoning
        
        return view
    }

    private fun showError(message: String) {
        binding.holdMessage.text = "Error"
        binding.expectedValueText.text = message
        binding.reasoningText.text = ""
        binding.currentHandText.text = "Unable to analyze hand"
        binding.currentPayoutText.text = ""
    }
    
    private fun showPartialRecognitionMessage(recognizedCount: Int, totalCount: Int) {
        binding.holdMessage.text = "Need All 5 Cards"
        binding.expectedValueText.text = "Recognized $recognizedCount of $totalCount cards"
        binding.reasoningText.text = "I need all 5 cards identified before I can provide optimal strategy advice. Please use the Fix buttons below to help me learn the unrecognized cards."
        binding.currentHandText.text = "Incomplete hand - strategy unavailable"
        binding.currentPayoutText.text = ""
    }
    
    private fun allCardsHaveHighConfidence(confidences: List<Float>): Boolean {
        // Require all cards to have confidence above 70% for strategy calculation
        return confidences.all { it >= 0.7f }
    }
    
    private fun showLearningHelpIfNeeded() {
        // Show general learning help if any card has low confidence
        val shouldShowHelp = cardConfidences.any { it < 0.7f }
        
        if (shouldShowHelp) {
            binding.learningHelpCard.visibility = View.VISIBLE
            
            // Update help text to be more specific
            val lowConfidenceCount = cardConfidences.count { it < 0.7f }
            val helpText = if (lowConfidenceCount == 1) {
                "I'm unsure about 1 card. Tap the 'Fix' button below it to help me learn!"
            } else {
                "I'm unsure about $lowConfidenceCount cards. Tap the 'Fix' buttons below them to help me learn!"
            }
            // Note: You may need to add a help text view to the layout or update existing text
        } else {
            binding.learningHelpCard.visibility = View.GONE
        }
    }
    
    private fun navigateToCardCorrection(cardIndex: Int = 0) {
        // Navigate to correction for specific card
        val cards = arguments?.getParcelableArrayList<Card>("recognized_cards")
        val displayCards = arguments?.getParcelableArrayList<Card>("display_cards")
        val cardIsValid = arguments?.getBooleanArray("card_is_valid")?.toList() ?: emptyList()
        
        // Use display cards to get the card at the position (which might be placeholder for failed recognition)
        val displayCard = displayCards?.getOrNull(cardIndex)
        val isValid = cardIsValid.getOrNull(cardIndex) ?: false
        val confidence = cardConfidences.getOrNull(cardIndex) ?: 0f
        val cardBitmap = detectedCardBitmaps[cardIndex]
        
        // For failed recognition, pass null for rank/suit so user can select the correct card
        val (rankName, suitName) = if (isValid && displayCard != null) {
            displayCard.rank.name to displayCard.suit.name
        } else {
            null to null
        }
        
        val correctionFragment = UserCorrectionFragment.newInstance(
            recognizedRank = rankName,
            recognizedSuit = suitName,
            confidence = confidence,
            cardIndex = cardIndex,
            cardBitmap = cardBitmap
        )
        
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, correctionFragment)
            .addToBackStack("card_correction")
            .commit()
    }
    
    // Keep the old method for the general help button
    private fun navigateToGeneralCardCorrection() {
        // Find the first card with low confidence
        val lowConfidenceIndex = cardConfidences.indexOfFirst { it < 0.7f }
        val indexToCorrect = if (lowConfidenceIndex >= 0) lowConfidenceIndex else 0
        navigateToCardCorrection(indexToCorrect)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        fun newInstance(recognizedCards: List<Card>, confidences: List<Float> = emptyList()): ResultsFragment {
            val fragment = ResultsFragment()
            val args = Bundle().apply {
                putParcelableArrayList("recognized_cards", ArrayList(recognizedCards))
                putFloatArray("card_confidences", confidences.toFloatArray())
            }
            fragment.arguments = args
            return fragment
        }
        
        // New method to handle partial recognition results
        fun newInstanceFromRecognition(recognizedCards: List<CardRecognitionService.RecognizedCard>): ResultsFragment {
            val fragment = ResultsFragment()
            val args = Bundle().apply {
                // Use "?" as placeholder for unrecognized cards to make failures obvious
                val placeholderCard = Card(com.example.videopokeradviser.model.Rank.TWO, com.example.videopokeradviser.model.Suit.SPADES)
                val cardsForDisplay = recognizedCards.map { it.card ?: placeholderCard }
                val allConfidences = recognizedCards.map { it.confidence }
                
                // Extract card bitmaps from DetectedCard objects
                val cardBitmaps = recognizedCards.map { it.detectedCard?.bitmap }
                
                // Only put successfully recognized cards for strategy calculation  
                val validCards = recognizedCards.mapNotNull { it.card }
                val validCount = validCards.size
                
                putParcelableArrayList("recognized_cards", ArrayList(validCards))
                putParcelableArrayList("display_cards", ArrayList(cardsForDisplay))
                putParcelableArrayList("card_bitmaps", ArrayList(cardBitmaps))
                putFloatArray("card_confidences", allConfidences.toFloatArray())
                putBooleanArray("card_is_valid", recognizedCards.map { it.card != null }.toBooleanArray())
                putBoolean("has_failed_cards", recognizedCards.any { it.card == null })
                putInt("total_card_count", recognizedCards.size)
                putInt("valid_card_count", validCount)  // Actual count of recognized cards
            }
            fragment.arguments = args
            return fragment
        }
    }
}