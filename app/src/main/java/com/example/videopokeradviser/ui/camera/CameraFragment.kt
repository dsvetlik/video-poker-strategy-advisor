package com.example.videopokeradviser.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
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
import com.example.videopokeradviser.databinding.FragmentCameraBinding
import com.example.videopokeradviser.recognition.CardRecognitionService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraFragment : Fragment() {
    
    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!
    
    private var imageCapture: ImageCapture? = null
    private lateinit var cameraExecutor: ExecutorService
    private val cardRecognitionService = CardRecognitionService()
    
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
        
        if (allPermissionsGranted()) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        
        binding.captureButton.setOnClickListener {
            captureImage()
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
                cameraProvider.bindToLifecycle(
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
                    
                    // Process captured image with card detection
                    processImageWithCardDetection(photoFile)
                }
            }
        )
    }
    
    private fun processImageWithCardDetection(imageFile: File) {
        cameraExecutor.execute {
            try {
                // Load bitmap from file
                val bitmap = BitmapFactory.decodeFile(imageFile.absolutePath)
                if (bitmap != null) {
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
        val successMessage = "Successfully recognized all ${stats.successfulCards} cards!"
        
        Toast.makeText(requireContext(), successMessage, Toast.LENGTH_SHORT).show()
        Log.d(TAG, successMessage)
        
        recognizedCards.forEach { recognizedCard ->
            val cardStr = recognizedCard.card?.toString() ?: "UNKNOWN"
            val confidence = String.format("%.2f", recognizedCard.confidence)
            Log.d(TAG, "Position ${recognizedCard.position}: $cardStr (confidence: $confidence, raw: '${recognizedCard.rawText}')")
        }
        
        Log.d(TAG, "Recognition stats - Success rate: ${String.format("%.1f", stats.successRate * 100)}%, Average confidence: ${String.format("%.2f", stats.averageConfidence)}")
    }
    
    private fun handlePartialRecognitionSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>, errorMessage: String) {
        val stats = cardRecognitionService.getRecognitionStats(recognizedCards)
        val partialMessage = "Recognized ${stats.successfulCards} of ${stats.totalCards} cards"
        
        Toast.makeText(requireContext(), partialMessage, Toast.LENGTH_LONG).show()
        Log.w(TAG, "Partial recognition: $errorMessage")
        
        recognizedCards.forEach { recognizedCard ->
            val cardStr = recognizedCard.card?.toString() ?: "FAILED"
            val confidence = String.format("%.2f", recognizedCard.confidence)
            Log.d(TAG, "Position ${recognizedCard.position}: $cardStr (confidence: $confidence, raw: '${recognizedCard.rawText}')")
        }
    }
    
    private fun handleRecognitionFailure(exception: Exception) {
        val failureMessage = "Card recognition failed: ${exception.message}"
        Toast.makeText(requireContext(), failureMessage, Toast.LENGTH_LONG).show()
        Log.e(TAG, "Recognition failure", exception)
    }
    
    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(
            requireContext(), it
        ) == PackageManager.PERMISSION_GRANTED
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        cardRecognitionService.cleanup()
        cameraExecutor.shutdown()
    }
    
    companion object {
        private const val TAG = "CameraFragment"
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }
}