package com.example.videopokeradviser.ui.results

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.FragmentResultsBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import com.example.videopokeradviser.recognition.CardRecognitionService
import com.example.videopokeradviser.ui.correction.CardPickerSheet
import com.example.videopokeradviser.ui.withTextSuits
import com.example.videopokeradviser.strategy.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Shows the hand that was read, the machine it was read from, and which cards to hold.
 *
 * The recommendation needs no confirmation step: it appears as soon as there is a full hand
 * and is recalculated whenever a card is corrected.
 */
class ResultsFragment : Fragment() {

    private var _binding: FragmentResultsBinding? = null
    private val binding get() = _binding!!
    
    private var strategyRecommendation: StrategyRecommendation? = null
    private val cardDisplayViews = mutableListOf<CardDisplayView>()
    private val strategyEngine = StrategyEngine()
    private var strategyJob: Job? = null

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
        
        binding.analyzeAgainButton.setOnClickListener {
            // Navigate back to camera
            parentFragmentManager.popBackStack()
        }
        
        parentFragmentManager.setFragmentResultListener(CardPickerSheet.RESULT_KEY, this) { _, bundle ->
            val cardIndex = bundle.getInt("card_index")
            val correctedRank = bundle.getString("corrected_rank")
            val correctedSuit = bundle.getString("corrected_suit")
            
            if (correctedRank != null && correctedSuit != null) {
                updateCorrectedCard(cardIndex, Card(Rank.valueOf(correctedRank), Suit.valueOf(correctedSuit)))
            }
        }
        
