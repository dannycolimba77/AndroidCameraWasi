package com.wasiprotect.camerawasi.detection.audio

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class AudioClassifierHelper(
    private val context: Context,
    private val listener: ClassifierListener
) {

    interface ClassifierListener {
        fun onResult(score: Float)
        fun onError(error: String)
    }

    private var interpreter: Interpreter? = null

    init {
        try {
            // Cargamos el modelo "cosido" que generamos en Colab
            interpreter = Interpreter(loadModelFile("audio_classifier_v6.tflite"))
            Log.d("AudioHelper", "Modelo cargado con éxito")
        } catch (e: Exception) {
            listener.onError("Error al cargar el modelo: ${e.message}")
        }
    }

    // Procesa el buffer de 15,600 muestras
    fun classify(audioData: FloatArray) {
        if (interpreter == null) return

        // 1. Optimización de batería: Voice Activity Detection (VAD) vía RMS
        var sumSquares = 0.0
        for (sample in audioData) {
            sumSquares += (sample * sample)
        }
        val rms = Math.sqrt(sumSquares / audioData.size)
        
        // Umbral de ruido bajo. Si es menor, la habitación está muy silenciosa.
        // Ahorramos batería saltando la inferencia de TFLite.
        if (rms < 0.01) {
            listener.onResult(0.0f) // Silencio, score 0
            return
        }

        // La entrada debe ser [1, 15600]
        val input = arrayOf(audioData)
        // La salida es [1, 1] (probabilidad entre 0 y 1)
        val output = Array(1) { FloatArray(1) }

        try {
            interpreter?.run(input, output)
            val score = output[0][0]
            listener.onResult(score)
        } catch (e: Exception) {
            Log.e("AudioHelper", "Error en la inferencia", e)
        }
    }

    private fun loadModelFile(modelPath: String): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd(modelPath)
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, fileDescriptor.startOffset, fileDescriptor.declaredLength)
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }
}
