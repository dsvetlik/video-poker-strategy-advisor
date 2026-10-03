package com.example.videopokeradviser.ui.correction

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.fragment.app.Fragment
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.FragmentUserCorrectionBinding
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit

/**
 * Lets the user set what a card actually is, for cards the vision model read wrong or
 * wasn't sure about - and for entering the whole hand by hand when recognition fails
 * entirely (no signal, no API key).
 *
 * Shows a live preview of the card currently selected rather than a photo of it: the app
 * no longer crops card regions out of the frame, and the user can see the real machine.
 *
 * The result goes straight back to [com.example.videopokeradviser.ui.results.ResultsFragment];
 * nothing is learned or stored.
 */
class UserCorrectionFragment : Fragment() {

    private var _binding: FragmentUserCorrectionBinding? = null
    private val binding get() = _binding!!

    private var recognizedRank: Rank? = null
    private var recognizedSuit: Suit? = null
    private var confidence: Float = 0f
    private var cardIndex: Int = -1

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUserCorrectionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        arguments?.let { args ->
            recognizedRank = args.getString("recognized_rank")?.let { Rank.valueOf(it) }
            recognizedSuit = args.getString("recognized_suit")?.let { Suit.valueOf(it) }
            confidence = args.getFloat("confidence", 0f)
            cardIndex = args.getInt("card_index", -1)
        }

        setupUI()
        setupClickListeners()
    }

    private fun setupUI() {
        val recognizedCard = if (recognizedRank != null && recognizedSuit != null) {
            "${recognizedRank!!.symbol}${recognizedSuit!!.symbol}"
        } else {
            "Unknown"
        }
        binding.recognitionResultText.text =
            getString(R.string.correction_recognition_result, recognizedCard)
        binding.confidenceText.text =
            getString(R.string.correction_confidence, (confidence * 100).toInt())

        val rankAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            Rank.values().map { it.symbol }
        )
        rankAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.rankSpinner.adapter = rankAdapter

        val suitAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            Suit.values().map { "${it.symbol} ${it.displayName}" }
        )
        suitAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.suitSpinner.adapter = suitAdapter

        // Start on whatever was recognized so a wrong suit is a one-tap fix.
        recognizedRank?.let { binding.rankSpinner.setSelection(Rank.values().indexOf(it)) }
        recognizedSuit?.let { binding.suitSpinner.setSelection(Suit.values().indexOf(it)) }

        val onPick = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) =
                updatePreview()

            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
        binding.rankSpinner.onItemSelectedListener = onPick
        binding.suitSpinner.onItemSelectedListener = onPick

        updatePreview()
    }

    /** Mirrors the spinners so the user sees the card they are about to submit. */
    private fun updatePreview() {
        val rank = Rank.values()[binding.rankSpinner.selectedItemPosition]
        val suit = Suit.values()[binding.suitSpinner.selectedItemPosition]

        val color = when (suit) {
            Suit.HEARTS, Suit.DIAMONDS -> Color.RED
            Suit.SPADES, Suit.CLUBS -> Color.BLACK
        }

        binding.previewRankText.text = rank.symbol
        binding.previewSuitText.text = suit.symbol
        binding.previewRankText.setTextColor(color)
        binding.previewSuitText.setTextColor(color)
    }

    private fun setupClickListeners() {
        binding.submitCorrectionButton.setOnClickListener { submitCorrection() }
        binding.cancelButton.setOnClickListener { navigateBack() }
    }

    private fun submitCorrection() {
        val rank = Rank.values()[binding.rankSpinner.selectedItemPosition]
        val suit = Suit.values()[binding.suitSpinner.selectedItemPosition]

        val result = Bundle().apply {
            putInt("card_index", cardIndex)
            putString("corrected_rank", rank.name)
            putString("corrected_suit", suit.name)
        }
        parentFragmentManager.setFragmentResult("card_correction_result", result)

        navigateBack()
    }

    private fun navigateBack() {
        parentFragmentManager.popBackStack()
    }

    companion object {
        fun newInstance(
            recognizedRank: String?,
            recognizedSuit: String?,
            confidence: Float,
            cardIndex: Int
        ): UserCorrectionFragment {
            val fragment = UserCorrectionFragment()
            val args = Bundle().apply {
                recognizedRank?.let { putString("recognized_rank", it) }
                recognizedSuit?.let { putString("recognized_suit", it) }
                putFloat("confidence", confidence)
                putInt("card_index", cardIndex)
            }
            fragment.arguments = args
            return fragment
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