        displayMachineInfo()
        loadAndDisplayCards()
    }
    
    /** The hand as currently known; null where a card still has to be entered. */
    private fun currentCards(): List<Card?> =
        arguments?.getParcelableArrayList<Card?>(ARG_CARDS) ?: emptyList()
    
    private fun updateCorrectedCard(cardIndex: Int, correctedCard: Card) {
        val args = arguments ?: return
        val cards = currentCards().toMutableList()
        if (cardIndex !in cards.indices) return
        
        val wasMissing = cards[cardIndex] == null
        cards[cardIndex] = correctedCard
        args.putParcelableArrayList(ARG_CARDS, ArrayList(cards))
        
        // The user set this card, so it is no longer in doubt
        args.getFloatArray(ARG_CONFIDENCES)?.let { confidences ->
            if (cardIndex < confidences.size) confidences[cardIndex] = 1.0f
        }
        
        loadAndDisplayCards()
        
        // Entering a hand by hand: move straight on to the next empty card
        if (wasMissing) {
            val nextMissing = cards.indexOfFirst { it == null }
            if (nextMissing >= 0) openCardPicker(nextMissing)
        }
    }
    
    private fun loadAndDisplayCards() {
        val cards = currentCards()
        val confidences = arguments?.getFloatArray(ARG_CONFIDENCES)?.toList() ?: emptyList()

        displayCards(cards, confidences)
        showCardsHint(cards, confidences)

        strategyJob?.cancel()
        strategyRecommendation = null
        val hand = cards.filterNotNull()
        when {
            hand.size != 5 -> showAwaitingCards(cards.size - hand.size)
            hand.toSet().size != 5 -> showNoRecommendation(
                "Same card twice",
                "A hand cannot contain the same card twice. Tap one of them to correct it."
            )
            else -> calculateAndDisplayStrategy(hand)
        }
    }

    /** Shows the game and pay table read off the machine, and applies the pay table. */
    private fun displayMachineInfo() {
        val detectedGame = arguments?.getString(ARG_GAME)
        val detectedLabel = arguments?.getString(ARG_PAYTABLE)

        // Use the pay table read off the machine when it matches a known preset;
        // otherwise keep the default, since the wrong table gives the wrong advice.
        val detectedTable = PayoutTable.fromDetectedLabel(detectedLabel)
        if (detectedTable != null) {
            strategyEngine.setPayoutTable(detectedTable)
            android.util.Log.d("ResultsFragment", "Applied detected pay table: ${detectedTable.name}")
        }
        val table = strategyEngine.getCurrentPayoutTable()
        val payouts = "${table.fullHouse}/${table.flush}"
        val tableReturn = table.getExpectedReturn()
            ?.let { " · returns ${String.format("%.2f", it * 100)}% with perfect play" }
            .orEmpty()

        // The model sometimes names the game only inside the pay table label.
        val game = detectedGame
            ?: GameVariant.JACKS_OR_BETTER.takeIf { GameVariant.isJacksOrBetter(detectedLabel) }

        binding.gameText.text = game ?: "Game not detected"
        binding.paytableText.text = when {
            detectedTable != null -> "Pay table $payouts$tableReturn"
            !detectedLabel.isNullOrBlank() ->
                "Pay table read as \"$detectedLabel\", which I don't know. Assuming $payouts$tableReturn"
            else -> "Pay table not readable. Assuming $payouts$tableReturn"
        }

        val warning = when {
            game == null -> "Assuming ${GameVariant.JACKS_OR_BETTER}. The advice is wrong in places for other games."
            !GameVariant.isJacksOrBetter(game) ->
                "Only ${GameVariant.JACKS_OR_BETTER} is supported so far. " +
                    "The advice below is ${GameVariant.JACKS_OR_BETTER} strategy and will be wrong in places for this game."
            else -> null
        }
        binding.gameWarningText.text = warning
        binding.gameWarningText.visibility = if (warning != null) View.VISIBLE else View.GONE
    }

    private fun displayCards(cards: List<Card?>, confidences: List<Float>) {
        binding.cardsContainer.removeAllViews()
        cardDisplayViews.clear()
        
        val margin = (CARD_MARGIN_DP * resources.displayMetrics.density).roundToInt()
        cards.forEachIndexed { index, card ->
            val cardView = CardDisplayView(requireContext())
            cardView.setCardWithConfidence(card, confidences.getOrNull(index) ?: 1.0f, index)
            cardView.setOnCardClickListener { cardIndex -> openCardPicker(cardIndex) }
            
            val layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            layoutParams.setMargins(margin, 0, margin, 0)
            
            binding.cardsContainer.addView(cardView, layoutParams)
            cardDisplayViews.add(cardView)
        }
    }

    private fun showCardsHint(cards: List<Card?>, confidences: List<Float>) {
        val unsure = cards.indices.filter { index ->
            cards[index] != null && (confidences.getOrNull(index) ?: 1.0f) < CardDisplayView.REVIEW_THRESHOLD
        }
        if (unsure.isEmpty()) {
            binding.cardsHintText.text =
                if (cards.any { it == null }) "Tap a ? card to enter it" else "Tap any card to correct it"
            binding.cardsHintText.setTextColor(ContextCompat.getColor(requireContext(), R.color.on_surface_variant))
        } else {
            val positions = unsure.joinToString(", ") { "${it + 1}" }
            binding.cardsHintText.text =
                "Not sure about card${if (unsure.size > 1) "s" else ""} $positions - check and tap to correct"
            binding.cardsHintText.setTextColor(ContextCompat.getColor(requireContext(), R.color.warning))
        }
    }

    private fun calculateAndDisplayStrategy(cards: List<Card>) {
        strategyJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                val recommendation = strategyEngine.getOptimalStrategy(cards)
                strategyRecommendation = recommendation
                displayStrategy(recommendation)
                updateCardHoldStates(recommendation.decision)
                showAlternatives(recommendation)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNoRecommendation("No recommendation", "Error calculating strategy: ${e.message}")
            }
        }
    }

    private fun displayStrategy(recommendation: StrategyRecommendation) {
        binding.holdMessage.text = recommendation.getHoldMessage().withTextSuits()
        binding.expectedValueText.text = recommendation.getExpectedValueMessage()
        binding.reasoningText.text = recommendation.getValueExplanation()
        binding.currentHandText.text = recommendation.getCurrentPayoutMessage(recommendation.payoutTable)
        binding.expectedValueText.visibility = View.VISIBLE
        binding.currentHandText.visibility = View.VISIBLE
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

    /** Lists the next best holds with how much each gives up against the recommended one. */
    private fun showAlternatives(recommendation: StrategyRecommendation) {
        binding.alternativesContainer.removeAllViews()
        
        // Exclude the recommended hold explicitly rather than assuming it sorts first.
        val best = recommendation.optimalHold
        val alternatives = recommendation.allCombinations
            .filter { it.holdPositions != best.holdPositions }
            .sortedByDescending { it.expectedValue }
            .take(ALTERNATIVES_SHOWN)
        
        alternatives.forEach { combination ->
            val view = layoutInflater.inflate(R.layout.item_alternative_strategy, binding.alternativesContainer, false)
            val decision = HoldDiscardDecision.fromHoldCombination(combination, recommendation.originalCards)
            val shortfall = best.expectedValue - combination.expectedValue
            
            view.findViewById<TextView>(R.id.alternativeHoldText).text = decision.getDecisionSummary().withTextSuits()
            view.findViewById<TextView>(R.id.alternativeEVText).text =
                "${String.format("%.2f", combination.expectedValue)}  (−${String.format("%.2f", shortfall)})"
            
            binding.alternativesContainer.addView(view)
        }
        binding.alternativesSection.visibility = if (alternatives.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showNoRecommendation(headline: String, detail: String) {
        binding.holdMessage.text = headline
        binding.reasoningText.text = detail
        binding.expectedValueText.visibility = View.GONE
        binding.currentHandText.visibility = View.GONE
        binding.alternativesSection.visibility = View.GONE
    }
    
    /** Recognition failed or was incomplete: the hand has to be filled in by hand first. */
    private fun showAwaitingCards(missingCount: Int) {
        showNoRecommendation(
            "Enter the missing card${if (missingCount > 1) "s" else ""}",
            "Tap a ? card to set it. The recommendation appears as soon as all five are filled in."
        )
    }
    
    private fun openCardPicker(cardIndex: Int) {
        if (parentFragmentManager.isStateSaved) return
        CardPickerSheet.newInstance(cardIndex, currentCards().getOrNull(cardIndex))
            .show(parentFragmentManager, "card_picker")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_CARDS = "display_cards"
        private const val ARG_CONFIDENCES = "card_confidences"
        private const val ARG_PAYTABLE = "detected_paytable"
        private const val ARG_GAME = "detected_game"

        private const val CARD_MARGIN_DP = 3
        private const val ALTERNATIVES_SHOWN = 3

        /** Cards that could not be read are passed as null and entered by hand. */
        fun newInstanceFromRecognition(
            recognizedCards: List<CardRecognitionService.RecognizedCard>,
            detectedPaytable: String? = null,
            detectedGame: String? = null
        ): ResultsFragment {
            val fragment = ResultsFragment()
            fragment.arguments = Bundle().apply {
                putParcelableArrayList(ARG_CARDS, ArrayList(recognizedCards.map { it.card }))
                putFloatArray(ARG_CONFIDENCES, recognizedCards.map { it.confidence }.toFloatArray())
                detectedPaytable?.let { putString(ARG_PAYTABLE, it) }
                detectedGame?.let { putString(ARG_GAME, it) }
            }
            return fragment
        }
    }
}
