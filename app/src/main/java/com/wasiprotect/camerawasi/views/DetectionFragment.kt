package com.wasiprotect.camerawasi.views

import android.Manifest
import android.R
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Bundle
import android.os.CountDownTimer
import android.util.Log
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.wasiprotect.camerawasi.core.BackendConstants
import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.databinding.FragmentDetectionBinding
import com.wasiprotect.camerawasi.detection.`object`.BaseDetectorHelper
import com.wasiprotect.camerawasi.detection.`object`.BoundingBox
import com.wasiprotect.camerawasi.detection.`object`.PersonDetectorHelper
import com.wasiprotect.camerawasi.detection.pose.GraphicOverlay
import com.wasiprotect.camerawasi.detection.pose.TranslatedPoseGraphic
import com.wasiprotect.camerawasi.detection.pose.classification.PoseClassifierProcessor
import com.wasiprotect.camerawasi.detection.pose.utils.ScopedExecutor
import com.wasiprotect.camerawasi.models.AlertConfig
import com.wasiprotect.camerawasi.models.video.VideoIncidentManager
import com.wasiprotect.camerawasi.services.AlertDetectionManager
import com.wasiprotect.camerawasi.services.BackblazeService
import com.wasiprotect.camerawasi.services.DetectionResult
import com.wasiprotect.camerawasi.services.FirebaseAlertService
import com.wasiprotect.camerawasi.BuildConfig
import com.wasiprotect.camerawasi.viewmodel.DetectionViewModel
import com.google.android.gms.tasks.TaskExecutors
import com.google.firebase.FirebaseApp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.wasiprotect.camerawasi.services.BroadcastListener
import com.wasiprotect.camerawasi.services.BroadcastManager
import com.wasiprotect.camerawasi.services.BroadcastState
import com.wasiprotect.camerawasi.services.WasiBackendIntegrationService
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tensorflow.lite.task.vision.detector.Detection
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import android.os.Build
import com.wasiprotect.camerawasi.data.local.DeviceIdentityDataSource
import com.wasiprotect.camerawasi.repo.StreamingChannelRequest
import com.wasiprotect.camerawasi.repo.StreamingRepository
import com.wasiprotect.camerawasi.services.RabbitManager
import com.wasiprotect.camerawasi.detection.audio.AudioClassifierHelper
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Job
import com.wasiprotect.camerawasi.utils.NanoIdGenerator
import com.wasiprotect.camerawasi.viewmodel.StreamingEvent
import okhttp3.ResponseBody
import retrofit2.Response
import java.security.SecureRandom
import kotlin.concurrent.thread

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
class DetectionFragment : Fragment(), PersonDetectorHelper.DetectorListener, BroadcastListener{

    companion object {
        private const val TAG = "DetectionFragment"
        private const val FRAME_UPLOAD_INTERVAL = 500L // Frame upload interval in ms (2 fps)
    }

    // ==================== View Binding ====================
    
    private var _detectionBinding: FragmentDetectionBinding? = null
    private val detectionBinding get() = _detectionBinding!!

    // ==================== ViewModel ====================
    
    private val viewModel: DetectionViewModel by viewModels()

    // ======================== App Config ========================

    private var saveVideoOnDevice = true
    private var isOptionsMenuVisible = false

    // ==================== Person Detection Control ====================

    private var currentPersonDetections: MutableList<org.tensorflow.lite.task.vision.detector.Detection>? = null
    private var currentImageHeight: Int = 0
    private var currentImageWidth: Int = 0

    // ==================== CameraX Components ====================
    
    private lateinit var bitmapBuffer: Bitmap

    private var preview: Preview? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private lateinit var cameraExecutor: ExecutorService
    private var cameraBound = false
    private var frameRotation: Int = 0
    private var isLockedPortrait: Boolean = true

    // ==================== Pose Configuration ====================

    private lateinit var poseDetector: PoseDetector
    private var _graphicPoseOverlay: GraphicOverlay? = null
    class PoseWithClassification(val pose: Pose, val classificationResult: List<String>)
    private var poseClassifierProcessor: PoseClassifierProcessor? = null
    private val classificationPoseExecutor: Executor = Executors.newSingleThreadExecutor()
    private val detectionUIExecutor = ScopedExecutor(TaskExecutors.MAIN_THREAD)
    private var poseInferenceTime = 0.0

    // ==================== Detection Helpers ====================
    
    private lateinit var personDetectorHelper: PersonDetectorHelper
    private var weaponDetectorHelper: BaseDetectorHelper? = null
    /*private var violenceDetectorHelper: BaseDetectorHelper? = null*/

    // ==================== BroadCast Manager ====================
    private lateinit var broadcastManager: BroadcastManager

    // Timer for IVS streaming duration (2 minutes)
    private var ivsStreamingTimer: CountDownTimer? = null
    private var ivsSurface: Surface? = null
    private var isIVSStreamingEnabled = false

    // ==================== RabbitMQ Manager ====================
    private lateinit var rabbitManager: RabbitManager
    private lateinit var deviceId: String
    private var streamLink = ""
    private var currentThreatId: String? = null
    private var currentChannelId: String? = null

