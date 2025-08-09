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
import com.example.videopokeradviser.model.Rank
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
        setupFragmentResultListeners()
        loadAndDisplayCards()
    }
    
    private fun setupFragmentResultListeners() {
        // Listen for card correction results
        parentFragmentManager.setFragmentResultListener("card_correction_result", this) { _, bundle ->
            val cardIndex = bundle.getInt("card_index")
            val correctedRank = bundle.getString("corrected_rank")
            val correctedSuit = bundle.getString("corrected_suit")
            
            if (correctedRank != null && correctedSuit != null) {
                updateCorrectedCard(cardIndex, correctedRank, correctedSuit)
            }
        }
    }
    
    private fun updateCorrectedCard(cardIndex: Int, rankName: String, suitName: String) {
        try {
            val correctedCard = Card(
                Rank.valueOf(rankName),
                com.example.videopokeradviser.model.Suit.valueOf(suitName)
            )
            
            // Update the arguments with corrected card
            arguments?.let { args ->
                val displayCards = args.getParcelableArrayList<Card?>("display_cards")?.toMutableList()
                val validCards = args.getParcelableArrayList<Card>("recognized_cards")?.toMutableList()
                val cardIsValid = args.getBooleanArray("card_is_valid")?.toMutableList()
                
                if (displayCards != null && cardIndex < displayCards.size) {
                    displayCards[cardIndex] = correctedCard
                    
                    // Update valid cards list
                    if (validCards != null && cardIsValid != null) {
                        // Add to valid cards if not already there
                        val validCount = cardIsValid.count { it }
                        if (cardIndex >= validCount) {
                            validCards.add(correctedCard)
                        } else {
                            // Replace existing valid card at position
                            val validIndex = cardIsValid.take(cardIndex + 1).count { it } - 1
                            if (validIndex >= 0 && validIndex < validCards.size) {
                                validCards[validIndex] = correctedCard
                            }
                        }
                        
                        // Mark card as valid
                        cardIsValid[cardIndex] = true
                        
                        // Update arguments
                        args.putParcelableArrayList("display_cards", ArrayList(displayCards))
                        args.putParcelableArrayList("recognized_cards", ArrayList(validCards))
                        args.putBooleanArray("card_is_valid", cardIsValid.toBooleanArray())
                        args.putInt("valid_card_count", validCards.size)
                    }
                    
                    // Reset strategy to force recalculation
                    strategyRecommendation = null
                    
                    // Refresh display
                    loadAndDisplayCards()
                    
                    android.widget.Toast.makeText(requireContext(), 
                        "Card $cardIndex updated to ${correctedCard}", 
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ResultsFragment", "Error updating corrected card", e)
            android.widget.Toast.makeText(requireContext(), 
                "Error updating card: ${e.message}", 
                android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Refresh display when returning from correction interface
        // Reset strategy recommendation to force recalculation
        strategyRecommendation = null
        loadAndDisplayCards()
    }
    
    private fun loadAndDisplayCards() {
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
                
                // Always show confirmation message - require user confirmation for strategy
                showPartialRecognitionMessage(validCardCount, totalCardCount)
                
                // Hide learning help card - individual card corrections are sufficient
                binding.learningHelpCard.visibility = View.GONE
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
        
        // Help learn button removed - individual card corrections are sufficient
    }

    private fun displayRecognizedCards(cards: List<Card?>, confidences: List<Float> = emptyList(), cardIsValid: List<Boolean> = emptyList()) {
        // Clear existing views
        binding.cardsContainer.removeAllViews()
        cardDisplayViews.clear()
        
        // Create card display views
        cards.forEachIndexed { index, card ->
            val cardView = CardDisplayView(requireContext())
            val confidence = confidences.getOrNull(index) ?: 1.0f
            val isValid = cardIsValid.getOrNull(index) ?: (card != null)
            
            if (isValid && card != null) {
                // Show recognized card normally
                cardView.setCardWithConfidence(card, confidence, index)
            } else {
                // Show as unrecognized (null card) with actual confidence to trigger appropriate UI
                cardView.setCardWithConfidence(null, confidence, index)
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
        // Check if this is a strategy request (when no strategy is calculated yet)
        if (strategyRecommendation == null) {
            // User is confirming cards and requesting strategy calculation
            val displayCards = arguments?.getParcelableArrayList<Card?>("display_cards")
            
            if (displayCards != null && displayCards.size == 5) {
                // Check if all cards are recognized (not null)
                val allCardsRecognized = displayCards.all { it != null }
                
                if (allCardsRecognized) {
                    // Calculate strategy with confirmed cards
                    val confirmedCards = displayCards.filterNotNull()
                    calculateAndDisplayStrategy(confirmedCards)
                    binding.showAlternativesButton.text = "Show Alternatives"
                    
                    // Individual card corrections are sufficient - no need for general help
                    
                    // Show success message
                    android.widget.Toast.makeText(requireContext(), 
                        "Cards confirmed! Here's your optimal strategy.", 
                        android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    // Show error if trying to get strategy with unrecognized cards
                    val unrecognizedCount = displayCards.count { it == null }
                    android.widget.Toast.makeText(requireContext(), 
                        "Please fix the $unrecognizedCount unrecognized cards (shown as '?') before getting strategy advice", 
                        android.widget.Toast.LENGTH_LONG).show()
                }
                return
            }
        }
        
        // Normal alternatives toggle behavior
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
        // Always show confirmation message regardless of count
        binding.holdMessage.text = "Confirm Cards Are Correct"
        binding.expectedValueText.text = "" // Remove recognition count text
        binding.reasoningText.text = "Please verify the cards above are correctly identified. Tap any incorrect cards to fix them."
        binding.currentHandText.text = "Ready for strategy advice?"
        binding.currentPayoutText.text = ""
        
        // Always enable strategy button but require confirmation
        binding.showAlternativesButton.text = "Confirm & Get Strategy"
        binding.showAlternativesButton.isEnabled = true
    }
    
    private fun allCardsHaveHighConfidence(confidences: List<Float>): Boolean {
        // Require all cards to have confidence above 70% for strategy calculation
        return confidences.all { it >= 0.7f }
    }
    
    // showLearningHelpIfNeeded() removed - individual card corrections are sufficient
    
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
        
        // Get debug info from stored arrays
        val templateSources = arguments?.getStringArray("template_sources")
        val templatePaths = arguments?.getStringArray("template_paths")
        val suitDetectorResults = arguments?.getStringArray("suit_detector_results")
        val suitsMatchResults = arguments?.getBooleanArray("suits_match_results")
        
        val templateSource = templateSources?.getOrNull(cardIndex)
        val templatePath = templatePaths?.getOrNull(cardIndex)
        val suitDetectorResult = suitDetectorResults?.getOrNull(cardIndex)
        val suitsMatch = suitsMatchResults?.getOrNull(cardIndex)
        
        val correctionFragment = UserCorrectionFragment.newInstance(
            recognizedRank = rankName,
            recognizedSuit = suitName,
            confidence = confidence,
            cardIndex = cardIndex,
            cardBitmap = cardBitmap,
            templateSource = templateSource,
            templatePath = templatePath,
            suitDetectorResult = suitDetectorResult,
            suitsMatch = suitsMatch
        )
        
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, correctionFragment)
            .addToBackStack("card_correction")
            .commit()
    }
    
    // navigateToGeneralCardCorrection() removed - individual card corrections are sufficient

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
                // Don't use placeholder cards - use actual recognized cards or null
                val cardsForDisplay = recognizedCards.map { it.card }
                val allConfidences = recognizedCards.map { it.confidence }
                
                // Extract card bitmaps from DetectedCard objects
                val cardBitmaps = recognizedCards.map { it.detectedCard?.bitmap }
                
                // Store debug information arrays
                val templateSources = recognizedCards.map { it.templateSource }
                val templatePaths = recognizedCards.map { it.templatePath }
                val suitDetectorResults = recognizedCards.map { it.suitDetectorResult }
                val suitsMatchResults = recognizedCards.map { it.suitsMatch }
                
                // Only put successfully recognized cards for strategy calculation  
                val validCards = recognizedCards.mapNotNull { it.card }
                val validCount = validCards.size
                
                putParcelableArrayList("recognized_cards", ArrayList(validCards))
                putParcelableArrayList("display_cards", ArrayList(cardsForDisplay))
                putParcelableArrayList("card_bitmaps", ArrayList(cardBitmaps))
                putFloatArray("card_confidences", allConfidences.toFloatArray())
                putStringArray("template_sources", templateSources.toTypedArray())
                putStringArray("template_paths", templatePaths.toTypedArray())
                putStringArray("suit_detector_results", suitDetectorResults.toTypedArray())
                putBooleanArray("suits_match_results", suitsMatchResults.map { it ?: false }.toBooleanArray())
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