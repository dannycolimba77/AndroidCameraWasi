package com.wasiprotect.camerawasi.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amplifyframework.core.Amplify
import com.wasiprotect.camerawasi.BuildConfig
import com.wasiprotect.camerawasi.models.video.VideoIncidentManager
import com.wasiprotect.camerawasi.services.BackblazeService
import android.graphics.Rect
import com.wasiprotect.camerawasi.services.RabbitManager
import org.tensorflow.lite.task.vision.detector.Detection
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * ViewModel para gestión de detección de incidentes y captura de evidencia.
 * 
 * Coordina la detección de incidentes, captura de frames de evidencia,
 * grabación de video, y subida de contenido a Backblaze B2 y AWS S3.
 * 
 * Responsabilidades:
 * - Gestión de estado de incidentes activos
 * - Captura y almacenamiento temporal de frames de evidencia
 * - Control de grabación de video (bucle continuo y persistencia)
 * - Subida de imágenes a Backblaze B2
 * - Subida de audio a AWS S3 mediante Amplify
 */
class DetectionViewModel : ViewModel() {

    companion object {
        private const val TAG = "DetectionViewModel"
        private const val MAX_EVIDENCE_FRAMES = 30 // Maximum frames to capture per incident
        private const val JPEG_QUALITY = 85 // JPEG compression quality (0-100)
        private const val EXPAND_FACTOR = 0.35f
    }

    // ==================== App Configuration ====================

    private val _configPreviewEnabled = MutableLiveData(true)
    val configPreviewEnabled: LiveData<Boolean> = _configPreviewEnabled

    // Setters / toggles (main thread)
    fun togglePreview() { _configPreviewEnabled.value = !(_configPreviewEnabled.value ?: true) }

    private val _saveVidOnDevice = MutableLiveData(true)
    val saveVidOnDevice: LiveData<Boolean> = _saveVidOnDevice

    // Setters / toggles (main thread)
    fun toggleSaveRecording() { _saveVidOnDevice.value = !(_saveVidOnDevice.value ?: true) }

    private val _configToggleLandmarks = MutableLiveData(true)
    val configToggleLandmarks: LiveData<Boolean> = _configToggleLandmarks

    // Setters / toggles (main thread)
    fun toggleDetectionOverlay() { _configToggleLandmarks.value = !(_configToggleLandmarks.value ?: true) }

    // ==================== Services ====================
    
    private val backblazeService = BackblazeService()
    private var videoIncidentManager: VideoIncidentManager? = null

    // ==================== State - Incident Detection ====================
    
    private val _isIncidentActive = MutableLiveData(false)
    val isIncidentActive: LiveData<Boolean> = _isIncidentActive

    private val _frameCounter = MutableLiveData(0)
    val frameCounter: LiveData<Int> = _frameCounter

    private val _evidenceFrames = MutableLiveData<List<Bitmap>>()

    // ==================== State - Video Recording ====================
    
    var isRecording: Boolean = false // Simple recording state flag
    
    private val _isRecordingVideo = MutableStateFlow(false)
    val isRecordingVideo: StateFlow<Boolean> = _isRecordingVideo.asStateFlow()

    // ==================== State - Upload Status ====================
    
    private val _uploadStatus = MutableLiveData<String>()
    val uploadStatus: LiveData<String> = _uploadStatus

    private val _uploadKey = MutableLiveData<String?>()
    val uploadKey: LiveData<String?> = _uploadKey
    
    // ==================== Hands Up Alert ====================

    private val _personCrops = MutableStateFlow<List<Pair<Bitmap, Rect>>>(emptyList())
    val personCrops: StateFlow<List<Pair<Bitmap, Rect>>> = _personCrops.asStateFlow()

    private val _handsUpAlert = MutableLiveData(false)
    val handsUpAlert: LiveData<Boolean> = _handsUpAlert

    // ==================== Alert Timer Control ====================

    private var lastAlertTimestamp: Long = 0L
    private val alertCooldownMs: Long = 60_000L // 1 minuto en milliseconds

