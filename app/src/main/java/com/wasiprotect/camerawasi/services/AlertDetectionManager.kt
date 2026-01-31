package com.wasiprotect.camerawasi.services

import com.wasiprotect.camerawasi.detection.`object`.BoundingBox
import com.wasiprotect.camerawasi.models.AlertConfig
import org.tensorflow.lite.task.vision.detector.Detection

/**
 * Manages detection accumulation and triggers alerts when thresholds are met
 */
class AlertDetectionManager(
    private val config: AlertConfig,
    private val onAlertTriggered: (DetectionResult) -> Unit
) {
    // Track consecutive detection frames
    private var consecutiveDetectionFrames = 0

    // Track highest confidence in current sequence
    private var maxConfidence = 0f

    // Track when sequence started
    private var detectionStartTime: Long = 0

    // Track last alert time for cooldown
    private var lastAlertTime: Long = 0

    // Flag to track if currently in detection sequence
    private var isDetecting = false

    /**
     * Process detection results from a single frame
     * @param results List of detections from TensorFlow Lite
     */
    fun processDetections(results: List<Detection>?) {
        val now = System.currentTimeMillis()

        // Check if the target object was detected with sufficient confidence
        val targetDetected = results?.any { detection ->
            detection.categories.any { category ->
                category.label == config.detectedObject &&
                category.score >= config.minConfidence
            }
        } ?: false

        // Get highest confidence for this frame
        val frameConfidence = results?.flatMap { it.categories }
            ?.filter { it.label == config.detectedObject }
            ?.maxOfOrNull { it.score } ?: 0f

        processDetectionLogic(targetDetected, frameConfidence, now)
    }

    /**
     * Process detection results from YOLO/custom models (BoundingBox format)
     * @param results List of bounding boxes from YOLO detector
     */
    fun processYoloDetections(results: List<BoundingBox>?) {
        val now = System.currentTimeMillis()

        // Check if the target object was detected with sufficient confidence
        val targetDetected = results?.any { box ->
            box.clsName.equals(config.detectedObject, ignoreCase = true) &&
            box.cnf >= config.minConfidence
        } ?: false

        // Get highest confidence for this frame
        val frameConfidence = results
            ?.filter { it.clsName.equals(config.detectedObject, ignoreCase = true) }
            ?.maxOfOrNull { it.cnf } ?: 0f

        processDetectionLogic(targetDetected, frameConfidence, now)
    }

    fun processPoseDetection(detectedClass: String, confidence: Float, duration: Double, config: AlertConfig) {
        val detectionDurationSec = duration.coerceAtLeast(0.0)
        val estimatedFps = 4
        val framesFromDuration = (detectionDurationSec * estimatedFps).toInt().coerceAtLeast(1)
        val result = DetectionResult(
            detectedObject = detectedClass,
            confidence = confidence,
            framesDetected = framesFromDuration,
            detectionDuration = duration,
            config = config
        )
        onAlertTriggered(result)
    }

    /**
     * Common logic for processing detections (used by both overloads)
     */
    private fun processDetectionLogic(targetDetected: Boolean, frameConfidence: Float, now: Long) {
        if (targetDetected) {
            // Object detected in this frame
            if (!isDetecting) {
                // Start new detection sequence
                isDetecting = true
                detectionStartTime = now
                consecutiveDetectionFrames = 1
                maxConfidence = frameConfidence
            } else {
                // Continue existing detection sequence
                consecutiveDetectionFrames++
                maxConfidence = maxOf(maxConfidence, frameConfidence)
            }

            // Check if threshold is met and cooldown period has passed
            if (consecutiveDetectionFrames >= config.framesThreshold) {
                val timeSinceLastAlert = now - lastAlertTime

                if (timeSinceLastAlert >= config.cooldownPeriodMs) {
                    // Trigger alert
                    val detectionDuration = (now - detectionStartTime) / 1000.0 // in seconds

                    val result = DetectionResult(
                        detectedObject = config.detectedObject,
                        confidence = maxConfidence,
                        framesDetected = consecutiveDetectionFrames,
                        detectionDuration = detectionDuration,
                        config = config
                    )

                    onAlertTriggered(result)
                    lastAlertTime = now

                    // Reset counters but keep detecting
                    resetSequence()
                }
            }
        } else {
            // Object not detected in this frame
            if (isDetecting) {
                // End detection sequence
                resetSequence()
            }
        }
    }

    /**
     * Reset the detection sequence
     */
    private fun resetSequence() {
        consecutiveDetectionFrames = 0
        maxConfidence = 0f
        isDetecting = false
        detectionStartTime = 0
    }

    /**
     * Get current detection status
     */
    fun getDetectionStatus(): DetectionStatus {
        return DetectionStatus(
            isDetecting = isDetecting,
            consecutiveFrames = consecutiveDetectionFrames,
            maxConfidence = maxConfidence,
            progress = (consecutiveDetectionFrames.toFloat() / config.framesThreshold).coerceIn(0f, 1f)
        )
    }

    /**
     * Reset all counters and state
     */
    fun reset() {
        resetSequence()
        lastAlertTime = 0
    }
}

/**
 * Result of a detection that triggered an alert
 */
data class DetectionResult(
    val detectedObject: String,
    val confidence: Float,
    val framesDetected: Int,
    val detectionDuration: Double,
    val config: AlertConfig
)

/**
 * Current status of detection
 */
data class DetectionStatus(
    val isDetecting: Boolean,
    val consecutiveFrames: Int,
    val maxConfidence: Float,
    val progress: Float // 0.0 to 1.0
)
