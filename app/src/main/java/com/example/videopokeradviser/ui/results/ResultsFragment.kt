package com.example.videopokeradviser.ui.results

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
            val cards = args.getParcelableArrayList<Card>("recognized_cards")
            val confidences = args.getFloatArray("card_confidences")?.toList() ?: emptyList()
            if (cards != null) {
                cardConfidences = confidences
                displayRecognizedCards(cards, confidences)
                calculateAndDisplayStrategy(cards)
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

    private fun displayRecognizedCards(cards: List<Card>, confidences: List<Float> = emptyList()) {
        // Clear existing views
        binding.cardsContainer.removeAllViews()
        cardDisplayViews.clear()
        
        // Create card display views
        cards.forEachIndexed { index, card ->
            val cardView = CardDisplayView(requireContext())
            val confidence = confidences.getOrNull(index) ?: 1.0f
            
            cardView.setCardWithConfidence(card, confidence, index)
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
        val card = cards?.getOrNull(cardIndex)
        val confidence = cardConfidences.getOrNull(cardIndex) ?: 0f
        
        if (card != null) {
            val correctionFragment = UserCorrectionFragment.newInstance(
                recognizedRank = card.rank.name,
                recognizedSuit = card.suit.name,
                confidence = confidence,
                cardIndex = cardIndex
            )
            
            parentFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, correctionFragment)
                .addToBackStack("card_correction")
                .commit()
        }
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
    }
}