    private val _canSendAlert = MutableLiveData(true)
    val canSendAlert: LiveData<Boolean> = _canSendAlert

    private var handsUpStartTime: Long = 0
    private var lastHandsUpState = false
    private val HANDS_UP_THRESHOLD_MS = 2000L
    private val MIN_ARM_ANGLE = 55f
    private val MAX_ARM_ANGLE = 170f
    private val MIN_CONFIDENCE = 0.6f
    private val SHOULDER_ELEVATION_FACTOR = 0.75f

    private var trackedPoseName: String = "Desconocido"
    private var poseStartTimeMs: Long = 0L
    private val REQUIRED_POSE_DURATION_MS: Long = 3_500L // 3 segundos

    private val _detectedClass = MutableLiveData("Desconocido")
    val detectedClass: LiveData<String> = _detectedClass
    private val _poseElapsedMs: MutableLiveData<Double> = MutableLiveData(0.0)
    val poseElapsedMs: LiveData<Double> = _poseElapsedMs
    private var poseAlertSent: Boolean = false
    private var poseLastAlertTime: Long = 0L
    private val POSE_ALERT_COOLDOWN_MS: Long = 10_000L

    // LiveData para notificar al Fragment
    private val _streamingCredentials = MutableLiveData<StreamingCredentials?>()
    val streamingCredentials: LiveData<StreamingCredentials?> = _streamingCredentials

    private val _streamingEvent = MutableLiveData<StreamingEvent?>()
    val streamingEvent: LiveData<StreamingEvent?> = _streamingEvent

    // Implementar el listener
    val streamingEventListener = object : RabbitManager.StreamingEventListener {
        override fun onStreamingStarted(channelId: String?, ingestUrl: String?) {
            _streamingEvent.postValue(
                StreamingEvent.Started(channelId, ingestUrl)
            )
        }

        override fun onStreamingStopped() {
            _streamingEvent.postValue(StreamingEvent.Stopped)
        }
    }

    fun clearStreamingEvent() {
        _streamingEvent.postValue(null)
    }

    // ==================== Initialization ====================

    /**
     * Initializes Backblaze B2 service for file uploads.
     * Must be called before attempting any uploads to Backblaze.
     */
    fun initServiceB2() {
        viewModelScope.launch {
            if (!BuildConfig.ENABLE_BACKBLAZE) {
                Log.d(TAG, "Backblaze disabled by config (ENABLE_BACKBLAZE=false)")
                return@launch
            }

            try {
                backblazeService.initialize()
            } catch (e: Exception) {
                Log.e(TAG, "Backblaze initialization skipped: ${e.message}", e)
            }
        }
    }

    /**
     * Obtains a new upload URL from Backblaze B2.
     * Required before uploading files to refresh the upload endpoint.
     */
    fun getNewUrlUpload() {
        viewModelScope.launch {
            if (!BuildConfig.ENABLE_BACKBLAZE) {
                return@launch
            }

            try {
                backblazeService.getUploadUrl()
            } catch (e: Exception) {
                Log.e(TAG, "Backblaze upload URL skipped: ${e.message}", e)
            }
        }
    }

    /**
     * Configures the VideoIncidentManager for handling video recordings.
     * Sets up callbacks for segment completion events.
     * 
     * @param manager initialized VideoIncidentManager instance
     */
    fun setVideoIncidentManager(manager: VideoIncidentManager) {
        videoIncidentManager = manager

        manager.onSegmentCompleted = { file ->
            Log.d(TAG, "Loop segment completed: ${file.name}")
        }
    }

    // ==================== Incident Management ====================

    /**
     * Sets the incident active state.
     * When activated, starts capturing evidence frames.
     * 
     * @param active true to activate incident mode, false to deactivate
     */
    fun setIncidentActive(active: Boolean) {
        _isIncidentActive.postValue(active)
        if (active) {
            _frameCounter.postValue(0)
        }
    }

    /**
     * Increments the evidence frame counter.
     */
    fun incrementFrameCounter() {
        val currentCount = _frameCounter.value ?: 0
        _frameCounter.postValue(currentCount + 1)
    }

