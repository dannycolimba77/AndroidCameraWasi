package com.wasiprotect.camerawasi.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.wasiprotect.camerawasi.detection.audio.AudioClassifierHelper
import com.wasiprotect.camerawasi.detection.audio.CentralAudioManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ScreamDetectionService : Service() {

    private val TAG = "ScreamDetectionService"
    private val serviceScope = CoroutineScope(Dispatchers.Default + Job())
    
    private lateinit var centralAudioManager: CentralAudioManager
    private var audioClassifierHelper: AudioClassifierHelper? = null

    companion object {
        private const val CHANNEL_ID = "ScreamDetectionChannel"
        private const val NOTIFICATION_ID = 1001

        private val _detectionScore = MutableStateFlow(0f)
        val detectionScore: StateFlow<Float> = _detectionScore
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate: Inicializando Foreground Service de Detección")
        createNotificationChannel()

        centralAudioManager = CentralAudioManager(this)
        
        audioClassifierHelper = AudioClassifierHelper(this, object : AudioClassifierHelper.ClassifierListener {
            override fun onResult(score: Float) {
                _detectionScore.value = score
            }

            override fun onError(error: String) {
                Log.e(TAG, "AudioClassifierHelper Error: $error")
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = createNotification()
        startForeground(NOTIFICATION_ID, notification)

        startDetection()

        return START_STICKY
    }

    private fun startDetection() {
        centralAudioManager.startRecording(serviceScope)

        serviceScope.launch {
            centralAudioManager.audioBufferFlow.collect { buffer ->
                // La inferencia se ejecutará en Default dispatchers gracias a serviceScope
                audioClassifierHelper?.classify(buffer)
            }
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy: Deteniendo servicio de detección")
        centralAudioManager.stopRecording()
        audioClassifierHelper?.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Scream Detection Service"
            val descriptionText = "Monitoreo continuo de gritos activo"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("WasiProtect Seguridad")
            .setContentText("Detección de gritos en segundo plano activa")
            .setSmallIcon(android.R.drawable.ic_dialog_alert) // Cambiar por el ícono de la app
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
