package com.example.videopokeradviser.ui.correction

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.SheetCardPickerBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import com.example.videopokeradviser.ui.withTextSuits
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/**
 * Lets the user set what a card actually is, for cards the vision model read wrong or
 * wasn't sure about - and for entering the whole hand by hand when recognition fails
 * entirely (no signal, no API key).
 *
 * Opens over the results screen with the card as it was read already selected, so a wrong
 * suit is one tap plus confirm. The result goes back to
 * [com.example.videopokeradviser.ui.results.ResultsFragment] as a fragment result; nothing
 * is learned or stored.
 */
class CardPickerSheet : BottomSheetDialogFragment() {

    private var _binding: SheetCardPickerBinding? = null
    private val binding get() = _binding!!

    private var cardIndex: Int = -1
    private var selectedRank: Rank? = null
    private var selectedSuit: Suit? = null

    private val rankButtons = mutableMapOf<Rank, MaterialButton>()
    private val suitButtons = mutableMapOf<Suit, MaterialButton>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetCardPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        arguments?.let { args ->
            cardIndex = args.getInt(ARG_CARD_INDEX, -1)
            selectedRank = args.getString(ARG_RANK)?.let { Rank.valueOf(it) }
            selectedSuit = args.getString(ARG_SUIT)?.let { Suit.valueOf(it) }
        }

        binding.pickerTitle.text = "Card ${cardIndex + 1}"

        Rank.values().forEach { rank ->
            val row = if (rank.value <= TOP_ROW_MAX_RANK) binding.rankRowTop else binding.rankRowBottom
            val button = choiceButton(rank.symbol, 18f)
            button.setOnClickListener {
                selectedRank = rank
                updateSelection()
            }
            row.addView(button)
            rankButtons[rank] = button
        }

        Suit.values().forEach { suit ->
            val button = choiceButton(suit.symbol.withTextSuits(), 26f)
            button.contentDescription = suit.displayName
            button.setOnClickListener {
                selectedSuit = suit
                updateSelection()
            }
            binding.suitRow.addView(button)
            suitButtons[suit] = button
        }

        binding.useCardButton.setOnClickListener { submit() }
        updateSelection()
    }

    override fun onStart() {
        super.onStart()
        // Open fully: in landscape the default peek height would hide the confirm button.
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }

    private fun choiceButton(label: String, textSizeSp: Float): MaterialButton =
        MaterialButton(requireContext()).apply {
            text = label
            textSize = textSizeSp
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(8)
            layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
        }

    private fun updateSelection() {
        val onSurface = ContextCompat.getColor(requireContext(), R.color.on_surface)
        val redSuit = ContextCompat.getColor(requireContext(), R.color.suit_red_on_dark)

        rankButtons.forEach { (rank, button) -> button.setChosen(rank == selectedRank, onSurface) }
        suitButtons.forEach { (suit, button) ->
            val idleColor = when (suit) {
                Suit.HEARTS, Suit.DIAMONDS -> redSuit
                Suit.SPADES, Suit.CLUBS -> onSurface
            }
            button.setChosen(suit == selectedSuit, idleColor)
        }

        val rank = selectedRank
        val suit = selectedSuit
        binding.useCardButton.isEnabled = rank != null && suit != null
        binding.useCardButton.text = if (rank != null && suit != null) {
            "Use ${Card(rank, suit)}".withTextSuits()
        } else {
            "Pick a rank and a suit"
        }
    }

    private fun MaterialButton.setChosen(chosen: Boolean, idleTextColor: Int) {
        backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(context, if (chosen) R.color.gold else R.color.surface_container_highest)
        )
        setTextColor(if (chosen) ContextCompat.getColor(context, R.color.on_gold) else idleTextColor)
    }

    private fun submit() {
        val rank = selectedRank ?: return
        val suit = selectedSuit ?: return

        val result = Bundle().apply {
            putInt("card_index", cardIndex)
            putString("corrected_rank", rank.name)
            putString("corrected_suit", suit.name)
        }
        parentFragmentManager.setFragmentResult(RESULT_KEY, result)
        dismiss()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onDestroyView() {
        super.onDestroyView()
        rankButtons.clear()
        suitButtons.clear()
        _binding = null
    }

    companion object {
        const val RESULT_KEY = "card_correction_result"

        private const val ARG_CARD_INDEX = "card_index"
        private const val ARG_RANK = "rank"
        private const val ARG_SUIT = "suit"

        /** 2-8 on the first row, 9-A on the second. */
        private const val TOP_ROW_MAX_RANK = 8

        fun newInstance(cardIndex: Int, current: Card?): CardPickerSheet {
            val fragment = CardPickerSheet()
            fragment.arguments = Bundle().apply {
                putInt(ARG_CARD_INDEX, cardIndex)
                current?.let {
                    putString(ARG_RANK, it.rank.name)
                    putString(ARG_SUIT, it.suit.name)
                }
            }
            return fragment
        }
    }
}
