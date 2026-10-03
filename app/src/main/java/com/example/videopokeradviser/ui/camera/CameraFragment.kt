package com.example.videopokeradviser.ui.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.OrientationEventListener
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
import com.example.videopokeradviser.recognition.CardRecognitionService
import com.example.videopokeradviser.ui.results.ResultsFragment
import com.example.videopokeradviser.utils.UprightBitmap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class CameraFragment : Fragment() {

    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!

    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var isFlashOn = false
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var cardRecognitionService: CardRecognitionService

    /** The photo currently being read, kept so a failed read can be retried without retaking it. */
    private var pendingBitmap: Bitmap? = null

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

        binding.instructionsText.setOnClickListener {
            binding.instructionsText.visibility = View.GONE
        }

        binding.retryButton.setOnClickListener {
            val bitmap = pendingBitmap ?: return@setOnClickListener
            showProcessing()
            cameraExecutor.execute { recognize(bitmap) }
        }

        binding.manualEntryButton.setOnClickListener {
            navigateToManualEntry()
        }

        binding.retakeButton.setOnClickListener {
            hideProcessing()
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
        imageCapture.targetRotation = deviceRotation ?: currentDisplayRotation()

        val photoFile = File(
            requireContext().externalMediaDirs.firstOrNull(),
            SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US)
                .format(System.currentTimeMillis()) + ".jpg"
        )

        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        // Freeze on what the viewfinder shows now; the saved photo takes a moment to arrive.
        showProcessing(binding.previewView.bitmap)

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(requireContext()),
            object : ImageCapture.OnImageSavedCallback {
                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed: ${exception.message}", exception)
                    if (_binding == null) return
                    hideProcessing()
                    Toast.makeText(
                        requireContext(),
                        "Photo capture failed: ${exception.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }

                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    Log.d(TAG, "Photo capture succeeded: ${output.savedUri}")
                    loadAndRecognize(showAsFrozenFrame = false) {
                        UprightBitmap.fromFile(photoFile.absolutePath)
                    }
                }
            }
        )
    }

    private fun processImageFromGallery(uri: Uri) {
        val context = requireContext().applicationContext
        showProcessing(null)
        loadAndRecognize(showAsFrozenFrame = true) {
            UprightBitmap.fromUri(context, uri)
        }
    }

    /** Decodes the photo off the main thread, then sends it for recognition. */
    private fun loadAndRecognize(showAsFrozenFrame: Boolean, load: () -> Bitmap?) {
        cameraExecutor.execute {
            val bitmap = try {
                load()
            } catch (e: Exception) {
                Log.e(TAG, "Error loading image", e)
                null
            }

            if (bitmap == null) {
                onUi {
                    hideProcessing()
                    Toast.makeText(requireContext(), "Could not load that image", Toast.LENGTH_SHORT).show()
                }
                return@execute
            }

            pendingBitmap = bitmap
            if (showAsFrozenFrame) {
                val preview = scaledForDisplay(bitmap)
                onUi { binding.frozenFrame.setImageBitmap(preview) }
            }
            recognize(bitmap)
        }
    }

    /** Blocks on the network call, so this must run on [cameraExecutor]. */
    private fun recognize(bitmap: Bitmap) {
        cardRecognitionService.recognizeCardsFromImage(bitmap, object : CardRecognitionService.RecognitionCallback {
            override fun onSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
                onUi { navigateToResults(recognizedCards) }
            }

            override fun onPartialSuccess(recognizedCards: List<CardRecognitionService.RecognizedCard>, errorMessage: String) {
                Log.w(TAG, "Partial recognition: $errorMessage")
                onUi { navigateToResults(recognizedCards) }
            }

            override fun onFailure(exception: Exception) {
                Log.e(TAG, "Recognition failure", exception)
                onUi { showFailure(exception.message ?: "Could not read the cards") }
            }
        })
    }

    /** Runs [block] on the main thread, unless the view has gone away in the meantime. */
    private fun onUi(block: () -> Unit) {
        activity?.runOnUiThread {
            if (_binding != null && isAdded) block()
        }
    }

    /** Covers the camera with a frozen frame and a spinner while the cards are being read. */
    private fun showProcessing(frame: Bitmap?) {
        binding.frozenFrame.setImageBitmap(frame)
        showProcessing()
    }

    private fun showProcessing() {
        binding.processingOverlay.visibility = View.VISIBLE
        binding.processingSpinner.visibility = View.VISIBLE
        binding.processingText.text = "Reading cards…"
        setFailureActionsVisible(false)
    }

    /** Keeps the frozen frame up and offers a retry, manual entry, or a new photo. */
    private fun showFailure(message: String) {
        binding.processingSpinner.visibility = View.GONE
        binding.processingText.text = message
        setFailureActionsVisible(true)
    }

    private fun hideProcessing() {
        binding.processingOverlay.visibility = View.GONE
        binding.frozenFrame.setImageBitmap(null)
        pendingBitmap = null
    }

    private fun setFailureActionsVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        binding.retryButton.visibility = visibility
        binding.manualEntryButton.visibility = visibility
        binding.retakeButton.visibility = visibility
    }

    /** A copy small enough to draw; full-size photos can exceed what a view will render. */
    private fun scaledForDisplay(bitmap: Bitmap): Bitmap {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        if (longEdge <= FROZEN_FRAME_MAX_EDGE) return bitmap
        val factor = FROZEN_FRAME_MAX_EDGE.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * factor).roundToInt().coerceAtLeast(1),
            (bitmap.height * factor).roundToInt().coerceAtLeast(1),
            true
        )
    }

    private fun toggleFlash() {
        camera?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                isFlashOn = !isFlashOn
                cam.cameraControl.enableTorch(isFlashOn)
                updateFlashIcon()
            } else {
                Toast.makeText(requireContext(), "Flash not available", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateFlashIcon() {
        binding.flashToggleButton.setImageResource(
            if (isFlashOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
        )
        binding.flashToggleButton.contentDescription = if (isFlashOn) "Turn flash off" else "Turn flash on"
    }

    private fun openGallery() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"
        galleryPickerLauncher.launch(intent)
    }

    /**
     * How the phone is physically held, from the accelerometer; null until it first reports.
     *
     * The display rotation is not enough: with auto-rotate off it stays at portrait however
     * the phone is held, so a landscape photo was tagged as portrait and then "corrected"
     * onto its side before being sent. Sideways cards read badly - 6s and 9s swap.
     */
    private var deviceRotation: Int? = null

    private val orientationListener by lazy {
        object : OrientationEventListener(requireContext()) {
            override fun onOrientationChanged(degrees: Int) {
                // Unknown means the phone is lying flat; keep the last real reading.
                if (degrees == ORIENTATION_UNKNOWN) return
                deviceRotation = when (degrees) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        orientationListener.enable()
    }

    override fun onStop() {
        orientationListener.disable()
        super.onStop()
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

    /** Opens the results screen with five empty cards for the user to fill in. */
    private fun navigateToManualEntry() {
        val emptyCards = (0 until 5).map { position ->
            CardRecognitionService.RecognizedCard(
                position = position,
                card = null,
                rawText = "",
                confidence = 0f
            )
        }
        navigateToResults(emptyCards)
    }

    private fun navigateToResults(recognizedCards: List<CardRecognitionService.RecognizedCard>) {
        // Committing after the state is saved (app backgrounded mid-read) would crash.
        if (parentFragmentManager.isStateSaved) {
            hideProcessing()
            return
        }

        val resultsFragment = ResultsFragment.newInstanceFromRecognition(
            recognizedCards,
            cardRecognitionService.lastDetectedPaytable,
            cardRecognitionService.lastDetectedGameVariant
        )
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, resultsFragment)
            .addToBackStack("results")
            .commit()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        pendingBitmap = null
        cameraExecutor.shutdown()
    }

    companion object {
        private const val TAG = "CameraFragment"
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)

        private const val FROZEN_FRAME_MAX_EDGE = 1280
    }
}
