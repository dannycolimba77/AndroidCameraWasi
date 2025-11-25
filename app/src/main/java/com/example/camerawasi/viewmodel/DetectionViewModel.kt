package com.example.camerawasi.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amplifyframework.core.Amplify
import com.example.camerawasi.models.video.VideoIncidentManager
import com.example.camerawasi.services.BackblazeService
import android.graphics.Rect
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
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

    private var handsUpStartTime: Long = 0
    private var lastHandsUpState = false
    private val HANDS_UP_THRESHOLD_MS = 3000L // 3 segundos
    private val MIN_ARM_ANGLE = 75f // Ángulo mínimo para considerar brazos levantados
    private val MAX_ARM_ANGLE = 160f // Ángulo máximo para evitar falsos positivos

    // ==================== Initialization ====================

    /**
     * Initializes Backblaze B2 service for file uploads.
     * Must be called before attempting any uploads to Backblaze.
     */
    fun initServiceB2() {
        viewModelScope.launch {
            backblazeService.initialize()
        }
    }

    /**
     * Obtains a new upload URL from Backblaze B2.
     * Required before uploading files to refresh the upload endpoint.
     */
    fun getNewUrlUpload() {
        viewModelScope.launch {
            backblazeService.getUploadUrl()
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

    fun detectHandsUp(pose: Pose) {
        val leftShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
        val rightShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
        val leftElbow = pose.getPoseLandmark(PoseLandmark.LEFT_ELBOW)
        val rightElbow = pose.getPoseLandmark(PoseLandmark.RIGHT_ELBOW)
        val leftWrist = pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
        val rightWrist = pose.getPoseLandmark(PoseLandmark.RIGHT_WRIST)

        // Verificar que todos los landmarks necesarios estén disponibles
        if (leftShoulder == null || rightShoulder == null || leftElbow == null ||
            rightElbow == null || leftWrist == null || rightWrist == null) {
            resetHandsUpDetection()
            return
        }

        // Calcular ángulos de ambos brazos
        val leftArmAngle = calculateArmAngle(leftShoulder, leftElbow, leftWrist)
        val rightArmAngle = calculateArmAngle(rightShoulder, rightElbow, rightWrist)

        // Verificar si ambos brazos están levantados
        val handsUpDetected = leftArmAngle in MIN_ARM_ANGLE..MAX_ARM_ANGLE &&
                rightArmAngle in MIN_ARM_ANGLE..MAX_ARM_ANGLE &&
                leftWrist.position.y < leftShoulder.position.y &&
                rightWrist.position.y < rightShoulder.position.y

        val currentTime = System.currentTimeMillis()

        if (handsUpDetected) {
            if (!lastHandsUpState) {
                // Inicio de nueva detección
                handsUpStartTime = currentTime
                lastHandsUpState = true
            } else {
                // Verificar duración
                val duration = currentTime - handsUpStartTime
                if (duration >= HANDS_UP_THRESHOLD_MS && !_handsUpAlert.value!!) {
                    _handsUpAlert.postValue(true)
                    Log.d(TAG, "¡ALERTA! Manos arriba detectadas por ${duration}ms")
                }
            }
        } else {
            resetHandsUpDetection()
        }
    }

    private fun calculateArmAngle(
        shoulder: PoseLandmark,
        elbow: PoseLandmark,
        wrist: PoseLandmark
    ): Float {
        // Vector del hombro al codo
        val shoulderToElbow = FloatArray(2)
        shoulderToElbow[0] = elbow.position.x - shoulder.position.x
        shoulderToElbow[1] = elbow.position.y - shoulder.position.y

        // Vector del codo a la muñeca
        val elbowToWrist = FloatArray(2)
        elbowToWrist[0] = wrist.position.x - elbow.position.x
        elbowToWrist[1] = wrist.position.y - elbow.position.y

        // Producto escalar
        val dotProduct = shoulderToElbow[0] * elbowToWrist[0] + shoulderToElbow[1] * elbowToWrist[1]

        // Magnitudes
        val mag1 = kotlin.math.sqrt((shoulderToElbow[0] * shoulderToElbow[0] + shoulderToElbow[1] * shoulderToElbow[1]).toDouble())
        val mag2 = kotlin.math.sqrt((elbowToWrist[0] * elbowToWrist[0] + elbowToWrist[1] * elbowToWrist[1]).toDouble())

        // Ángulo en radianes y conversión a grados usando Math.toDegrees()
        val angleRad = kotlin.math.acos((dotProduct / (mag1 * mag2)).coerceIn(-1.0, 1.0))
        return Math.toDegrees(angleRad).toFloat()
    }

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
}