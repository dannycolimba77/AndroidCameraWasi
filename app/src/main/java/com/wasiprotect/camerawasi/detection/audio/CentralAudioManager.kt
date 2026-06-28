package com.wasiprotect.camerawasi.detection.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CentralAudioManager(private val context: Context) {

    private val TAG = "CentralAudioManager"
    private var audioRecord: AudioRecord? = null
    private var isRecording = false

    private val MODEL_INPUT_SIZE = 15600

    private val _audioBufferFlow = MutableSharedFlow<FloatArray>(
        extraBufferCapacity = 5,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val audioBufferFlow: SharedFlow<FloatArray> = _audioBufferFlow.asSharedFlow()

    fun startRecording(coroutineScope: CoroutineScope) {
        if (isRecording) {
            Log.d(TAG, "Audio is already recording.")
            return
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "RECORD_AUDIO permission not granted.")
            return
        }

        try {
            val minBufferSize = AudioRecord.getMinBufferSize(
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            )
            
            // Usamos VOICE_RECOGNITION para mejor concurrencia en Android 10+
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT,
                minBufferSize.coerceAtLeast(MODEL_INPUT_SIZE * 4)
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize.")
                return
            }

            audioRecord?.startRecording()
            isRecording = true
            Log.d(TAG, "Recording started.")

            coroutineScope.launch(Dispatchers.IO) {
                val audioBuffer = FloatArray(MODEL_INPUT_SIZE)
                while (isActive && isRecording) {
                    val readCount = audioRecord?.read(audioBuffer, 0, MODEL_INPUT_SIZE, AudioRecord.READ_BLOCKING) ?: 0
                    if (readCount == MODEL_INPUT_SIZE && isRecording) {
                        // Emitir una copia del buffer para múltiples consumidores
                        _audioBufferFlow.tryEmit(audioBuffer.clone())
                    } else if (readCount < 0) {
                        Log.e(TAG, "Error reading audio buffer. Code: $readCount")
                    }
                }
                Log.d(TAG, "Audio reading loop finished.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error starting audio", e)
        }
    }

    fun stopRecording() {
        isRecording = false
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping audio record", e)
        }
        audioRecord = null
        Log.d(TAG, "Recording stopped.")
    }
}
