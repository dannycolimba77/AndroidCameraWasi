package com.example.camerawasi.views

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaRecorder
import android.os.Build
import androidx.fragment.app.viewModels
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.camerawasi.databinding.FragmentDetectionBinding
import com.example.camerawasi.detection.`object`.BoundingBox
import com.example.camerawasi.detection.`object`.BaseDetectorHelper
import com.example.camerawasi.detection.`object`.PersonDetectorHelper
import com.example.camerawasi.models.AlertConfig
import com.example.camerawasi.services.AlertDetectionManager
import com.example.camerawasi.services.DetectionResult
import com.example.camerawasi.services.FirebaseAlertService
import com.example.camerawasi.viewmodel.DetectionViewModel
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.launch
import org.tensorflow.lite.task.vision.detector.Detection
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import androidx.core.graphics.createBitmap
import com.example.camerawasi.models.video.VideoIncidentManager
import com.example.camerawasi.services.BackblazeService
import kotlinx.coroutines.withContext
import com.example.camerawasi.detection.pose.GraphicOverlay
import com.example.camerawasi.detection.pose.TranslatedPoseGraphic
import com.example.camerawasi.detection.pose.classification.PoseClassifierProcessor
import android.graphics.Rect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.camerawasi.detection.pose.utils.ScopedExecutor
import com.example.camerawasi.detection.pose.utils.VisionImageProcessor
import com.google.android.gms.tasks.TaskExecutors
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import java.util.concurrent.Executor

/**
 * Main fragment for real-time object detection and incident management.
 * 
 * Handles:
 * - Live camera preview and analysis with CameraX
 * - Person detection using TensorFlow Lite
 * - Weapon detection (pistol, knife) using YOLO
 * - Alert system with Firebase integration
 * - Video recording and evidence capture
 * - Upload to Backblaze B2 and AWS S3
 * 
 * Detection flow:
 * 1. Camera captures frames continuously
 * 2. Frames analyzed by ML models (Person + Weapon detection)
 * 3. Alert managers track consecutive detections
 * 4. When threshold reached, triggers alert and evidence capture
 * 5. Evidence frames and video uploaded to cloud storage
 */
class DetectionFragment : Fragment(), PersonDetectorHelper.DetectorListener{

    companion object {
        private const val TAG = "DetectionFragment"
        private const val FRAME_UPLOAD_INTERVAL = 500L // Frame upload interval in ms (2 fps)
    }

    // ==================== View Binding ====================
    
    private var _detectionBinding: FragmentDetectionBinding? = null
    private val detectionBinding get() = _detectionBinding!!

    // ==================== ViewModel ====================
    
    private val viewModel: DetectionViewModel by viewModels()

    // ==================== CameraX Components ====================
    
    private lateinit var bitmapBuffer: Bitmap

    private var preview: Preview? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private lateinit var cameraExecutor: ExecutorService
    private var cameraBound = false
    private var frameRotation: Int = 0

    // ==================== Pose Configuration ====================

    private lateinit var poseDetector: PoseDetector
    private var imageProcessor: VisionImageProcessor? = null
    private var _graphicPoseOverlay: GraphicOverlay? = null
    private var needUpdateGraphicOverlayImageSourceInfo = false
    class PoseWithClassification(val pose: Pose, val classificationResult: List<String>)
    private var poseClassifierProcessor: PoseClassifierProcessor? = null
    private val classificationPoseExecutor: Executor = Executors.newSingleThreadExecutor()
    private val detectionUIExecutor = ScopedExecutor(TaskExecutors.MAIN_THREAD)
    private var poseInferenceTime = 0.0

    // ==================== Detection Helpers ====================
    
    private lateinit var personDetectorHelper: PersonDetectorHelper
    private var weaponDetectorHelper: BaseDetectorHelper? = null
    private var violenceDetectorHelper: BaseDetectorHelper? = null