    /**
     * Processes and stores an evidence frame during an active incident.
     * Automatically deactivates incident mode after reaching maximum frames.
     * 
     * @param imgBitmap bitmap image to store as evidence
     */
    fun processEvidenceFrame(imgBitmap: Bitmap) {
        val currentList = _evidenceFrames.value ?: emptyList()
        if (currentList.size >= MAX_EVIDENCE_FRAMES) {
            return // Maximum capacity reached
        }
        
        val newList = currentList.toMutableList().apply { add(imgBitmap) }
        _evidenceFrames.postValue(newList)
        incrementFrameCounter()
    }

    // ==================== Video Recording ====================

    /**
     * Sets the simple recording state flag.
     * 
     * @param state recording state to set
     */
    fun setRecordingState(state: Boolean) {
        isRecording = state
    }

    /**
     * Starts continuous loop video recording.
     * Videos are recorded in segments and kept in a circular buffer
     * until an incident is marked for persistence.
     */
    fun startVideoRecording() {
        val manager = videoIncidentManager ?: run {
            Log.e(TAG, "VideoIncidentManager not configured")
            return
        }
        
        Log.d(TAG, "Starting loop recording")
        _isRecordingVideo.value = true
        manager.startLoopRecording()
    }

    /**
     * Marks the current segment for persistence and stops the loop.
     * The current and next segments will be saved instead of discarded.
     */
    fun stopLoopRecordingAndPersist() {
        val manager = videoIncidentManager ?: run {
            Log.e(TAG, "VideoIncidentManager not configured")
            return
        }

        Log.d(TAG, "Marking next segment for persistence")
        _isRecordingVideo.value = false
        manager.setPostIncidentDuration()
        manager.markNextSegmentForPersist()
    }

    // ==================== Upload to Backblaze ====================

    /**
     * Uploads stored evidence frames to Backblaze B2.
     * Currently uploads only the first frame as JPEG.
     * Clears evidence frames after successful upload.
     */
    fun sendToBackblaze() {
        if (!BuildConfig.ENABLE_BACKBLAZE) {
            Log.d(TAG, "Backblaze disabled - skipping evidence upload")
            _evidenceFrames.postValue(emptyList())
            _frameCounter.postValue(0)
            return
        }

        val bitmaps = _evidenceFrames.value ?: emptyList()
        if (bitmaps.isEmpty()) {
            Log.d(TAG, "No frames to upload")
            return
        }
        
        viewModelScope.launch {
            val bitmap = bitmaps[0]
            val jpegImg = preprocessImageToJpeg(bitmap)
            val fileName = "detection_${System.currentTimeMillis()}.jpg"
            val fileId = backblazeService.uploadJpegBytes(jpegImg, fileName)

            if (fileId != null) {
                Log.d(TAG, "Image uploaded successfully: $fileId")
            } else {
                Log.e(TAG, "Failed to upload image")
            }
            
            _evidenceFrames.postValue(emptyList())
            _frameCounter.postValue(0)
        }
    }