    // ==================== Audio Classification ====================
    // *dlt private var audioClassifierHelper: AudioClassifierHelper? = null
    // *dlt private var audioRecord: AudioRecord? = null
    // *dlt private var isAudioRecording = false
    // *dlt private var audioJob: Job? = null
    // *dlt private val MODEL_INPUT_SIZE = 15600
    // Variable para controlar la frecuencia del Toast y evitar spam en pantalla
    private var lastToastTime: Long = 0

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
                val showOverlays = viewModel.configPreviewEnabled.value == true && viewModel.configToggleLandmarks.value == true
                binding.overlay.apply {
                    if (showOverlays) {
                        setObjectResults(boxes, w, h)
                    } else {
                        clear()
                    }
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
                val showOverlays = viewModel.configPreviewEnabled.value == true && viewModel.configToggleLandmarks.value == true
                binding.overlay.apply {
                    val boxesToDraw = boxes.filter { it.clsName != "non_violence" }
                    if (showOverlays && boxesToDraw.isNotEmpty()) {
                        setObjectResults(boxesToDraw, w, h)
                    } else {
                        clear()
                    }
                    invalidate()
                }
                // Update detection status UI
                updateDetectionStatusUI()
            }
        }
    }

    // ==================== Alert System ====================
    
    /*private lateinit var personAlertManager: AlertDetectionManager*/
    /*private val personAlertConfig = AlertConfig.personDetection()*/
    private lateinit var firebaseAlertService: FirebaseAlertService
    private lateinit var wasiBackendIntegrationService: WasiBackendIntegrationService
    private lateinit var streamingRepository: StreamingRepository
    private lateinit var pistolAlertManager: AlertDetectionManager
    private lateinit var knifeAlertManager: AlertDetectionManager
    private lateinit var handsUpAlertManager: AlertDetectionManager
    private lateinit var aimAlertManager: AlertDetectionManager
    private val pistolAlertConfig = AlertConfig.pistolDetection()
    private val knifeAlertConfig = AlertConfig.knifeDetection()
    private val handsUpAlertConfig = AlertConfig.handsUpDetection()
    private val aimAlertConfig = AlertConfig.aimingDetection()

    // ==================== Audio Recording ====================
    
    /*private var mediaRecorder: MediaRecorder? = null
    private var recordedFilePath: String? = null
    private val recordHandler = Handler(Looper.getMainLooper())*/

    // ==================== Video Recording ====================
    
    // *dlt private var videoIncidentManager: VideoIncidentManager? = null
    // ==================== Frame Processing ====================
    
    private var frameCount = 0
    private var lastUploadTime = 0L

    // ==================== Lifecycle Methods ====================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        broadcastManager = BroadcastManager(requireContext(), this)
        setupBroadcastCamera()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _detectionBinding = FragmentDetectionBinding.inflate(inflater, container, false)
        return detectionBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        detectionBinding.previewView.post {
            setUpCamera()
        }
        initServices()
        setUpListeners()
        setUpObservers()
        observeStreamingEvents()
    }

    private fun observeStreamingEvents() {
        viewModel.streamingEvent.observe(viewLifecycleOwner) { event ->
            when (event) {
                is StreamingEvent.Started -> {
                    handleStreamingStarted(event.channelId, event.ingestUrl)
                    viewModel.clearStreamingEvent() // Limpiar después de procesar
                }
                is StreamingEvent.Stopped -> {
                    /*handleStreamingStopped()
                    viewModel.clearStreamingEvent()*/
                }
                null -> { /* Evento limpiado */ }
            }
        }
    }

    private fun handleStreamingStarted(
        channelId: String?,
        ingestUrl: String?
    ) {
        //requestIvsCredentials(channelId)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindCameraUseCases()
    }

    override fun onDestroyView() {
        _detectionBinding = null
        super.onDestroyView()
        cameraExecutor.shutdown()
        /*recordHandler.removeCallbacksAndMessages(null)
        mediaRecorder?.release()
        mediaRecorder = null*/
        // *dlt videoIncidentManager?.cleanup()        cameraBound = false
        broadcastManager.release()
        // *dlt stopAudioDetection()

        // Limpiar timer de transmisión IVS
        ivsStreamingTimer?.cancel()
        ivsStreamingTimer = null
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

        rabbitManager = RabbitManager()
        rabbitManager.startService()
        rabbitManager.streamingEventListener = viewModel.streamingEventListener

        firebaseAlertService = FirebaseAlertService(requireContext())
        wasiBackendIntegrationService = WasiBackendIntegrationService(requireContext())

        // Inicializar repositorio de streaming
        streamingRepository = StreamingRepository()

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

        personDetectorHelper = PersonDetectorHelper(
            context = requireContext(),
            objectDetectorListener = this
        )

        weaponDetectorHelper = BaseDetectorHelper(
            context = requireContext(),
            modelPath = "lite_weapon_model_v1.tflite",
            labelPath = "weapons_labels.txt",
            detectorType =  BaseDetectorHelper.DetectorType.WEAPON,
            detectorListener = detectorListener
        )

        /*personAlertManager = AlertDetectionManager(
            config = personAlertConfig,
            onAlertTriggered = { detectionResult ->
                handleAlertTriggered(detectionResult)
            }
        )*/

        /*violenceDetectorHelper = BaseDetectorHelper(
            context = requireContext(),
            modelPath = "violencev4.tflite",
            labelPath = "violence_labels.txt",
            detectorType =  BaseDetectorHelper.DetectorType.VIOLENCE,
            detectorListener = detectorListener
        )*/

        cameraExecutor = Executors.newSingleThreadExecutor()

        viewModel.initServiceB2()
        // *dlt setupAudioClassifier()
        // *dlt startAudioDetection()
        startScreamDetectionService()
        _graphicPoseOverlay = detectionBinding.graphicOverlay

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .setPreferredHardwareConfigs(PoseDetectorOptions.CPU)
            .build()

        poseDetector = PoseDetection.getClient(options)
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val processor = PoseClassifierProcessor(requireContext().applicationContext, true)
                poseClassifierProcessor = processor
            } catch (e: Exception) {
                Log.e(TAG, "Pose classifier init error async: ${e.message}", e)
                poseClassifierProcessor = null
            }
        }

        detectionBinding.apply {
            btnTogglePreview.isActivated = viewModel.configPreviewEnabled.value == true
            btnToggleDetectionOverlay.isActivated = viewModel.configToggleLandmarks.value == true
            btnRotateCamera.isActivated = true
            btnToggleSaveRecording.isActivated = viewModel.saveVidOnDevice.value == true
        }
    }

    /**
     * Configura la cámara IVS para la transmisión
     * El Surface obtenido será usado por ImageAnalysis para enviar frames
     */
    private fun setupBroadcastCamera() {
        broadcastManager.initialize()

        // Obtener el Surface de IVS donde se enviarán los frames desde ImageAnalysis
        ivsSurface = broadcastManager.setupDeviceCamera()

        if (ivsSurface == null) {
            Log.e("StreamingFragment", "No se pudo obtener el Surface de IVS")
            Toast.makeText(requireContext(), "Error al configurar el streaming", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startScreamDetectionService() {
        val intent = android.content.Intent(requireContext(), com.wasiprotect.camerawasi.services.ScreamDetectionService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            requireContext().startForegroundService(intent)
        } else {
            requireContext().startService(intent)
        }

        lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                com.wasiprotect.camerawasi.services.ScreamDetectionService.detectionScore.collect { score ->
                    updateAudioUi(score)
                }
            }
        }
    }

    private fun updateAudioUi(score: Float) {
        val percentage = (score * 100).toInt()
        try {
            _detectionBinding?.audioProgress?.progress = percentage
            if (score > 0.80f) {
                _detectionBinding?.audioStatusText?.text = "¡GRITO DETECTADO! ($percentage%)"
                _detectionBinding?.audioProgress?.progressTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.RED)
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastToastTime > 3000) {
                    android.widget.Toast.makeText(requireContext(), "Alerta grito", android.widget.Toast.LENGTH_SHORT).show()
                    lastToastTime = currentTime
                }
            } else {
                _detectionBinding?.audioStatusText?.text = "Audio: Escuchando ($percentage%)"
                _detectionBinding?.audioProgress?.progressTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#03DAC5"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error al actualizar la UI: ${e.message}")
        }
    }

    /* *dlt 
    private fun setupAudioClassifier() {
        // ...
    }

    private fun startAudioDetection() {
        // ...
    }

    private fun stopAudioDetection() {
        // ...
    }
    */

    private fun createVideoIncidentManager() {
        /* *dlt 
        val backblazeService = BackblazeService()
        videoIncidentManager = VideoIncidentManager(
            context = requireContext(),
            backblazeService = backblazeService
        ).apply {
            onRecordingStopped = { compressedFile ->
                activity?.runOnUiThread {
                    lifecycleScope.launch {
                        if(saveVideoOnDevice){
                            val success = saveVideoToGallery(compressedFile)
                            if (success) {
                                Toast.makeText(
                                    requireContext(),
                                    "Video saved to gallery",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                Log.e(TAG, "Error while saving video on device")
                            }
                        }
                        uploadCompressedVideo(compressedFile)
                    }
                }
            }
        }
        try {
            viewModel.setVideoIncidentManager(videoIncidentManager!!)
        } catch (e: Exception) {
            Log.w(TAG, "viewModel.setVideoIncidentManager failed: ${e.message}")
        }
        */
    }

    private fun uploadCompressedVideo(compressedFile: File) {
        if (!BuildConfig.ENABLE_BACKBLAZE) {
            return
        }

        lifecycleScope.launch {
            try {
                val backblaze = BackblazeService()

                val fileId = withContext(Dispatchers.IO) {
                    if (!compressedFile.exists()) {
                        Log.e(TAG, "File to upload does not exist: ${compressedFile.absolutePath}")
                        return@withContext null
                    }

                    try {
                        backblaze.getUploadUrl()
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

                if (fileId.isNullOrBlank()) {
                    val sizeMb = compressedFile.length().toDouble() / (1024.0 * 1024.0)
                    Log.e(TAG, "Failed to upload video - fileId null. Name: ${compressedFile.name}, Size: ${String.format("%.2f", sizeMb)} MB")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in upload process: ${e.message}", e)
            }
        }
    }

    // ==================== Observer ====================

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
                // *dlt stopAudioDetection()
            } else {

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

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                wasiBackendIntegrationService.syncDeviceRegistrationAndLocation()

                while (true) {
                    delay(BackendConstants.LOCATION_SYNC_INTERVAL_MS)
                    wasiBackendIntegrationService.syncDeviceLocationIfNeeded()
                }
            }
        }

        viewModel.poseElapsedMs.observe(viewLifecycleOwner){ time ->
            poseInferenceTime = time
        }

        viewModel.configPreviewEnabled.observe(viewLifecycleOwner) { enabled ->
            /* //Use this part when you need to stop the detection
            if (enabled) {
                setUpCamera()
            } else {
                // desactivar preview / analyzer
                cameraProvider?.unbind(preview, imageAnalyzer)
                preview?.setSurfaceProvider(null)
                imageAnalyzer?.clearAnalyzer() // si aplica
            }*/
            if(enabled){
                detectionBinding.previewView.visibility = View.VISIBLE
                detectionBinding.graphicOverlay.visibility = View.VISIBLE
                detectionBinding.overlay.visibility = View.VISIBLE

            }else{
                detectionBinding.previewView.visibility = View.GONE
                detectionBinding.graphicOverlay.visibility = View.GONE
                detectionBinding.overlay.visibility = View.GONE
                try {
                    detectionBinding.overlay.apply {
                        clear()
                        postInvalidate()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error limpiando overlay: ${e.message}")
                }

                try {
                    _graphicPoseOverlay?.apply {
                        clear()
                        postInvalidate()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error limpiando graphicPoseOverlay: ${e.message}")
                }
            }
        }



        viewModel.configToggleLandmarks.observe(viewLifecycleOwner) { enabled ->
            if (enabled) {
                detectionBinding.graphicOverlay.visibility = View.VISIBLE
                detectionBinding.overlay.visibility = View.VISIBLE
            } else {
                detectionBinding.graphicOverlay.visibility = View.GONE
                detectionBinding.overlay.visibility = View.GONE

                try {
                    detectionBinding.overlay.apply {
                        clear()
                        postInvalidate()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error limpiando overlay: ${e.message}")
                }

                try {
                    _graphicPoseOverlay?.apply {
                        clear()
                        postInvalidate()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error limpiando graphicPoseOverlay: ${e.message}")
                }
            }
        }

        // Observador opcional para el estado del temporizador de alertas
        viewModel.canSendAlert.observe(viewLifecycleOwner) { canSend ->
            // Opcional: Mostrar en UI el estado del temporizador
            if (!canSend) {
                val remainingTime = viewModel.getRemainingCooldownSeconds()
                // Alert in cooldown period
            }
        }
    }

    // ==================== Listeners ====================
    /**
     * Sets up UI component listeners.
     * Handles capture button for video recording toggle.
     */
    private fun setUpListeners() {
        detectionBinding.apply {
            /*captureButton.setOnClickListener {
                if (!hasAudioAndCameraPermissions()) return@setOnClickListener
                if(!viewModel.isRecording){
                    startAudioRecording()
                }
                
                // *dlt videoIncidentManager?.startSingleRecording()
            }*/
            btnTogglePreview.setOnClickListener {
                viewModel.togglePreview()
                val state = !btnTogglePreview.isActivated
                btnTogglePreview.isActivated = state
            }
            btnRotateCamera.setOnClickListener {
                toggleUiOrientation()
            }
            btnToggleSaveRecording.setOnClickListener {
                viewModel.toggleSaveRecording()
                val state = !btnToggleSaveRecording.isActivated
                btnToggleSaveRecording.isActivated = state
                if (state) {
                    enableVideoSaving()
                } else {
                    disableVideoSaving()
                }
            }
            
            btnToggleDetectionOverlay.setOnClickListener {
                if (!btnTogglePreview.isActivated){
                    btnToggleDetectionOverlay.isActivated = false
                    return@setOnClickListener
                }
                viewModel.toggleDetectionOverlay()
                val state = !btnToggleDetectionOverlay.isActivated
                btnToggleDetectionOverlay.isActivated = state
            }

            /*btnToggleTransmission.setOnClickListener {
                if (broadcastManager.isStreaming()) {
                    broadcastManager.disconnect()
                } else {
                    broadcastManager.connect()
                }
            }*/

            btnSettings.setOnClickListener {
                toggleOptionsMenu()
            }
            btnStreamLink.setOnClickListener {
                if (streamLink.isNotEmpty()) {
                    // Copiar streamLink al portapapeles
                    val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Stream Link", streamLink)
                    clipboard.setPrimaryClip(clip)
                    btnStreamLink.isEnabled = true
                    Toast.makeText(requireContext(), "Enlace de stream copiado al portapapeles", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(requireContext(), "No se ha establecido una URL de transmisión", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private suspend fun createChannel(): Boolean {
        return try {
            val nanoId = NanoIdGenerator.randomNanoId(21)
            val name = "Canal_${Build.MODEL}"
            
            val response = streamingRepository.createChannel(
                StreamingChannelRequest(
                    id = nanoId,
                    deviceId = deviceId,
                    name = name
                )
            )
            
            if (response.isSuccessful) {
                Log.d(TAG, "Channel created successfully: Id: $nanoId, Name: $name, DeviceId: $deviceId")
                saveIvsValues(nanoId)
                true
            } else {
                Log.e(TAG, "Failed to create channel: ${response.code()} - ${response.message()}")
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error creating channel: ${e.message}", e)
            Toast.makeText(requireContext(), "Error creating streaming channel", Toast.LENGTH_SHORT).show()
            false
        }
    }

    // ==================== UI Animation Methods ====================

    private fun toggleOptionsMenu() {
        val collapsibleOptions = detectionBinding.collapsibleOptions
        val settingsButton = detectionBinding.btnSettings

        if (isOptionsMenuVisible) {
            // Ocultar menú con animación de derecha a izquierda
            collapsibleOptions.animate()
                .translationX(collapsibleOptions.width.toFloat())
                .alpha(0f)
                .setDuration(300)
                .withEndAction {
                    collapsibleOptions.visibility = View.GONE
                    collapsibleOptions.translationX = 0f
                    // Restaurar color normal del botón
                    settingsButton.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#2E000000")))
                }
                .start()
        } else {
            // Mostrar menú con animación de derecha a izquierda
            collapsibleOptions.visibility = View.VISIBLE
            collapsibleOptions.translationX = collapsibleOptions.width.toFloat()
            collapsibleOptions.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(300)
                .start()

            // Cambiar color del botón para indicar que está activo
            settingsButton.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#CC000000")))
        }

        isOptionsMenuVisible = !isOptionsMenuVisible
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun toggleUiOrientation() {
        if (isLockedPortrait) {
            // Shows the UI in landscape
            requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            isLockedPortrait = false
        } else {
            // Shows the UI in portrait
            requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            isLockedPortrait = true
        }
        bindCameraUseCases()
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
        /* *dlt
        if (videoIncidentManager == null) {
            return
        }
        if (!hasAudioAndCameraPermissions()) {
            return
        }
        if (viewModel.configPreviewEnabled.value != true) {
            return
        }
        lifecycleScope.launch {
            try {
                viewModel.startVideoRecording()
            } catch (e: Exception) {
                Log.e(TAG, "Error starting video recording: ${e.message}", e)
            }
        }
        */
    }

    /**
     * Timer for evidence frame collection during incidents.
     * Runs for 5 seconds, then stops recording and sends frames to Backblaze.
     */
    val timer = object: CountDownTimer(5000, 1000){
        override fun onFinish() {
            //stopRecording()
            viewModel.sendToBackblaze()
            viewModel.setIncidentActive(false)
            /*if (!recordedFilePath.isNullOrEmpty()) {
                // *dlt sendRecording()
            }*/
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

        val rotation = try {
            detectionBinding.previewView.display.rotation
        } catch (e: Exception) {
            // fallback si no está disponible
            Surface.ROTATION_0
        }

        preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .setTargetRotation(rotation)
            // *dlt .setTargetRotation(detectionBinding.viewFinder.display.rotation)
            .build()

        // *dlt val videoCapture = videoIncidentManager?.setupVideoCapture()
        imageAnalyzer = ImageAnalysis.Builder()
            // *dlt .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            // *dlt .setTargetRotation(detectionBinding.viewFinder.display.rotation)
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(rotation)
            .build()
            .also {
                it.setAnalyzer(cameraExecutor) { image ->
                    if (!::bitmapBuffer.isInitialized) {
                        bitmapBuffer = createBitmap(image.width, image.height)
                        frameRotation = image.imageInfo.rotationDegrees
                        // Para rotaciones de 90/270 el sistema intercambia ancho/alto.
                        if (frameRotation == 90 || frameRotation == 270) {
                            _graphicPoseOverlay!!.setImageSourceInfo(image.height, image.width, false)
                        } else {
                            _graphicPoseOverlay!!.setImageSourceInfo(image.width, image.height, false)
                        }
                    }
                    image.use { bitmapBuffer.copyPixelsFromBuffer(image.planes[0].buffer) }
                    val finalBitmap = if (frameRotation != 0) {
                        val matrix = Matrix().apply {
                            postRotate(frameRotation.toFloat())
                        }
                        // Recortar la región completa del bitmap base.
                        // Importante: los parámetros (x, y, width, height) deben estar dentro de
                        // los límites del bitmap origen, o Android lanza:
                        // "y + height must be <= bitmap.height()"
                        Bitmap.createBitmap(
                            bitmapBuffer,
                            0,
                            0,
                            bitmapBuffer.width,
                            bitmapBuffer.height,
                            matrix,
                            true
                        )
                    } else {
                        bitmapBuffer
                    }

                    personDetectorHelper.detect(bitmapBuffer, frameRotation, finalBitmap)
                    weaponDetectorHelper?.detect(finalBitmap)
                    //violenceDetectorHelper?.detect(finalBitmap)
                    // Enviar frame al IVS si está disponible y habilitado
                    if (ivsSurface != null && isIVSStreamingEnabled) {
                        renderBitmapToSurface(finalBitmap, ivsSurface!!)
                    }
                    if (viewModel.isIncidentActive.value == true) {
                        if(shouldUploadFrame()){
                            viewModel.processEvidenceFrame(finalBitmap)
                        }
                    }
                    // Liberar recursos solo si generamos un bitmap nuevo.
                    if (finalBitmap !== bitmapBuffer) {
                        finalBitmap.recycle()
                    }
                }
            }

        cameraProvider.unbindAll()

        try {
            cameraProvider.unbindAll()
            val previewEnabled = viewModel.configPreviewEnabled.value == true

            val useCases = mutableListOf<UseCase>()
            if (previewEnabled && preview != null) {
                useCases.add(preview!!)
            }

            imageAnalyzer?.let { useCases.add(it) }
            // *dlt videoCapture?.let { useCases.add(it) }
            cameraProvider.unbindAll()
            camera = cameraProvider.bindToLifecycle(
                this,
                cameraSelector,
                *useCases.toTypedArray()
            )

            if (previewEnabled) {
                preview?.setSurfaceProvider(detectionBinding.previewView.surfaceProvider)
            } else {
                preview?.setSurfaceProvider(null)
            }

            if (!cameraBound) {
                cameraBound = true
                tryStartVideoRecording()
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
        // Almacenar detecciones actuales para uso posterior cuando se detecten poses específicas
        currentPersonDetections = results
        currentImageHeight = imageHeight
        currentImageWidth = imageWidth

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
                    // NO dibujar recuadros de detección de personas por defecto
                    // Solo se dibujarán cuando se detecten poses específicas (handsup/aiming)
                }

                // Siempre limpiar el overlay de personas inicialmente
                binding.overlay.clear()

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

            // También limpiar los recuadros de personas cuando no hay crops
            activity?.runOnUiThread {
                _detectionBinding?.let { binding ->
                    binding.overlay.clear()
                    binding.overlay.invalidate()
                }
            }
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

                                // DIBUJAR RECUADROS DE PERSONAS SOLO PARA POSES ESPECÍFICAS
                                if (cls.lowercase() == "handsup" || cls.lowercase() == "aiming") {
                                    activity?.runOnUiThread {
                                        _detectionBinding?.let { binding ->
                                            // Verificar que las configuraciones permitan mostrar overlays
                                            if (viewModel.configPreviewEnabled.value == true &&
                                                viewModel.configToggleLandmarks.value == true &&
                                                currentPersonDetections != null) {

                                                // Dibujar los recuadros de detección de personas
                                                binding.overlay.setPersonResults(
                                                    currentPersonDetections!!,
                                                    currentImageHeight,
                                                    currentImageWidth
                                                )
                                                binding.overlay.invalidate()
                                            }
                                        }
                                    }
                                }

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
                            } else {
                                // Si el score es bajo, limpiar los recuadros de personas si están siendo mostrados
                                activity?.runOnUiThread {
                                    _detectionBinding?.let { binding ->
                                        binding.overlay.clear()
                                        binding.overlay.invalidate()
                                    }
                                }
                            }

                            // Agregar gráfico solo si la pose existe y esta activada la opcion
                            if (viewModel.configPreviewEnabled.value == true && viewModel.configToggleLandmarks.value == true && pose != null) {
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
        // Verificar si se puede enviar la alerta (temporizador de cooldown)
        if (!viewModel.canSendAlertNow()) {
            return
        }

        lifecycleScope.launch {
            try {
                // Check location permission
                if (!firebaseAlertService.hasLocationPermission()) {
                    Log.e(TAG, "❌ Location permission not available for Firebase alert")
                    activity?.runOnUiThread {
                        Toast.makeText(
                            requireContext(),
                            "Error: Location permission required for alerts",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@launch
                }

                deviceId = DeviceIdentityDataSource(requireContext()).getDeviceId()
                Log.e(TAG, "Device ID: $deviceId")
                requestIvsCredentials(deviceId)

                var documentId: String? = null
                var backendResult: NetworkResult<Unit>? = null
                // Check if the detected object is a pistol or knife to set incident active
                if (detectionResult.detectedObject == "gun" ||
                    detectionResult.detectedObject == "knife" ||
                    detectionResult.detectedObject == "handsup" ||
                    detectionResult.detectedObject == "aiming"
                    ) {
                    viewModel.setIncidentActive(true)
                    viewModel.stopLoopRecordingAndPersist()

                    documentId = firebaseAlertService.sendAlert(detectionResult)

                    // Marcar que se envió una alerta para activar el temporizador
                    viewModel.markAlertSent()
                }

                backendResult = wasiBackendIntegrationService.reportDetectionAnomaly(
                    detectionResult.detectedObject
                )

                activity?.runOnUiThread {
                    // Show Firebase alert notification
                    if (documentId != null) {
                        showAlertSentNotification(detectionResult)
                    } else {
                        Log.e(TAG,"⚠️ Failed to send alert to Firebase")
                    }

                    // Show backend anomaly response
                    when (val result = backendResult) {
                        is NetworkResult.Success -> {
                            Toast.makeText(
                                requireContext(),
                                "✅ Alert sent to backend successfully!",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        is NetworkResult.HttpError -> {
                            Log.e(TAG, "❌ Backend HTTP Error (${result.code}): ${result.message}")
                            Toast.makeText(
                                requireContext(),
                                "⚠️ Backend Error (${result.code}): ${result.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        is NetworkResult.NetworkError -> {
                            Log.e(TAG, "❌ Backend Network Error: ${result.throwable.message}")
                            Toast.makeText(
                                requireContext(),
                                "⚠️ Network Error: ${result.throwable.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        null -> {
                            Log.w(TAG, "⚠️ Backend result is null")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ Error sending alert: ${e.message}", e)
                activity?.runOnUiThread {
                    Toast.makeText(
                        requireContext(),
                        "❌ Error: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun requestIvsCredentials(channelId: String?){
        lifecycleScope.launch {
            try {
                if (channelId.isNullOrEmpty()) {
                    Log.e(TAG, "channelId es nulo o vacío")
                    return@launch
                }
                
                val apiResponse = withContext(Dispatchers.IO) {
                    streamingRepository.getChannelCredentials(channelId)
                }
                
                if (apiResponse.isSuccessful) {
                    val channelData = apiResponse.body()
                    if (channelData != null) {
                        val streamKey = channelData.streamKey
                        val status = channelData.status
                        val ingestUrl = channelData.ingestUrl
                        val playbackUrl = channelData.playbackUrl
                        //deviceId = wasiBackendIntegrationService.obtainDeviceId()
                        handleIvsCredentials(ingestUrl, streamKey, status, playbackUrl, channelId)
                    } else {
                        Log.e(TAG, "Respuesta vacía del servidor")
                    }
                } else {
                    val errorCode = apiResponse.code()
                    val errorBody = apiResponse.errorBody()?.string()
                    Log.e(TAG, "Error obteniendo credenciales: código=$errorCode, error=$errorBody")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Excepción obteniendo credenciales IVS: ${e.message}", e)
            }
        }
    }

    /**
     * Maneja las credenciales IVS obtenidas
     */
    private suspend fun handleIvsCredentials(ingestUrl: String, streamKey: String, status: String, playbackUrl: String, channelId: String) {
        val threadId = getNanoUuid21()
        currentThreatId = threadId
        currentChannelId = channelId
        Log.e(TAG, "☢️☢️IVS Channel Credentials: ingestUrl=$ingestUrl, streamKey=$streamKey, threadId=$threadId ,status=$status, playbackUrl=$playbackUrl")
        streamLink = playbackUrl
        when (status) {
            "AVAILABLE" -> {
                val finalURL = "rtmps://${ingestUrl}:443/app/"
                streamingRepository.startedStreamingChannel(this@DetectionFragment.deviceId, threadId)
                broadcastManager.setCredentials(finalURL,streamKey)
                broadcastManager.connect()
                
                // Notificar a RabbitMQ el inicio del stream
                rabbitManager.notifyStreamStarted(channelId, ingestUrl, playbackUrl)
                
                // Iniciar contador de minutos para finalizar transmisión automáticamente
                timerToStopStream(5L)
            }
            "BUSY" -> {
                // Canal ocupado
            }
            else -> {
                // Canal en otro estado
            }
        }
    }

    private fun getNanoUuid21(): String {
        val alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        val size = 21
        val random = SecureRandom()
        val id = StringBuilder()

        for (i in 0 until size) {
            val index = random.nextInt(alphabet.length)
            id.append(alphabet[index])
        }
        return id.toString()
    }

    /**
     * Inicia el contador de n minutos para finalizar automáticamente la transmisión IVS
     */
    private fun timerToStopStream(minutes: Long) {
        // Cancelar timer previo si existe
        ivsStreamingTimer?.cancel()

        // Crear timer de n minutos con intervalos de 1 segundo (1000 ms)
        ivsStreamingTimer = object : CountDownTimer((60000*minutes), 1000) {
            override fun onTick(millisUntilFinished: Long) {
                // Timer running
            }

            override fun onFinish() {
                if (isIVSStreamingEnabled){
                    stopIvsStreaming()
                }
            }
        }

        ivsStreamingTimer?.start()
    }

    /**
     * Detiene la transmisión IVS y limpia recursos
     */
    private fun stopIvsStreaming() {
        try {
            if (broadcastManager.isStreaming()) {
                broadcastManager.disconnect()
            }
            // Notificar a RabbitMQ que el stream se detuvo
            currentChannelId?.let { channelId ->
                rabbitManager.notifyStreamStopped(channelId)
            }
            
            // Notificar al backend sobre la detención
            currentThreatId?.let { threatId ->
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val response = streamingRepository.stoppedStreamingChannel(deviceId, threatId)
                        if (response.isSuccessful) {
                            Log.i(TAG, "Notificado al backend detención del stream (threatId: $threatId)")
                        } else {
                            Log.e(TAG, "Error del backend al detener stream: ${response.code()}")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Excepción notificando al backend detención del stream", e)
                    }
                }
            }
            currentThreatId = null
        } catch (e: Exception) {
            Log.e(TAG, "Error al detener transmisión IVS: ${e.message}", e)
        } finally {
            // Cancelar y limpiar el timer
            ivsStreamingTimer?.cancel()
            ivsStreamingTimer = null
        }
    }

    /**
     * Función pública para detener manualmente la transmisión IVS desde otras partes del código
     */
    fun stopIvsStreamingManually() {
        stopIvsStreaming()
    }

    /**
     * Verifica si la transmisión IVS está activa
     * @return true si está transmitiendo, false en caso contrario
     */
    fun isIvsStreamingActive(): Boolean {
        return try {
            broadcastManager.isStreaming() && ivsStreamingTimer != null
        } catch (e: Exception) {
            Log.e(TAG, "Error verificando estado de transmisión IVS: ${e.message}")
            false
        }
    }



    /**
     * Update detection status UI based on current detection state
     */
    private fun updateDetectionStatusUI() {
        _detectionBinding?.let { binding ->
            /*val personStatus = personAlertManager.getDetectionStatus()*/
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
                ContextCompat.getColor(requireContext(), R.color.holo_red_dark)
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
                    Color.parseColor("#CC000000")
                )
            }, 3000)
        }
    }

    private fun enableVideoSaving() {
        if (saveVideoOnDevice) return
        saveVideoOnDevice = true

        /* *dlt
        if (videoIncidentManager == null) {
            createVideoIncidentManager()
        }
        */
        bindCameraUseCases()
        tryStartVideoRecording()
    }

    private fun disableVideoSaving() {
        if (!saveVideoOnDevice) return
        saveVideoOnDevice = false
        try {
            viewModel.stopLoopRecordingAndPersist()
        } catch (e: Exception) {
            // ...existing code...
        }
        /* *dlt
        try {
            videoIncidentManager?.cleanup()
        } catch (e: Exception) {
            Log.w(TAG, "videoIncidentManager.cleanup() failed: ${e.message}")
        } finally {
            videoIncidentManager = null
        }
        */
        bindCameraUseCases()
    }

    /**
     * Renderiza un bitmap en el Surface de IVS
     */
    private fun renderBitmapToSurface(bitmap: Bitmap, surface: android.view.Surface) {
        try {
            val canvas = surface.lockCanvas(null)
            canvas?.let {
                // Limpiar canvas
                it.drawColor(Color.BLACK)

                // Dibujar el bitmap escalado al tamaño del canvas
                val srcWidth = bitmap.width.toFloat()
                val srcHeight = bitmap.height.toFloat()
                val dstWidth = it.width.toFloat()
                val dstHeight = it.height.toFloat()

                // Calcular escala para mantener aspect ratio
                val scale = Math.min(dstWidth / srcWidth, dstHeight / srcHeight)
                val scaledWidth = srcWidth * scale
                val scaledHeight = srcHeight * scale

                // Centrar la imagen
                val left = (dstWidth - scaledWidth) / 2f
                val top = (dstHeight - scaledHeight) / 2f

                val matrix = Matrix()
                matrix.setScale(scale, scale)
                matrix.postTranslate(left, top)

                it.drawBitmap(bitmap, matrix, null)
                surface.unlockCanvasAndPost(it)
            }
        } catch (e: Exception) {
            Log.e("StreamingFragment", "Error renderizando en Surface", e)
        }
    }

    fun updateBroadcastUI(state: BroadcastState) {
        when (state) {
            BroadcastState.DISCONNECTED, BroadcastState.ERROR -> {
                isIVSStreamingEnabled = false
                /*detectionBinding.btnToggleTransmission.text = "INICIAR TRANSMISIÓN"
                detectionBinding.btnToggleTransmission.backgroundTintList = ColorStateList.valueOf(Color.BLUE)
                detectionBinding.btnToggleTransmission.isEnabled = true
                detectionBinding.transmissionProgress.visibility = View.INVISIBLE*/
            }
            BroadcastState.CONNECTING -> {
                /*detectionBinding.btnToggleTransmission.text = "CONECTANDO..."
                detectionBinding.btnToggleTransmission.isEnabled = false
                detectionBinding.transmissionProgress.visibility = View.VISIBLE*/
            }
            BroadcastState.CONNECTED -> {
                /*detectionBinding.btnToggleTransmission.text = "DETENER TRANSMISIÓN"
                detectionBinding.btnToggleTransmission.backgroundTintList = ColorStateList.valueOf(Color.RED)
                detectionBinding.btnToggleTransmission.isEnabled = true
                detectionBinding.transmissionProgress.visibility = View.INVISIBLE*/

                Toast.makeText(requireContext(), "Transmision Iniciada", Toast.LENGTH_SHORT).show()
                isIVSStreamingEnabled = true
            }
            else -> { /* Manejar otros estados si es necesario */ }
        }
    }

    override fun onStateChanged(state: BroadcastState) {
        requireActivity().runOnUiThread {
            updateBroadcastUI(state)
        }
    }

    override fun onBroadcastError(exception: String) {
        requireActivity().runOnUiThread {
            Toast.makeText(requireContext(), "Error de transmisión: $exception", Toast.LENGTH_LONG).show()
        }
    }


    // ==================== Audio Recording ====================

    /**
     * Creates MediaRecorder instance based on Android version.
     *
     * @return MediaRecorder instance configured for the current Android version
     */
    /*private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(requireContext())
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }*/

    /**
     * Starts audio recording to a temporary file.
     * Configures AAC audio encoding at 128kbps, 44.1kHz sampling rate.
     */
    /*private fun startAudioRecording() {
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
    }*/

    /**
     * Stops audio recording and releases MediaRecorder resources.
     */
    /*private fun stopRecording() {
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
    }*/

    /**
     * Uploads recorded audio file to AWS S3 and observes upload status.
     */
    /*private fun sendRecording() {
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
    }*/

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
     * Saves the IVS channel ID to SharedPreferences
     * @param channelId The nano ID of the created IVS channel
     */
    private fun saveIvsValues(channelId: String) {
        try {
            val sharedPreferences = requireContext().getSharedPreferences("ivs_channel_prefs", Context.MODE_PRIVATE)
            with(sharedPreferences.edit()) {
                putString("channel_id", channelId)
                //putLong("channel_created_at", System.currentTimeMillis())
                apply()
            }
            Log.e(TAG, "IVS Channel ID saved: $channelId")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving IVS Channel ID: ${e.message}", e)
        }
    }

    /**
     * Gets the stored IVS channel ID from SharedPreferences
     * @return The stored channel ID or null if not found
     */
    private fun getStoredIvsChannelId(): String? {
        return try {
            val sharedPreferences = requireContext().getSharedPreferences("ivs_channel_prefs", Context.MODE_PRIVATE)
            sharedPreferences.getString("channel_id", null)
        } catch (e: Exception) {
            Log.e(TAG, "Error retrieving IVS Channel ID: ${e.message}", e)
            null
        }
    }

    /**
     * Checks if there's a stored IVS channel ID
     * @return true if channel ID exists, false otherwise
     */
    fun hasStoredIvsChannelId(): Boolean {
        return getStoredIvsChannelId() != null
    }



    /**
     * Clears the stored IVS channel data
     */
    private fun clearStoredIvsData() {
        try {
            val sharedPreferences = requireContext().getSharedPreferences("ivs_channel_prefs", Context.MODE_PRIVATE)
            with(sharedPreferences.edit()) {
                remove("channel_id")
                remove("channel_created_at")
                apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing IVS Channel data: ${e.message}", e)
        }
    }
}