    private val detectorListener = object : BaseDetectorHelper.DetectorListener {
        override fun onEmpty(detectorType: BaseDetectorHelper.DetectorType) {
            if (isAdded && activity != null) {
                requireActivity().runOnUiThread {
                    _detectionBinding?.overlay?.clear()
                }
            }
        }

        override fun onDetect(
            boundingBoxes: List<BoundingBox>,
            inferenceTime: Long,
            imageWidth: Int,
            imageHeight: Int,
            detectorType: BaseDetectorHelper.DetectorType
        ) {
            when (detectorType) {
                BaseDetectorHelper.DetectorType.WEAPON -> handleWeaponDetections(boundingBoxes, inferenceTime, imageWidth, imageHeight)
                BaseDetectorHelper.DetectorType.VIOLENCE -> handleViolenceDetections(boundingBoxes, inferenceTime, imageWidth, imageHeight)
                else -> {}
            }
        }
    }

    private fun handleWeaponDetections(boxes: List<BoundingBox>, inferenceTime: Long, w: Int, h: Int) {
        pistolAlertManager.processYoloDetections(boxes.filter { it.clsName == "gun" })
        knifeAlertManager.processYoloDetections(boxes.filter { it.clsName == "knife" })

        activity?.runOnUiThread {
            //detectionBinding.inferenceTime.text = "${inferenceTime}ms"
            _detectionBinding?.let { binding ->
                binding.overlay.apply {
                    setObjectResults(boxes, w, h)
                    invalidate()
                }

                // Update detection status UI
                updateDetectionStatusUI()
            }
        }
    }

    private fun handleViolenceDetections(boxes: List<BoundingBox>, inferenceTime: Long, w: Int, h: Int) {
        activity?.runOnUiThread {
            _detectionBinding?.let { binding ->
                binding.overlay.apply {
                    val boxesToDraw = boxes.filter { it.clsName != "non_violence" }
                    if (boxesToDraw.isNotEmpty()) {
                        setObjectResults(boxesToDraw, w, h)
                    }
                    invalidate()
                }
                // Update detection status UI
                updateDetectionStatusUI()
            }
        }
    }

    // ==================== Alert System ====================
    
    private lateinit var personAlertManager: AlertDetectionManager
    private lateinit var pistolAlertManager: AlertDetectionManager
    private lateinit var knifeAlertManager: AlertDetectionManager
    private lateinit var handsUpAlertManager: AlertDetectionManager
    private lateinit var aimAlertManager: AlertDetectionManager
    private lateinit var firebaseAlertService: FirebaseAlertService
    private val personAlertConfig = AlertConfig.personDetection()
    private val pistolAlertConfig = AlertConfig.pistolDetection()
    private val knifeAlertConfig = AlertConfig.knifeDetection()
    private val handsUpAlertConfig = AlertConfig.handsUpDetection()
    private val aimAlertConfig = AlertConfig.aimingDetection()

    // ==================== Audio Recording ====================
    
    private var mediaRecorder: MediaRecorder? = null
    private var recordedFilePath: String? = null
    private val recordHandler = Handler(Looper.getMainLooper())

    // ==================== Video Recording ====================
    
    private var videoIncidentManager: VideoIncidentManager? = null

    // ==================== Frame Processing ====================
    
    private var frameCount = 0
    private var lastUploadTime = 0L

