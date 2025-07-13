package com.example.videopokeradviser.ui.correction

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.FragmentUserCorrectionBinding
import com.example.videopokeradviser.model.Rank
import com.example.videopokeradviser.model.Suit
import com.example.videopokeradviser.recognition.LearningTemplateRecognizer

/**
 * Fragment for user correction of misrecognized cards.
 * 
 * Allows users to correct card recognition errors, which are then used
 * to train the learning template system for improved future accuracy.
 */
class UserCorrectionFragment : Fragment() {
    
    private var _binding: FragmentUserCorrectionBinding? = null
    private val binding get() = _binding!!
    
    private lateinit var learningRecognizer: LearningTemplateRecognizer
    
    private var cardImage: Bitmap? = null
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
        
        learningRecognizer = LearningTemplateRecognizer(requireContext())
        
        // Get arguments passed from ResultsFragment
        arguments?.let { args ->
            recognizedRank = args.getString("recognized_rank")?.let { Rank.valueOf(it) }
            recognizedSuit = args.getString("recognized_suit")?.let { Suit.valueOf(it) }
            confidence = args.getFloat("confidence", 0f)
            cardIndex = args.getInt("card_index", -1)
            cardImage = args.getParcelable("card_bitmap")
        }
        
        setupUI()
        setupClickListeners()
    }
    
    private fun setupUI() {
        // Display the actual card image if available
        if (cardImage != null) {
            binding.cardImageView.setImageBitmap(cardImage)
        } else {
            // Fallback to placeholder if no image available
            binding.cardImageView.setImageResource(R.drawable.ic_card_placeholder)
        }
        
        // Show current recognition result
        val recognizedCard = if (recognizedRank != null && recognizedSuit != null) {
            "$recognizedRank$recognizedSuit"
        } else {
            "Unknown"
        }
        
        binding.recognitionResultText.text = getString(
            R.string.correction_recognition_result,
            recognizedCard
        )
        
        // Show confidence
        val confidencePercent = (confidence * 100).toInt()
        binding.confidenceText.text = getString(
            R.string.correction_confidence,
            confidencePercent
        )
        
        // Setup rank spinner
        val rankAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            Rank.values().map { it.symbol }
        )
        rankAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.rankSpinner.adapter = rankAdapter
        
        // Setup suit spinner
        val suitAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            Suit.values().map { "${it.symbol} ${it.displayName}" }
        )
        suitAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.suitSpinner.adapter = suitAdapter
        
        // Setup machine type spinner
        val machineTypeAdapter = ArrayAdapter.createFromResource(
            requireContext(),
            R.array.machine_types,
            android.R.layout.simple_spinner_item
        )
        machineTypeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.machineTypeSpinner.adapter = machineTypeAdapter
        
        // Pre-select current recognition if available
        recognizedRank?.let { rank ->
            val rankPosition = Rank.values().indexOf(rank)
            binding.rankSpinner.setSelection(rankPosition)
        }
        
        recognizedSuit?.let { suit ->
            val suitPosition = Suit.values().indexOf(suit)
            binding.suitSpinner.setSelection(suitPosition)
        }
        
        // Default machine type to "Unknown Machine" (first option)
        binding.machineTypeSpinner.setSelection(0)
        
        // Show correction section by default if confidence is low
        if (confidence < 0.8f) {
            binding.correctionSection.visibility = View.VISIBLE
            binding.correctButton.visibility = View.GONE
        } else {
            binding.correctionSection.visibility = View.GONE
            binding.correctButton.visibility = View.VISIBLE
        }
    }
    
    private fun setupClickListeners() {
        // "Correct" button - recognition is accurate
        binding.correctButton.setOnClickListener {
            if (recognizedRank != null && recognizedSuit != null) {
                // For positive examples, use the selected machine type if available
                val selectedMachineTypePosition = binding.machineTypeSpinner.selectedItemPosition
                val selectedMachineType = if (selectedMachineTypePosition >= 0) {
                    getSelectedMachineType(selectedMachineTypePosition)
                } else null
                val selectedManufacturer = if (selectedMachineTypePosition >= 0) {
                    getSelectedManufacturer(selectedMachineTypePosition)
                } else null
                
                // Recognition was correct, still learn from this positive example
                learnFromCorrection(recognizedRank!!, recognizedSuit!!, selectedMachineType, selectedManufacturer, isPositiveExample = true)
            } else {
                // Can't confirm without valid recognition
                Toast.makeText(
                    requireContext(),
                    "Cannot confirm - no valid recognition to learn from",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        
        // "This is actually" button - show correction interface
        binding.showCorrectionButton.setOnClickListener {
            binding.correctionSection.visibility = View.VISIBLE
            binding.correctButton.visibility = View.GONE
        }
        
        // "Submit Correction" button
        binding.submitCorrectionButton.setOnClickListener {
            submitCorrection()
        }
        
        // "Skip" button - don't learn from this example
        binding.skipButton.setOnClickListener {
            Toast.makeText(
                requireContext(),
                "Skipped learning from this card",
                Toast.LENGTH_SHORT
            ).show()
            navigateBack()
        }
        
        // Cancel button
        binding.cancelButton.setOnClickListener {
            navigateBack()
        }
    }
    
    private fun submitCorrection() {
        val selectedRankPosition = binding.rankSpinner.selectedItemPosition
        val selectedSuitPosition = binding.suitSpinner.selectedItemPosition
        val selectedMachineTypePosition = binding.machineTypeSpinner.selectedItemPosition
        
        if (selectedRankPosition < 0 || selectedSuitPosition < 0 || selectedMachineTypePosition < 0) {
            Toast.makeText(
                requireContext(),
                "Please select rank, suit, and machine type",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        
        val correctRank = Rank.values()[selectedRankPosition]
        val correctSuit = Suit.values()[selectedSuitPosition]
        val selectedMachineType = getSelectedMachineType(selectedMachineTypePosition)
        val selectedManufacturer = getSelectedManufacturer(selectedMachineTypePosition)
        
        learnFromCorrection(correctRank, correctSuit, selectedMachineType, selectedManufacturer, isPositiveExample = false)
    }
    
    private fun learnFromCorrection(
        correctRank: Rank,
        correctSuit: Suit,
        machineType: String? = null,
        manufacturer: String? = null,
        isPositiveExample: Boolean
    ) {
        val cardBitmap = cardImage
        if (cardBitmap == null) {
            Toast.makeText(
                requireContext(),
                "Error: No card image available for learning",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        
        // Use user-selected machine type or fall back to detection
        val finalMachineType = machineType ?: run {
            val (detectedManufacturer, detectedMachineType) = learningRecognizer.suggestMachineType(cardBitmap)
            Log.d("UserCorrection", "Brightness-based detection suggests: $detectedManufacturer, $detectedMachineType (used as fallback)")
            detectedMachineType
        }
        
        val finalManufacturer = manufacturer ?: run {
            val (detectedManufacturer, _) = learningRecognizer.suggestMachineType(cardBitmap)
            detectedManufacturer
        }
        
        val success = learningRecognizer.learnFromCorrection(
            cardBitmap,
            correctRank,
            correctSuit,
            finalMachineType,
            manufacturer = finalManufacturer,
            machineModel = finalMachineType // Using machine type as model for now
        )
        
        if (success) {
            val message = if (isPositiveExample) {
                "Thanks! I've learned from this correct recognition."
            } else {
                "Thanks! I'll remember that this card is $correctRank$correctSuit next time."
            }
            
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            
            // Show learning success feedback
            binding.learningFeedbackText.apply {
                text = message
                visibility = View.VISIBLE
            }
            
            // Navigate back after a short delay
            binding.root.postDelayed({
                navigateBack()
            }, 2000)
            
        } else {
            Toast.makeText(
                requireContext(),
                "Error: Failed to learn from this correction",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    
    private fun getSelectedMachineType(position: Int): String {
        val machineTypeValues = resources.getStringArray(R.array.machine_type_values)
        return if (position >= 0 && position < machineTypeValues.size) {
            machineTypeValues[position]
        } else {
            "unknown"
        }
    }
    
    private fun getSelectedManufacturer(position: Int): String {
        val manufacturerValues = resources.getStringArray(R.array.machine_manufacturers)
        return if (position >= 0 && position < manufacturerValues.size) {
            manufacturerValues[position]
        } else {
            "unknown"
        }
    }
    
    private fun navigateBack() {
        parentFragmentManager.popBackStack()
    }
    
    companion object {
        fun newInstance(
            recognizedRank: String?,
            recognizedSuit: String?,
            confidence: Float,
            cardIndex: Int,
            cardBitmap: Bitmap? = null
        ): UserCorrectionFragment {
            val fragment = UserCorrectionFragment()
            val args = Bundle().apply {
                recognizedRank?.let { putString("recognized_rank", it) }
                recognizedSuit?.let { putString("recognized_suit", it) }
                putFloat("confidence", confidence)
                putInt("card_index", cardIndex)
                cardBitmap?.let { putParcelable("card_bitmap", it) }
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

