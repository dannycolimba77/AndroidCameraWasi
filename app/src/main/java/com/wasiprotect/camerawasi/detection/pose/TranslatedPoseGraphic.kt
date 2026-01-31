package com.wasiprotect.camerawasi.detection.pose

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark

class TranslatedPoseGraphic(
    private val overlay: GraphicOverlay,
    private val pose: Pose,
    private val offsetX: Float,
    private val offsetY: Float,
    private val imageWidth: Int,
    private val imageHeight: Int
) : GraphicOverlay.Graphic(overlay) {

    private val pointPaint = Paint().apply {
        color = Color.GREEN
        style = Paint.Style.FILL
        strokeWidth = 8f
    }

    private val linePaint = Paint().apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    // Factor basado en la relación entre el overlay y el tamaño promedio de imagen
    private val horizontalCorrectionFactor = overlay.width * 0.074f // ≈ 80/1080

    override fun draw(canvas: Canvas?) {
        canvas ?: return

        val landmarks = pose.allPoseLandmarks
        if (landmarks.isEmpty()) return

        // Dibuja conexiones entre landmarks clave
        drawConnection(canvas, PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER)
        drawConnection(canvas, PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP)
        drawConnection(canvas, PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW)
        drawConnection(canvas, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST)
        drawConnection(canvas, PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW)
        drawConnection(canvas, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST)
        drawConnection(canvas, PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP)
        drawConnection(canvas, PoseLandmark. RIGHT_SHOULDER, PoseLandmark.RIGHT_HIP)
        drawConnection(canvas, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE)
        drawConnection(canvas, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
        drawConnection(canvas, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE)
        drawConnection(canvas, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)

        // Dibuja puntos de cada landmark con corrección horizontal
        for (landmark in landmarks) {
            val adjustedX = landmark.position.x + offsetX + horizontalCorrectionFactor
            val adjustedY = landmark.position.y + offsetY
            val x = translateX(adjustedX)
            val y = translateY(adjustedY)
            canvas.drawCircle(x, y, 8f, pointPaint)
        }
    }

    private fun drawConnection(canvas: Canvas, startType: Int, endType: Int) {
        val start = pose.getPoseLandmark(startType) ?: return
        val end = pose.getPoseLandmark(endType) ?: return

        val startX = translateX(start.position.x + offsetX + horizontalCorrectionFactor)
        val startY = translateY(start.position.y + offsetY)
        val endX = translateX(end.position.x + offsetX + horizontalCorrectionFactor)
        val endY = translateY(end.position.y + offsetY)

        canvas.drawLine(startX, startY, endX, endY, linePaint)
    }
    companion object {
        private const val TAG = "PoseGraphic"
    }

    init {
        /*Log.d(TAG, "Overlay: ${overlay.width}x${overlay.height}")
        Log.d(TAG, "Image: ${imageWidth}x${imageHeight}")
        Log.d(TAG, "Offset: $offsetX, $offsetY")*/
    }
}