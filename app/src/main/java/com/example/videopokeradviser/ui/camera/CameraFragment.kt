package com.example.videopokeradviser.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Surface
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.videopokeradviser.R
import com.example.videopokeradviser.databinding.FragmentCameraBinding
import com.example.videopokeradviser.model.Card
import com.example.videopokeradviser.recognition.CardRecognitionService
import com.example.videopokeradviser.ui.results.ResultsFragment
import com.example.videopokeradviser.utils.UprightBitmap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraFragment : Fragment() {
    
    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!
    
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var isFlashOn = false
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var cardRecognitionService: CardRecognitionService
    
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            startCamera()
        } else {
            Toast.makeText(
                requireContext(),
                "Camera permission is required to use this feature",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
    
    private val galleryPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                processImageFromGallery(uri)
            }
        }
    }
    
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCameraBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        cameraExecutor = Executors.newSingleThreadExecutor()
        cardRecognitionService = CardRecognitionService(requireContext())
        
        if (allPermissionsGranted()) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        
        setupClickListeners()
        updateFlashIcon()
    }
    
    private fun setupClickListeners() {
        binding.captureButton.setOnClickListener {
            captureImage()
        }
        
        binding.flashToggleButton.setOnClickListener {
            toggleFlash()
        }
        
        binding.galleryButton.setOnClickListener {
            openGallery()
        }
        
        // Optional: Hide instructions after first interaction
        binding.instructionsText.setOnClickListener {
            binding.instructionsText.visibility = View.GONE
        }
    }
    
    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(requireContext())
        
        cameraProviderFuture.addListener({
            val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()
            
            val preview = Preview.Builder()
                .build()
                .also {
                    it.setSurfaceProvider(binding.previewView.surfaceProvider)
                }
            
            imageCapture = ImageCapture.Builder().build()
            
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            
            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageCapture
                )
                
            } catch (exc: Exception) {
                Log.e(TAG, "Camera binding failed", exc)
                Toast.makeText(
                    requireContext(),
                    "Failed to start camera",
                    Toast.LENGTH_SHORT
                ).show()
            }
            
        }, ContextCompat.getMainExecutor(requireContext()))
    }
    
    private fun captureImage() {
        val imageCapture = imageCapture ?: return

        // Without this the capture keeps whatever rotation was current when the camera was
        // bound, so EXIF does not describe how the phone is being held right now.
        imageCapture.targetRotation = currentDisplayRotation()
        
        val photoFile = File(
            requireContext().externalMediaDirs.firstOrNull(),
            SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US)
                .format(System.currentTimeMillis()) + ".jpg"
        )
        
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
        
        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(requireContext()),
            object : ImageCapture.OnImageSavedCallback {
                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed: ${exception.message}", exception)
                    Toast.makeText(
                        requireContext(),
                        "Photo capture failed: ${exception.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val msg = "Photo capture succeeded: ${output.savedUri}"
                    Toast.makeText(requireContext(), "Photo saved successfully", Toast.LENGTH_SHORT).show()
                    Log.d(TAG, msg)
                    
                    // Hide instructions when processing captured image
                    binding.instructionsText.visibility = View.GONE
                    
                    // Process captured image with card detection
                    processImageWithCardDetection(photoFile)
                }
            }
        )
    }
    
    private fun processImageWithCardDetection(imageFile: File) {
        // Show initial processing message
        activity?.runOnUiThread {
            Toast.makeText(requireContext(), "🔍 Processing image...", Toast.LENGTH_SHORT).show()
        }
        
        cameraExecutor.execute {
            try {
                // Load bitmap from file
                val bitmap = UprightBitmap.fromFile(imageFile.absolutePath)
                if (bitmap != null) {
                    activity?.runOnUiThread {
                        Toast.makeText(requireContext(), "📷 Image loaded: ${bitmap.width}x${bitmap.height}", Toast.LENGTH_SHORT).show()
                    }
                    
                    // Use integrated card recognition service
                    cardRecognitionService.recognizeCardsFromImage(bitmap, object : CardRecognitionService.RecognitionCallback {
                        override fun onSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
                            activity?.runOnUiThread {
                                handleRecognitionSuccess(recognizedCards)
                            }
                        }
                        
                        override fun onPartialSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>, errorMessage: String) {
                            activity?.runOnUiThread {
                                handlePartialRecognitionSuccess(recognizedCards, errorMessage)
                            }
                        }
                        
                        override fun onFailure(exception: Exception) {
                            activity?.runOnUiThread {
                                handleRecognitionFailure(exception)
                            }
                        }
                    })
                } else {
                    activity?.runOnUiThread {
                        Toast.makeText(requireContext(), "Failed to decode captured image", Toast.LENGTH_SHORT).show()
                        Log.e(TAG, "Failed to decode captured image")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing image with card recognition", e)
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), "Error processing image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    
    private fun handleRecognitionSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
        val stats = cardRecognitionService.getRecognitionStats(recognizedCards)
        val successMessage = "🎉 All ${stats.successfulCards} cards recognized!"
        
        Toast.makeText(requireContext(), successMessage, Toast.LENGTH_SHORT).show()
        Log.d(TAG, successMessage)
        
        // Show debug info in toast for easier debugging
        val cardsFound = recognizedCards.mapNotNull { it.card }.joinToString(", ")
        Toast.makeText(requireContext(), "Cards: $cardsFound", Toast.LENGTH_LONG).show()
        
        recognizedCards.forEach { recognizedCard ->
            val cardStr = recognizedCard.card?.toString() ?: "UNKNOWN"
            val confidence = String.format("%.2f", recognizedCard.confidence)
            Log.d(TAG, "Position ${recognizedCard.position}: $cardStr (confidence: $confidence, raw: '${recognizedCard.rawText}')")
        }
        
        Log.d(TAG, "Recognition stats - Success rate: ${String.format("%.1f", stats.successRate * 100)}%, Average confidence: ${String.format("%.2f", stats.averageConfidence)}")
        
        // Navigate to results screen
        navigateToResultsFromRecognition(recognizedCards)
    }
    
    private fun handlePartialRecognitionSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>, errorMessage: String) {
        val stats = cardRecognitionService.getRecognitionStats(recognizedCards)
        val partialMessage = "⚠️ Partial: ${stats.successfulCards}/${stats.totalCards} cards recognized"
        
        Toast.makeText(requireContext(), partialMessage, Toast.LENGTH_SHORT).show()
        Log.w(TAG, "Partial recognition: $errorMessage")
        
        recognizedCards.forEach { recognizedCard ->
            val cardStr = recognizedCard.card?.toString() ?: "FAILED"
            val confidence = String.format("%.2f", recognizedCard.confidence)
            Log.d(TAG, "Position ${recognizedCard.position}: $cardStr (confidence: $confidence, raw: '${recognizedCard.rawText}')")
        }
        
        // Navigate to results screen where user can fix unrecognized cards
        navigateToResultsFromRecognition(recognizedCards)
    }
    
    private fun handleRecognitionFailure(exception: Exception) {
        val failureMessage = "${exception.message ?: "Recognition failed"} - enter cards manually"
        Toast.makeText(requireContext(), failureMessage, Toast.LENGTH_LONG).show()
        Log.e(TAG, "Recognition failure", exception)
        
        // Create empty recognition results and navigate to results screen
        // User can still use the correction interface to identify cards
        val emptyResults = (0 until 5).map { position ->
            CardRecognitionService.RecognizedCard(
                position = position,
                card = null,
                rawText = "",
                confidence = 0.1f
            )
        }
        
        navigateToResultsFromRecognition(emptyResults)
    }
    
    private fun toggleFlash() {
        camera?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                isFlashOn = !isFlashOn
                cam.cameraControl.enableTorch(isFlashOn)
                updateFlashIcon()
                
                val message = if (isFlashOn) "Flash ON" else "Flash OFF"
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(requireContext(), "Flash not available", Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    private fun updateFlashIcon() {
        val flashIcon = if (isFlashOn) {
            android.R.drawable.ic_menu_camera // TODO: Replace with proper flash on icon
        } else {
            android.R.drawable.ic_menu_camera // TODO: Replace with proper flash off icon
        }
        binding.flashToggleButton.setImageResource(flashIcon)
        
        // Update button alpha to indicate state
        binding.flashToggleButton.alpha = if (isFlashOn) 1.0f else 0.6f
    }
    
    private fun openGallery() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"
        galleryPickerLauncher.launch(intent)
    }
    
    private fun processImageFromGallery(uri: Uri) {
        cameraExecutor.execute {
            try {
                val bitmap = UprightBitmap.fromUri(requireContext(), uri)
                
                if (bitmap != null) {
                    activity?.runOnUiThread {
                        Toast.makeText(requireContext(), "Processing image from gallery...", Toast.LENGTH_SHORT).show()
                        // Hide instructions when processing gallery image
                        binding.instructionsText.visibility = View.GONE
                    }
                    
                    cardRecognitionService.recognizeCardsFromImage(bitmap, object : CardRecognitionService.RecognitionCallback {
                        override fun onSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
                            activity?.runOnUiThread {
                                handleRecognitionSuccess(recognizedCards)
                            }
                        }
                        
                        override fun onPartialSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>, errorMessage: String) {
                            activity?.runOnUiThread {
                                handlePartialRecognitionSuccess(recognizedCards, errorMessage)
                            }
                        }
                        
                        override fun onFailure(exception: Exception) {
                            activity?.runOnUiThread {
                                handleRecognitionFailure(exception)
                            }
                        }
                    })
                } else {
                    activity?.runOnUiThread {
                        Toast.makeText(requireContext(), "Failed to load image from gallery", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing gallery image", e)
                activity?.runOnUiThread {
                    Toast.makeText(requireContext(), "Error processing gallery image", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    
    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            view?.display?.rotation ?: Surface.ROTATION_0
        } else {
            requireActivity().windowManager.defaultDisplay.rotation
        }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(
            requireContext(), it
        ) == PackageManager.PERMISSION_GRANTED
    }
    
    private fun navigateToResults(cards: List<Card>, confidences: List<Float> = emptyList()) {
        val resultsFragment = ResultsFragment.newInstance(cards, confidences)
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, resultsFragment)
            .addToBackStack("results")
            .commit()
    }
    
    private fun navigateToResultsFromRecognition(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
        val resultsFragment = ResultsFragment.newInstanceFromRecognition(
            recognizedCards,
            cardRecognitionService.lastDetectedPaytable
        )
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, resultsFragment)
            .addToBackStack("results")
            .commit()
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        cameraExecutor.shutdown()
    }
    
    companion object {
        private const val TAG = "CameraFragment"
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }
}