    // ==================== Lifecycle Methods ====================

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _detectionBinding = FragmentDetectionBinding.inflate(inflater, container, false)
        return detectionBinding.root
    }

    // ==================== Permission Manager ====================

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true
        val cameraGranted = results[Manifest.permission.CAMERA] == true

        if (audioGranted && cameraGranted) {
            Toast.makeText(requireContext(), "Permisos concedidos", Toast.LENGTH_SHORT).show()
        } else {
            if (!audioGranted) {
                Toast.makeText(requireContext(), "Audio permission required", Toast.LENGTH_SHORT).show()
            }
            if (!cameraGranted) {
                Toast.makeText(requireContext(), "Camera permission required", Toast.LENGTH_SHORT).show()
            }
        }
    }


    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        detectionBinding.previewView.post {
            setUpCamera()
        }
        initServices()
        setUpListeners()
        setUpObservers()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindCameraUseCases()
    }

    override fun onDestroyView() {
        _detectionBinding = null
        super.onDestroyView()
        cameraExecutor.shutdown()
        recordHandler.removeCallbacksAndMessages(null)
        mediaRecorder?.release()
        mediaRecorder = null
        videoIncidentManager?.cleanup()
        cameraBound = false
    }

    // ==================== Initialization ====================

    /**
     * Initializes all services required for detection and alert system.
     * Sets up Firebase, detection helpers, alert managers, and video recording.
     */
    private fun initServices() {
        try {
            FirebaseApp.initializeApp(requireContext())
        } catch (e: Exception) {
            Log.e(TAG, "Firebase initialization error: ${e.message}")
        }

        personDetectorHelper = PersonDetectorHelper(
            context = requireContext(),
            objectDetectorListener = this
        )

        firebaseAlertService = FirebaseAlertService(requireContext())

        personAlertManager = AlertDetectionManager(
            config = personAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        pistolAlertManager = AlertDetectionManager(
            config = pistolAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        knifeAlertManager = AlertDetectionManager(
            config = knifeAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        handsUpAlertManager = AlertDetectionManager(
            config = handsUpAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        aimAlertManager = AlertDetectionManager(
            config = aimAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )

        weaponDetectorHelper = BaseDetectorHelper(
            context = requireContext(),
            modelPath = "weapon-modelv2.tflite",
            labelPath = "weapons_labels.txt",
            detectorType =  BaseDetectorHelper.DetectorType.WEAPON,
            detectorListener = detectorListener
        )

        violenceDetectorHelper = BaseDetectorHelper(
            context = requireContext(),
            modelPath = "violencev4.tflite",
            labelPath = "violence_labels.txt",
            detectorType =  BaseDetectorHelper.DetectorType.VIOLENCE,
            detectorListener = detectorListener
        )

        cameraExecutor = Executors.newSingleThreadExecutor()
        viewModel.initServiceB2()

        val backblazeService = BackblazeService()

        videoIncidentManager = VideoIncidentManager(
            context = requireContext(),
            backblazeService = backblazeService
        ).apply {
            onRecordingStopped = { compressedFile ->
                activity?.runOnUiThread {
                    lifecycleScope.launch {
                        val success = saveVideoToGallery(compressedFile)
                        if (success) {
                            Toast.makeText(requireContext(), "Video saved to gallery", Toast.LENGTH_LONG).show()

                            lifecycleScope.launch {
                                try {
                                    val backblaze = BackblazeService()

                                    val fileId = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        if (!compressedFile.exists()) {
                                            Log.e(TAG, "File to upload does not exist: ${compressedFile.absolutePath}")
                                            return@withContext null
                                        }

                                        val sizeMb = compressedFile.length().toDouble() / (1024.0 * 1024.0)
                                        Log.d(TAG, "Starting upload. Name: ${compressedFile.name}, Size: ${String.format("%.2f", sizeMb)} MB")

                                        try {
                                            backblaze.getUploadUrl()
                                            Log.d(TAG, "Upload URL obtained successfully")
                                        } catch (e: Exception) {
                                            Log.e(TAG, "Error obtaining upload URL: ${e.message}", e)
                                            return@withContext null
                                        }

                                        try {
                                            backblaze.uploadVideoFile(compressedFile)
                                        } catch (e: Exception) {
                                            Log.e(TAG, "Exception in uploadVideoFile: ${e.message}", e)
                                            null
                                        }
                                    }

                                    if (!fileId.isNullOrBlank()) {
                                        Log.d(TAG, "Video upload successful. FileId: $fileId")
                                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            Toast.makeText(requireContext(), "Video uploaded successfully", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        val sizeMb = compressedFile.length().toDouble() / (1024.0 * 1024.0)
                                        Log.e(TAG, "Failed to upload video - fileId null. Name: ${compressedFile.name}, Size: ${String.format("%.2f", sizeMb)} MB")
                                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                                            Toast.makeText(requireContext(), "Error uploading video (check logs)", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                } catch (e: Exception) {
                                    Log.e(TAG, "Error in upload process: ${e.message}", e)
                                    activity?.runOnUiThread {
                                        Toast.makeText(requireContext(), "Upload error: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }

                        } else {
                            Toast.makeText(requireContext(), "Error saving video", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        viewModel.setVideoIncidentManager(videoIncidentManager!!)

        _graphicPoseOverlay = detectionBinding.graphicOverlay

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .setPreferredHardwareConfigs(PoseDetectorOptions.CPU)
            .build()

        poseDetector = PoseDetection.getClient(options)
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val ctx = requireContext().applicationContext
                val processor = PoseClassifierProcessor(ctx, true)
                poseClassifierProcessor = processor
                Log.d(TAG, "PoseClassifierProcessor inicializado en background")
            } catch (e: Exception) {
                Log.e(TAG, "Pose classifier init error async: ${e.message}", e)
                poseClassifierProcessor = null
            }
        }
    }

    /**
     * Sets up LiveData and Flow observers for ViewModel state changes.
     * Observes incident activation and video recording state.
     */
    private fun setUpObservers() {
        viewModel.isIncidentActive.observe(viewLifecycleOwner) { isActive ->
            if (isActive){
                timer.start()
                viewModel.getNewUrlUpload()
                Toast.makeText(
                    requireContext(),
                    "Incident active: Sending evidence frames",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        viewModel.handsUpAlert.observe(viewLifecycleOwner) { isHandsUpDetected ->
            if (isHandsUpDetected) {
                Toast.makeText(requireContext(), "🚨🚨🚨🚨🚨 ALERTA DE ROBO: Gesto de manos arriba detectado",Toast.LENGTH_SHORT).show()
                // Aquí puedes agregar notificación visual, sonido, etc.

                // Opcional: limpiar alerta después de procesarla
                viewModel.clearHandsUpAlert()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.personCrops
                        .filter { it.isNotEmpty() }
                        .collect(::onPersonCropsReady)
                }
            }
        }

        viewModel.detectedClass.observe(viewLifecycleOwner) { className ->
            // Actualiza UI en el hilo principal (observe ya corre en main)
            _detectionBinding?.classDetection?.text = "$className"
        }
        viewModel.poseElapsedMs.observe(viewLifecycleOwner){ time ->
            Log.e(TAG, "poseElapsedMs: $time")
            poseInferenceTime = time
        }
    }

    /**
     * Sets up UI component listeners.
     * Handles capture button for video recording toggle.
     */
    private fun setUpListeners() {
        detectionBinding.apply {
            captureButton.setOnClickListener {
                if (!hasAudioAndCameraPermissions()) return@setOnClickListener
                
                /* *dlt
                if(!viewModel.isRecording){
                    startAudioRecording()
                }*/
                
                // *dlt videoIncidentManager?.startSingleRecording()
            }
        }
    }

    private fun hasAudioAndCameraPermissions(): Boolean {
        val ctx = requireContext()
        val audioGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cameraGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        if (audioGranted && cameraGranted) return true

        val toRequest = mutableListOf<String>()
        if (!audioGranted) toRequest.add(Manifest.permission.RECORD_AUDIO)
        if (!cameraGranted) toRequest.add(Manifest.permission.CAMERA)
        permissionsLauncher.launch(toRequest.toTypedArray())

        return false
    }

    private fun tryStartVideoRecording() {
        if (videoIncidentManager == null) {
            Log.d(TAG, "videoIncidentManager not ready yet")
            return
        }
        if (!hasAudioAndCameraPermissions()) {
            Log.d(TAG, "Missing audio/camera permissions; request launched")
            return
        }
        lifecycleScope.launch {
            try {
                viewModel.startVideoRecording()
            } catch (e: Exception) {
                Log.e(TAG, "Error starting video recording: ${e.message}", e)
            }
        }
    }

        // ==================== Audio Recording ====================

    /**
     * Creates MediaRecorder instance based on Android version.
     * 
     * @return MediaRecorder instance configured for the current Android version
     */
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(requireContext())
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    /**
     * Starts audio recording to a temporary file.
     * Configures AAC audio encoding at 128kbps, 44.1kHz sampling rate.
     */
    private fun startAudioRecording() {
        try {
            val outputDir = requireContext().externalCacheDir
            val file = File.createTempFile("rec_", ".m4a", outputDir)
            recordedFilePath = file.absolutePath

            mediaRecorder = createMediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(recordedFilePath)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                prepare()
                start()
            }
            Toast.makeText(requireContext(), "Recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Failed to start recording: ${e.message}", Toast.LENGTH_LONG).show()
            mediaRecorder?.release()
            mediaRecorder = null
            viewModel.isRecording = false
        }
    }

    /**
     * Stops audio recording and releases MediaRecorder resources.
     */
    private fun stopRecording() {
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
            Toast.makeText(requireContext(), "Recording saved: $recordedFilePath", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Failed to stop recording: ${e.message}", Toast.LENGTH_LONG).show()
        } finally {
            mediaRecorder = null
            viewModel.isRecording = false
        }
    }

    /**
     * Uploads recorded audio file to AWS S3 and observes upload status.
     */
    private fun sendRecording() {
        Toast.makeText(requireContext(), "Sending recording: $recordedFilePath", Toast.LENGTH_SHORT).show()
        viewModel.uploadAudioToS3(recordedFilePath!!)
        viewModel.uploadStatus.observe(viewLifecycleOwner) { status ->
            when {
                status == "UPLOADING" -> {
                    Toast.makeText(requireContext(), "Uploading audio...", Toast.LENGTH_SHORT).show()
                }
                status == "SUCCESS" -> {
                    Toast.makeText(requireContext(), "Upload successful", Toast.LENGTH_SHORT).show()
                }
                status.startsWith("ERROR") -> {
                    Toast.makeText(requireContext(), "Upload error: ${status.removePrefix("ERROR: ")}", Toast.LENGTH_LONG).show()
                }
                status == "FILE_NOT_FOUND" -> {
                    Toast.makeText(requireContext(), "File not found for upload", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /* *dlt - Audio playback functionality
    private fun playRecording() {
        if (recordedFilePath.isNullOrEmpty()) {
            Toast.makeText(requireContext(), "No hay audio grabado", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            mediaPlayer?.release()

            mediaPlayer = MediaPlayer().apply {
                setDataSource(recordedFilePath)
                prepare()
                start()

                setOnCompletionListener {
                    Toast.makeText(requireContext(), "Reproducción finalizada", Toast.LENGTH_SHORT).show()
                    it.release()
                    mediaPlayer = null
                }
            }

            Toast.makeText(requireContext(), "Reproduciendo audio...", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Error al reproducir: ${e.message}", Toast.LENGTH_LONG).show()
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    private fun stopPlayback() {
        mediaPlayer?.apply {
            if (isPlaying) {
                stop()
            }
            release()
        }
        mediaPlayer = null
    }
    */

    /**
     * Timer for evidence frame collection during incidents.
     * Runs for 5 seconds, then stops recording and sends frames to Backblaze.
     */
    val timer = object: CountDownTimer(5000, 1000){
        override fun onFinish() {
            stopRecording()
            viewModel.sendToBackblaze()
            viewModel.setIncidentActive(false)
            Log.d(TAG, "Stopping recording and sending frames")
            if (!recordedFilePath.isNullOrEmpty()) {
                // *dlt sendRecording()
            }
        }

        override fun onTick(millisUntilFinished: Long) {}
    }

    // ==================== Camera Setup ====================

    /**
     * Initializes camera provider and binds camera use cases.
     */
    private fun setUpCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(requireContext())
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()
            bindCameraUseCases()
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    /**
     * Binds camera use cases (Preview, ImageAnalysis, VideoCapture) to lifecycle.
     * Configures 4:3 aspect ratio for optimal ML model performance.
     */
    private fun bindCameraUseCases() {
        val cameraProvider =
            cameraProvider ?: throw IllegalStateException("Camera initialization failed.")

        val cameraSelector =
            CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()

        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            // *dlt .setTargetRotation(detectionBinding.viewFinder.display.rotation)
            .build()

        val videoCapture = videoIncidentManager?.setupVideoCapture()

        imageAnalyzer = ImageAnalysis.Builder()
            // *dlt .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            // *dlt .setTargetRotation(detectionBinding.viewFinder.display.rotation)
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also {
                it.setAnalyzer(cameraExecutor) { image ->
                    if (!::bitmapBuffer.isInitialized) {
                        bitmapBuffer = createBitmap(image.width, image.height)
                        _graphicPoseOverlay!!.setImageSourceInfo(image.height, image.width, false)
                        frameRotation = image.imageInfo.rotationDegrees
                    }
                    image.use { bitmapBuffer.copyPixelsFromBuffer(image.planes[0].buffer) }

                    val finalBitmap = if (frameRotation != 0) {
                        val matrix = Matrix().apply {
                            postRotate(frameRotation.toFloat())
                        }
                        Bitmap.createBitmap(
                            bitmapBuffer, 0, 0, bitmapBuffer.width, bitmapBuffer.height,
                            matrix, true
                        )
                    } else {
                        bitmapBuffer
                    }

                    personDetectorHelper.detect(bitmapBuffer, frameRotation, finalBitmap)
                    weaponDetectorHelper?.detect(finalBitmap)
                    //violenceDetectorHelper?.detect(finalBitmap)
                    if (viewModel.isIncidentActive.value == true) {
                        if(shouldUploadFrame()){
                            viewModel.processEvidenceFrame(finalBitmap)
                        }
                    }
                }
            }

        cameraProvider.unbindAll()

        try {
            camera = cameraProvider.bindToLifecycle(
                this,
                cameraSelector,
                preview,
                imageAnalyzer,
                videoCapture
            )

            preview?.setSurfaceProvider(detectionBinding.previewView.surfaceProvider)

            if (!cameraBound) {
                cameraBound = true
                tryStartVideoRecording()
            } else {
                Log.d(TAG, "Camera already bound; skipping tryStartVideoRecording()")
            }
        } catch (exc: Exception) {
            Log.e(TAG, "Use case binding failed", exc)
        }
    }

    /**
     * Determines if current frame should be uploaded based on time interval.
     * Limits frame uploads to 2 fps to reduce bandwidth usage.
     * 
     * @return true if frame should be uploaded, false otherwise
     */
    private fun shouldUploadFrame(): Boolean {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastUploadTime >= FRAME_UPLOAD_INTERVAL) {
            lastUploadTime = currentTime
            return true
        }
        return false
    }

    // ==================== Detection Callbacks ====================

    override fun onResults(
        results: MutableList<Detection>?,
        image: Bitmap,
        inferenceTime: Long,
        imageHeight: Int,
        imageWidth: Int
    ) {
        // Process detections for person alert system
        //dlt personAlertManager.processDetections(results)
        if (results != null) {
            if(results.isNotEmpty()){
                viewModel.cropPersonDetectionImage(image, results)
            }
        }
        activity?.runOnUiThread {
            // Pass necessary information to OverlayView for drawing on the canvas
            _detectionBinding?.let { binding ->
                if (results.isNullOrEmpty()) {
                    // No hay detecciones -> limpiar overlay y estado
                    _graphicPoseOverlay?.clear()
                    _graphicPoseOverlay?.postInvalidate()
                    viewModel.setDetectedPoseClass("Desconocido")
                } else {
                    binding.overlay.setPersonResults(
                        results,
                        imageHeight,
                        imageWidth
                    )
                }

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
     * Recibe los bitmaps recortados de cada persona detectada.
     * Posterior se integra la lógica de detección de poses sobre cada bitmap.
     */
    private fun onPersonCropsReady(crops: List<Pair<Bitmap, Rect>>) {
        if (crops.isEmpty()) {
            _graphicPoseOverlay?.clear()
            _graphicPoseOverlay?.postInvalidate()
            viewModel.setDetectedPoseClass("Desconocido")
            return
        }
        _graphicPoseOverlay?.clear()
        val totalCrops = crops.size
        var processedCount = 0

        for ((personBitmap, personRect) in crops) {
            val image = InputImage.fromBitmap(personBitmap, 0)
            poseDetector.process(image)
                .addOnSuccessListener(classificationPoseExecutor) { pose ->
                    // Clasificación en background, segura ante nulls/excepciones
                    val classificationResult: List<String> = try {
                        poseClassifierProcessor?.getPoseResult(pose) ?: emptyList()
                    } catch (ex: Exception) {
                        Log.e(TAG, "Error during pose classification", ex)
                        emptyList()
                    }
                    // Ahora actualizar UI en el hilo principal
                    detectionUIExecutor.execute {
                        try {
                            // Manejo seguro de resultado de clasificación
                            //Log.e(TAG, "Raw: $classificationResult")
                            val (cls, score) = parsePoseResult(classificationResult)

                            if (score >= 0.70f) {
                                val displayName = when (cls.lowercase()) {
                                    "handsup" -> "Manos arriba"
                                    "aiming"  -> "Apuntando"
                                    "armsopen" -> "Neutral"
                                    else -> cls.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                                }
                                val confidenceText = String.format("%.2f", score)
                                if(viewModel.alertTimerPose(cls)){
                                    Log.e(TAG, "Posteando alerta de posturas")
                                    when (cls) {
                                        "handsup" -> {
                                            handsUpAlertManager.processPoseDetection(cls, score, poseInferenceTime, handsUpAlertConfig)
                                        }
                                        "aiming" -> {
                                            aimAlertManager.processPoseDetection(cls, score, poseInferenceTime, aimAlertConfig)
                                        }
                                    }

                                }
                                viewModel.setDetectedPoseClass("$displayName: $confidenceText - $poseInferenceTime seg")// - ${timeInference}ms")
                            }

                            // Agregar gráfico solo si la pose existe
                            if (pose != null) {
                                _graphicPoseOverlay?.add(
                                    TranslatedPoseGraphic(
                                        overlay = _graphicPoseOverlay!!,
                                        pose = pose,
                                        offsetX = personRect.left.toFloat(),
                                        offsetY = personRect.top.toFloat(),
                                        imageWidth = personBitmap.width,
                                        imageHeight = personBitmap.height
                                    )
                                )
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error updating UI after pose detection", e)
                        } finally {
                            processedCount++
                            if (processedCount == totalCrops) {
                                _graphicPoseOverlay?.postInvalidate()
                            }
                        }
                    }
            }
            .addOnFailureListener(classificationPoseExecutor) { e ->
                // Log y asegurar incremento del contador para no quedar esperando la invalidación
                Log.e(TAG, "Error detecting pose", e)
                detectionUIExecutor.execute {
                    processedCount++
                    if (processedCount == totalCrops) {
                        _graphicPoseOverlay?.postInvalidate()
                    }
                }
            }
        }
    }

    fun parsePoseResult(rawList: List<String>): Pair<String, Float> {
        // Normalizar y dividir en partes manejables
        val parts = rawList
            .map { it.trim().removePrefix("[").removeSuffix("]").trim() }
            .flatMap { if (it.isEmpty()) emptyList() else it.split(",").map { p -> p.trim() } }
            .filter { it.isNotEmpty() }

        if (parts.isEmpty()) return "Desconocido" to 0.0f

        val confRegex = Regex("([\\w-]+)\\s*[:\\-]?\\s*([0-9]*\\.?[0-9]+)\\s*confidence", RegexOption.IGNORE_CASE)

        var bestClass = "Desconocido"
        var bestScore = 0.0f

        // Buscar "confidence" y escoger la mayor
        for (p in parts) {
            val m = confRegex.find(p)
            if (m != null) {
                val name = m.groupValues[1]
                val score = m.groupValues[2].toFloatOrNull() ?: 0f
                if (score > bestScore) {
                    bestClass = name
                    bestScore = score
                }
            }
        }

        // Si se encontró alguna confidence válida, devolverla; si no, "Desconocido" y 0.0f
        return bestClass to bestScore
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

                var documentId: String? = null
                // Check if the detected object is a pistol or knife to set incident active
                if (detectionResult.detectedObject == "gun" ||
                    detectionResult.detectedObject == "knife" ||
                    detectionResult.detectedObject == "handsup" ||
                    detectionResult.detectedObject == "aiming"
                    ) {
                    viewModel.setIncidentActive(true)
                    viewModel.stopLoopRecordingAndPersist()
                    documentId = firebaseAlertService.sendAlert(detectionResult)
                    Log.d(TAG, "Incidencia detectada")
                }

                activity?.runOnUiThread {
                    if (documentId != null) {
                        Log.d(TAG, "Alert sent successfully! Document ID: $documentId")
                        showAlertSentNotification(detectionResult)
                    } else {
                        Log.e(TAG,"Failed to send alert to Firebase")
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
            val personStatus = personAlertManager.getDetectionStatus()
            val pistolStatus = pistolAlertManager.getDetectionStatus()
            val knifeStatus = knifeAlertManager.getDetectionStatus()
            val handsUpStatus = handsUpAlertManager.getDetectionStatus()
            val aimStatus = aimAlertManager.getDetectionStatus()

            when {
                pistolStatus.isDetecting -> {
                    binding.detectionStatusText.text = "⚠️ Detecting pistol..."
                    val progress = (pistolStatus.progress * 100).toInt()
                    binding.detectionProgress.progress = progress
                    binding.alertInfoText.visibility = View.VISIBLE
                    binding.alertInfoText.text = "${pistolStatus.consecutiveFrames}/${pistolAlertConfig.framesThreshold} frames " +
                            "(${String.format("%.1f%%", pistolStatus.maxConfidence * 100)} confidence)"
                }
                knifeStatus.isDetecting -> {
                    binding.detectionStatusText.text = "⚠️ Detecting knife..."
                    val progress = (knifeStatus.progress * 100).toInt()
                    binding.detectionProgress.progress = progress
                    binding.alertInfoText.visibility = View.VISIBLE
                    binding.alertInfoText.text = "${knifeStatus.consecutiveFrames}/${knifeAlertConfig.framesThreshold} frames " +
                            "(${String.format("%.1f%%", knifeStatus.maxConfidence * 100)} confidence)"
                }
                handsUpStatus.isDetecting -> {
                    binding.detectionStatusText.text = "⚠️ Detecting hands up..."
                    val progress = (handsUpStatus.progress * 100).toInt()
                    binding.detectionProgress.progress = progress
                    binding.alertInfoText.visibility = View.VISIBLE
                    binding.alertInfoText.text = "${handsUpStatus.consecutiveFrames}/${handsUpAlertConfig.framesThreshold} frames " +
                            "(${String.format("%.1f%%", handsUpStatus.maxConfidence * 100)} confidence)"
                }
                aimStatus.isDetecting -> {
                    binding.detectionStatusText.text = "⚠️ Detecting aiming..."
                    val progress = (aimStatus.progress * 100).toInt()
                    binding.detectionProgress.progress = progress
                    binding.alertInfoText.visibility = View.VISIBLE
                    binding.alertInfoText.text = "${aimStatus.consecutiveFrames}/${aimAlertConfig.framesThreshold} frames " +
                            "(${String.format("%.1f%%", aimStatus.maxConfidence * 100)} confidence)"
                }
                /* *dlt - Person detection UI
                personStatus.isDetecting -> {
                    binding.detectionStatusText.text = "Detecting ${personAlertConfig.detectedObject}..."
                    val progress = (personStatus.progress * 100).toInt()
                    binding.detectionProgress.progress = progress
                    binding.alertInfoText.visibility = View.VISIBLE
                    binding.alertInfoText.text = "${personStatus.consecutiveFrames}/${personAlertConfig.framesThreshold} frames " +
                            "(${String.format("%.1f%%", personStatus.maxConfidence * 100)} confidence)"
                }
                */
                else -> {
                    binding.detectionStatusText.text = "Monitoring..."
                    binding.detectionProgress.progress = 0
                    binding.alertInfoText.visibility = View.GONE
                }
            }
        }
    }

    /**
     * Shows notification when alert is successfully sent to Firebase.
     * Temporarily changes card background color to indicate alert status.
     * 
     * @param detectionResult detection result with confidence and frame count
     */
    private fun showAlertSentNotification(detectionResult: DetectionResult) {
        _detectionBinding?.let { binding ->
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

            binding.root.postDelayed({
                _detectionBinding?.alertStatusCard?.setCardBackgroundColor(
                    android.graphics.Color.parseColor("#CC000000")
                )
            }, 3000)
        }
    }
}