    /**
     * Converts a bitmap to JPEG byte array with optional quality compression.
     * Handles bitmaps with alpha channel by converting to white background.
     * 
     * @param bitmap source bitmap to convert
     * @param quality JPEG compression quality (0-100)
     * @return byte array containing JPEG data, or empty array on error
     */
    private fun preprocessImageToJpeg(bitmap: Bitmap, quality: Int = JPEG_QUALITY): ByteArray {
        var bitmapToCompress: Bitmap? = null
        return try {
            bitmapToCompress = if (bitmap.hasAlpha()) {
                val converted = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(converted)
                canvas.drawColor(android.graphics.Color.WHITE)
                val paint = android.graphics.Paint().apply { isFilterBitmap = true }
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
                converted
            } else {
                bitmap
            }

            val output = java.io.ByteArrayOutputStream()
            bitmapToCompress.compress(Bitmap.CompressFormat.JPEG, quality, output)
            output.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "Error converting bitmap to JPEG", e)
            ByteArray(0)
        } finally {
            if (bitmapToCompress != null && bitmapToCompress !== bitmap && !bitmapToCompress.isRecycled) {
                bitmapToCompress.recycle()
            }
        }
    }

    // ==================== Upload to AWS S3 ====================

    /**
     * Uploads an audio file to AWS S3 using Amplify Storage.
     * Updates upload status via LiveData for UI observation.
     * 
     * @param recordedFilePath absolute path to the audio file to upload
     */
    fun uploadAudioToS3(recordedFilePath: String) {
        val file = File(recordedFilePath)
        if (!file.exists()) {
            Log.e(TAG, "File not found: $recordedFilePath")
            _uploadStatus.postValue("FILE_NOT_FOUND")
            return
        }

        val key = "audio/${System.currentTimeMillis()}_${file.name}"

        _uploadStatus.postValue("UPLOADING")
        Amplify.Storage.uploadFile(
            key,
            file,
            { result ->
                Log.i(TAG, "Successfully uploaded: ${result.key}")
                _uploadStatus.postValue("SUCCESS")
                _uploadKey.postValue(result.key)
            },
            { error ->
                Log.e(TAG, "Upload failed", error)
                _uploadStatus.postValue("ERROR: ${error.message}")
                _uploadKey.postValue(null)
            }
        )
    }

    // ==================== Lifecycle ====================

    /**
     * Cleans up resources when ViewModel is cleared.
     * Releases video recording resources.
     */
    override fun onCleared() {
        super.onCleared()
        videoIncidentManager?.cleanup()
    }

    // ==================== Pose Detection Process ====================
    /**
     * Updates the name of the detected class.
     * Use from the fragment: viewModel.setDetectedClass(“handsup”)
     */
    fun setDetectedPoseClass(className: String) {
        _detectedClass.postValue(className)
    }

    /**
     * Processes person detection results to create cropped images for each detected person.
     *
     * This function takes the bounding boxes from the person detection model, expands them slightly
     * to ensure the full person is captured, and then crops these regions from the original camera
     * frame (`bitmapBuffer`). It handles image rotation if necessary. The resulting cropped bitmaps,
     * along with their original coordinates (Rect), are then passed to `onPersonCropsReady` for
     * further analysis, such as pose detection.
     *
     * @param results A mutable list of `Detection` objects provided by the person detector.
     *                Each detection contains a bounding box for a detected person.
     */
    fun cropPersonDetectionImage(image: Bitmap, results: MutableList<Detection>?) {
        val croppedPairs = mutableListOf<Pair<Bitmap, Rect>>()
        try {
            val detections = results ?: emptyList()
            for (det in detections) {
                try {
                    val box = det.boundingBox
                    val boxW = (box.right - box.left).coerceAtLeast(1f)
                    val boxH = (box.bottom - box.top).coerceAtLeast(1f)
                    val extraW = boxW * EXPAND_FACTOR * 0.5f
                    val extraH = boxH * EXPAND_FACTOR * 0.5f

                    val left = (box.left - extraW).coerceIn(0f, image.width.toFloat() - 1f).roundToInt()
                    val top = (box.top - extraH).coerceIn(0f, image.height.toFloat() - 1f).roundToInt()
                    val right = (box.right + extraW).coerceIn(left + 1f, image.width.toFloat()).roundToInt()
                    val bottom = (box.bottom + extraH).coerceIn(top + 1f, image.height.toFloat()).roundToInt()

                    val crop = Bitmap.createBitmap(image, left, top, right - left, bottom - top)
                    val rect = Rect(left, top, right, bottom)
                    croppedPairs.add(Pair(crop, rect))
                } catch (e: Exception) {
                    Log.w(TAG, "Error recortando boundingBox: ${e.message}")
                }
            }
        }catch (e: Exception) {
            Log.w(TAG, "Error procesando boundingBox: ${e.message}")
        }
        _personCrops.value = croppedPairs
    }

    /**
     * Function that checks whether the detected class is the same and the accuracy is high.
     */
    fun alertTimerPose(displayName: String?): Boolean {
        val name = displayName ?: "Desconocido"
        val now = System.currentTimeMillis()
        val isTargetPose = name=="handsup" || name == "aiming"
        if (!isTargetPose) {
            _poseElapsedMs.postValue(0.0)
            trackedPoseName = "Desconocido"
            poseStartTimeMs = 0L
            poseAlertSent = false
            return false
        }

        // Si empieza una nueva detección o cambió la clase seguida, inicializar timer y resetear flag
        if (poseStartTimeMs == 0L || !name.equals(trackedPoseName, ignoreCase = true)) {
            trackedPoseName = name
            poseStartTimeMs = now
            _poseElapsedMs.postValue(0.0)
            poseAlertSent = false
            return false
        }

        // Si ya se envió una alerta previamente, respetar cooldown
        if (poseAlertSent) {
            val sinceLast = now - poseLastAlertTime
            if (sinceLast < POSE_ALERT_COOLDOWN_MS) {
                // Durante el cooldown no acumular tiempo visible
                _poseElapsedMs.postValue(0.0)
                return false
            } else {
                // Cooldown terminado: resetear tiempos para requerir nueva ventana completa de detección
                poseAlertSent = false
                poseStartTimeMs = now
                _poseElapsedMs.postValue(0.0)
                return false
            }
        }

        val elapsed = now - poseStartTimeMs
        val seconds = elapsed / 1000.0
        val secondsRounded = (seconds * 1000).roundToInt() / 1000.0
        _poseElapsedMs.postValue(secondsRounded)

        // Cuando cumple los 3s, enviar la alerta una sola vez y marcar cooldown
        if (elapsed >= REQUIRED_POSE_DURATION_MS) {
            poseAlertSent = true
            poseLastAlertTime = now
            return true
        }

        return false
    }


    /*fun detectHandsUp(pose: Pose) {
        val leftShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
        val rightShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
        val leftElbow = pose.getPoseLandmark(PoseLandmark.LEFT_ELBOW)
        val rightElbow = pose.getPoseLandmark(PoseLandmark.RIGHT_ELBOW)
        val leftWrist = pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
        val rightWrist = pose.getPoseLandmark(PoseLandmark.RIGHT_WRIST)

        // Verificar que todos los landmarks estén disponibles Y tengan buena confianza
        if (! areLandmarksValid(leftShoulder, rightShoulder, leftElbow, rightElbow, leftWrist, rightWrist)) {
            resetHandsUpDetection()
            return
        }

        // Calcular ángulos de ambos brazos
        val leftArmAngle = calculateArmAngle(leftShoulder!!, leftElbow!!, leftWrist!!)
        val rightArmAngle = calculateArmAngle(rightShoulder!!, rightElbow!!, rightWrist!!)

        // Verificaciones múltiples para mayor precisión
        val leftArmUp = isArmRaised(leftShoulder, leftElbow, leftWrist, leftArmAngle)
        val rightArmUp = isArmRaised(rightShoulder, rightElbow, rightWrist, rightArmAngle)

        val handsUpDetected = leftArmUp && rightArmUp

        val currentTime = System.currentTimeMillis()

        if (handsUpDetected) {
            if (! lastHandsUpState) {
                handsUpStartTime = currentTime
                lastHandsUpState = true
                Log.d(TAG, "Detección iniciada - Ángulos: L:${leftArmAngle.toInt()}° R:${rightArmAngle.toInt()}°")
            } else {
                val duration = currentTime - handsUpStartTime
                if (duration >= HANDS_UP_THRESHOLD_MS && !_handsUpAlert.value!!) {
                    _handsUpAlert.postValue(true)
                    Log. d(TAG, "¡ALERTA! Manos arriba por ${duration}ms - L:${leftArmAngle. toInt()}° R:${rightArmAngle.toInt()}°")
                }
            }
        } else {
            resetHandsUpDetection()
        }
    }

    private fun areLandmarksValid(vararg landmarks: PoseLandmark? ): Boolean {
        return landmarks. all { landmark ->
            landmark != null && landmark.inFrameLikelihood >= MIN_CONFIDENCE
        }
    }

    private fun isArmRaised(
        shoulder: PoseLandmark,
        elbow: PoseLandmark,
        wrist: PoseLandmark,
        armAngle: Float
    ): Boolean {
        val shoulderY = shoulder.position.y
        val elbowY = elbow.position.y
        val wristY = wrist.position.y

        // 1. Verificar ángulo del brazo (tu función funciona perfecto)
        val angleOk = armAngle in MIN_ARM_ANGLE..MAX_ARM_ANGLE

        // 2. Muñeca debe estar significativamente por encima del hombro
        val wristElevated = wristY < (shoulderY * SHOULDER_ELEVATION_FACTOR)

        // 3. Codo debe estar por encima o al nivel del hombro
        val elbowElevated = elbowY <= shoulderY + (shoulderY * 0.1f)

        return angleOk && wristElevated && elbowElevated
    }

    private fun calculateArmAngle(
        shoulder: PoseLandmark,
        elbow: PoseLandmark,
        wrist: PoseLandmark
    ): Float {
        // Vector del hombro al codo
        val shoulderToElbowX = elbow.position.x - shoulder. position.x
        val shoulderToElbowY = elbow.position.y - shoulder.position.y

        // Vector del codo a la muñeca
        val elbowToWristX = wrist.position.x - elbow. position.x
        val elbowToWristY = wrist.position.y - elbow. position.y

        // Producto escalar
        val dotProduct = shoulderToElbowX * elbowToWristX + shoulderToElbowY * elbowToWristY

        // Magnitudes
        val mag1 = kotlin.math. sqrt((shoulderToElbowX * shoulderToElbowX + shoulderToElbowY * shoulderToElbowY).toDouble())
        val mag2 = kotlin.math. sqrt((elbowToWristX * elbowToWristX + elbowToWristY * elbowToWristY).toDouble())

        // Verificar división por cero
        if (mag1 == 0.0 || mag2 == 0.0) return 0f

        // Ángulo en radianes y conversión a grados
        val angleRad = kotlin. math.acos((dotProduct / (mag1 * mag2)). coerceIn(-1.0, 1.0))
        return Math.toDegrees(angleRad).toFloat()
    }*/

    private fun resetHandsUpDetection() {
        if (lastHandsUpState) {
            lastHandsUpState = false
            handsUpStartTime = 0
        }
    }

    /**
     * Reinicia manualmente la alerta de manos arriba.
     * Útil para cuando se quiere limpiar la alerta después de procesarla.
     */
    fun clearHandsUpAlert() {
        _handsUpAlert.postValue(false)
        resetHandsUpDetection()
    }

    // ==================== Alert Timer Management ====================

    /**
     * Verifica si se puede enviar una alerta basándose en el tiempo transcurrido
     * desde la última alerta enviada
     */
    fun canSendAlertNow(): Boolean {
        val currentTime = System.currentTimeMillis()
        return currentTime - lastAlertTimestamp >= alertCooldownMs
    }

    /**
     * Registra el envío de una alerta y actualiza el estado
     */
    fun markAlertSent() {
        lastAlertTimestamp = System.currentTimeMillis()
        _canSendAlert.postValue(false)
        
        // Programar la reactivación del envío de alertas después del cooldown
        viewModelScope.launch {
            kotlinx.coroutines.delay(alertCooldownMs)
            _canSendAlert.postValue(true)
        }
    }

    /**
     * Obtiene el tiempo restante para el próximo envío de alerta en segundos
     */
    fun getRemainingCooldownSeconds(): Long {
        val currentTime = System.currentTimeMillis()
        val elapsed = currentTime - lastAlertTimestamp
        val remaining = alertCooldownMs - elapsed
        return if (remaining > 0) remaining / 1000 else 0
    }
}

data class StreamingCredentials(
    val channelId: String?,
    val ingestUrl: String?
)

sealed class StreamingEvent {
    data class Started(val channelId: String?, val ingestUrl: String?) : StreamingEvent()
    object Stopped : StreamingEvent()
}