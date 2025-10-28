package com.example.camerawasi.views

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.fragment.app.viewModels
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.camerawasi.databinding.FragmentDetectionBinding
import com.example.camerawasi.detection.ObjectDetectorHelper
import com.example.camerawasi.models.AlertConfig
import com.example.camerawasi.services.AlertDetectionManager
import com.example.camerawasi.services.DetectionResult
import com.example.camerawasi.services.FirebaseAlertService
import com.example.camerawasi.viewmodel.DetectionViewModel
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.launch
import org.tensorflow.lite.task.vision.detector.Detection
import java.util.LinkedList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class DetectionFragment : Fragment(), ObjectDetectorHelper.DetectorListener {

    private val TAG = "DetectionFragment"

    //binding
    private var _detectionBinding: FragmentDetectionBinding? = null
    private val detectionBinding get() = _detectionBinding!!
    private lateinit var bitmapBuffer: Bitmap

    private var preview: Preview? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null

    /** Blocking camera operations are performed using this executor */
    private lateinit var cameraExecutor: ExecutorService

    private lateinit var objectDetectorHelper: ObjectDetectorHelper

    private val viewModel: DetectionViewModel by viewModels()

    // Alert system components
    private lateinit var alertDetectionManager: AlertDetectionManager
    private lateinit var firebaseAlertService: FirebaseAlertService
    private val alertConfig = AlertConfig.personDetection() // Configuration for person detection

    override fun onDestroyView() {
        _detectionBinding = null
        super.onDestroyView()
        // Shut down our background executor
        cameraExecutor.shutdown()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _detectionBinding = FragmentDetectionBinding.inflate(inflater, container, false)
        return detectionBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Initialize Firebase
        try {
            FirebaseApp.initializeApp(requireContext())
        } catch (e: Exception) {
            Log.e(TAG, "Firebase initialization error: ${e.message}")
        }

        // Initialize object detector
        objectDetectorHelper = ObjectDetectorHelper(
            context = requireContext(),
            objectDetectorListener = this
        )

        // Initialize Firebase alert service
        firebaseAlertService = FirebaseAlertService(requireContext())

        // Initialize alert detection manager with callback
        alertDetectionManager = AlertDetectionManager(
            config = alertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        cameraExecutor = Executors.newSingleThreadExecutor()

        // Wait for the views to be properly laid out
        detectionBinding.viewFinder.post {
            // Set up the camera and its use cases
            setUpCamera()
        }
    }

    private fun setUpCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(requireContext())
        cameraProviderFuture.addListener({
            // Camera provider is now guaranteed to be available
            cameraProvider = cameraProviderFuture.get()

            // Build and bind the camera use cases
            bindCameraUseCases()
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun bindCameraUseCases() {
        // CameraProvider
        val cameraProvider =
            cameraProvider ?: throw IllegalStateException("Camera initialization failed.")

        // CameraSelector - makes assumption that we're only using the back camera
        val cameraSelector =
            CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()

        val resolutionSelector = ResolutionSelector.Builder()
            // Define la estrategia de relación de aspecto. Queremos 4:3.
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        // Preview. Only using the 4:3 ratio because this is the closest to our models
        preview =
            Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                //.setTargetRotation(detectionBinding.viewFinder.display.rotation)
                .build()


        imageAnalyzer =
            ImageAnalysis.Builder()
                //.setTargetAspectRatio(AspectRatio.RATIO_4_3)
                //.setTargetRotation(detectionBinding.viewFinder.display.rotation)
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                // The analyzer can then be assigned to the instance
                .also {
                    it.setAnalyzer(cameraExecutor) { image ->
                        if (!::bitmapBuffer.isInitialized) {
                            // The image rotation and RGB image buffer are initialized only once
                            // the analyzer has started running
                            bitmapBuffer = Bitmap.createBitmap(
                                image.width,
                                image.height,
                                Bitmap.Config.ARGB_8888
                            )
                        }
                        detectObjects(image)
                    }
                }

        // Must unbind the use-cases before rebinding them
        cameraProvider.unbindAll()

        try {
            // A variable number of use-cases can be passed here -
            // camera provides access to CameraControl & CameraInfo
            camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)

            // Attach the viewfinder's surface provider to preview use case
            preview?.setSurfaceProvider(detectionBinding.viewFinder.surfaceProvider)
        } catch (exc: Exception) {
            Log.e(TAG, "Use case binding failed", exc)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindCameraUseCases()
    }


    private fun detectObjects(image: ImageProxy){
        // Copy out RGB bits to the shared bitmap buffer
        image.use { bitmapBuffer.copyPixelsFromBuffer(image.planes[0].buffer) }

        val imageRotation = image.imageInfo.rotationDegrees
        // Pass Bitmap and rotation to the object detector helper for processing and detection
        objectDetectorHelper.detect(bitmapBuffer, imageRotation)
    }

    override fun onResults(
        results: MutableList<Detection>?,
        inferenceTime: Long,
        imageHeight: Int,
        imageWidth: Int
    ) {
        // Process detections for alert system
        alertDetectionManager.processDetections(results)

        activity?.runOnUiThread {
            // Pass necessary information to OverlayView for drawing on the canvas
            _detectionBinding?.let { binding ->
                binding.overlay.setResults(
                    results ?: LinkedList<Detection>(),
                    imageHeight,
                    imageWidth
                )

                // Force a redraw
                binding.overlay.invalidate()

                // Update detection status UI
                updateDetectionStatusUI()
            }
        }
    }

    override fun onError(error: String) {
        activity?.runOnUiThread {
            Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Handle alert triggered by detection manager
     */
    private fun handleAlertTriggered(detectionResult: DetectionResult) {
        lifecycleScope.launch {
            try {
                Log.d(TAG, "Alert triggered! Sending to Firebase...")

                // Check location permission
                if (!firebaseAlertService.hasLocationPermission()) {
                    activity?.runOnUiThread {
                        Toast.makeText(
                            requireContext(),
                            "Location permission required to send alerts",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@launch
                }

                // Send alert to Firebase
                val documentId = firebaseAlertService.sendAlert(detectionResult)

                activity?.runOnUiThread {
                    if (documentId != null) {
                        Log.d(TAG, "Alert sent successfully! Document ID: $documentId")
                        showAlertSentNotification(detectionResult)
                    } else {
                        Toast.makeText(
                            requireContext(),
                            "Failed to send alert to Firebase",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error sending alert: ${e.message}", e)
                activity?.runOnUiThread {
                    Toast.makeText(
                        requireContext(),
                        "Error: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    /**
     * Update detection status UI based on current detection state
     */
    private fun updateDetectionStatusUI() {
        _detectionBinding?.let { binding ->
            val status = alertDetectionManager.getDetectionStatus()

            if (status.isDetecting) {
                // Update status text
                binding.detectionStatusText.text = "Detecting ${alertConfig.detectedObject}..."

                // Update progress bar
                val progress = (status.progress * 100).toInt()
                binding.detectionProgress.progress = progress

                // Show alert info
                binding.alertInfoText.visibility = View.VISIBLE
                binding.alertInfoText.text = "${status.consecutiveFrames}/${alertConfig.framesThreshold} frames " +
                        "(${String.format("%.1f%%", status.maxConfidence * 100)} confidence)"
            } else {
                // Reset UI
                binding.detectionStatusText.text = "Monitoring..."
                binding.detectionProgress.progress = 0
                binding.alertInfoText.visibility = View.GONE
            }
        }
    }

    /**
     * Show notification when alert is sent
     */
    private fun showAlertSentNotification(detectionResult: DetectionResult) {
        _detectionBinding?.let { binding ->
            // Update card background to indicate alert sent
            binding.alertStatusCard.setCardBackgroundColor(
                ContextCompat.getColor(requireContext(), android.R.color.holo_red_dark)
            )

            binding.detectionStatusText.text = "ALERT SENT!"
            binding.alertInfoText.visibility = View.VISIBLE
            binding.alertInfoText.text = "Alert registered in dashboard\n" +
                    "${detectionResult.framesDetected} frames detected with " +
                    "${String.format("%.1f%%", detectionResult.confidence * 100)} confidence"

            Toast.makeText(
                requireContext(),
                "Alert sent to Firebase successfully!",
                Toast.LENGTH_LONG
            ).show()

            // Reset card color after 3 seconds
            binding.root.postDelayed({
                _detectionBinding?.alertStatusCard?.setCardBackgroundColor(
                    android.graphics.Color.parseColor("#CC000000")
                )
            }, 3000)
        }
    }
}