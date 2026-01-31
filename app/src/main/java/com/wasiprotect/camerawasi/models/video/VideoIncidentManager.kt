package com.wasiprotect.camerawasi.models.video

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.core.content.PermissionChecker
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.wasiprotect.camerawasi.services.BackblazeService
import java.io.File

/**
 * Gestor de grabación de videos para incidentes.
 * 
 * Esta clase maneja la captura de video continua en modo buffer circular,
 * permitiendo capturar los momentos antes y después de un incidente.
 * 
 * Funcionalidades principales:
 * - Grabación en bucle de segmentos cortos (buffer circular)
 * - Captura automática de pre-incidente (15s antes) y post-incidente (15s después)
 * - Compresión de video con Media3 Transformer (HEVC, 720p)
 * - Almacenamiento en galería del dispositivo
 * - Integración con Backblaze para subida de videos
 * 
 * @param context contexto de la aplicación
 * @param backblazeService servicio para subir videos a Backblaze B2
 */
class VideoIncidentManager(
    private val context: Context,
    private val backblazeService: BackblazeService
) {
    companion object {
        private const val TAG = "VideoIncidentManager"
        private const val PRE_INCIDENT_DURATION = 15_000L  // 15s
        private const val POST_INCIDENT_DURATION = 20_000L // 15s
    }

    /** Instancia de VideoCapture de CameraX */
    private var videoCapture: VideoCapture<Recorder>? = null
    /** Grabación activa actual */
    private var activeRecording: Recording? = null
    /** Archivo temporal de la grabación actual */
    private var recordingFile: File? = null

    /** Callback invocado cuando un segmento de video se completa */
    var onSegmentCompleted: ((File) -> Unit)? = null
    /** Callback invocado cuando la grabación se detiene */
    var onRecordingStopped: ((File) -> Unit)? = null

    /** Indica si la grabación en bucle está activa (buffer circular) */
    private var isLoopRecordingActive: Boolean = false
    /** Duración de cada segmento en el bucle */
    private var loopSegmentMillis: Long = PRE_INCIDENT_DURATION

    /** Flag para indicar si el siguiente segmento debe persistir */
    @Volatile
    private var shouldPersistNextSegment: Boolean = false

    /** Referencia al último archivo temporal grabado */
    private var lastTempFile: File? = null
    /** Duración del segmento actual */
    private var currentSegmentDuration: Long = PRE_INCIDENT_DURATION
    /** Handler para manejar timeouts de grabación */
    private var recordingTimeoutHandler: Handler? = null
    /** Runnable para ejecutar el timeout de grabación */
    private var recordingTimeoutRunnable: Runnable? = null

    fun setPostIncidentDuration() {
        currentSegmentDuration = POST_INCIDENT_DURATION
    }

    /**
     * Configura e inicializa VideoCapture con calidad SD.
     * 
     * Crea un Recorder y lo asocia con VideoCapture para ser usado
     * con el ciclo de vida de CameraX.
     * 
     * @return VideoCapture configurado, o la instancia existente si ya está configurado
     */
    fun setupVideoCapture(): VideoCapture<Recorder>? {
        if (videoCapture != null) {
            return videoCapture
        }

        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(Quality.SD)
            )
            .build()

        videoCapture = VideoCapture.withOutput(recorder)
        Log.d(TAG, "VideoCapture configured for lifecycle")
        return videoCapture
    }

    /**
     * Inicia un segmento de grabación único.
     * 
     * La duración del segmento está determinada por currentSegmentDuration.
     * El segmento se detiene automáticamente al alcanzar el tiempo límite.
     * Verifica permisos y crea un archivo temporal para la grabación.
     */
    @SuppressLint("MissingPermission")
    fun startSingleRecording() {
        val videoCapture = videoCapture ?: run {
            Log.e(TAG, "VideoCapture not configured")
            return
        }

        if (activeRecording != null) {
            Log.w(TAG, "Recording already active")
            return
        }

        // Verificar permisos
        if (!hasRequiredPermissions()) {
            Log.e(TAG, "Missing permissions for recording")
            return
        }

        // Crear archivo temporal
        recordingFile = createTempVideoFile()
        val outputOptions = FileOutputOptions.Builder(recordingFile!!).build()

        Log.d(TAG, "Starting recording for ${currentSegmentDuration}ms")

        // Iniciar grabación
        activeRecording = videoCapture.output
            .prepareRecording(context, outputOptions)
            .apply {
                // Agregar audio si hay permisos
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PermissionChecker.PERMISSION_GRANTED
                ) {
                    withAudioEnabled()
                }
            }
            .start(ContextCompat.getMainExecutor(context)) { recordEvent ->
                handleRecordingEvent(recordEvent)
            }

        // Auto-detener después de 10 segundos
        recordingTimeoutHandler = Handler(Looper.getMainLooper())
        recordingTimeoutRunnable = Runnable {
            stopRecording()
        }
        recordingTimeoutHandler?.postDelayed(recordingTimeoutRunnable!!, currentSegmentDuration)
    }


    /**
     * Extiende la grabación actual por el periodo post-incidente.
     * 
     * Cancela el timeout actual y programa un nuevo stop después de
     * POST_INCIDENT_DURATION adicionales. No detiene la grabación actual.
     * Esto permite capturar lo que sucede después del incidente.
     */
    private fun extendRecordingForPostIncident() {
        // Cancelar el timeout actual
        recordingTimeoutHandler?.removeCallbacks(recordingTimeoutRunnable!!)

        Log.d(TAG, "Extending recording for additional ${POST_INCIDENT_DURATION}ms")

        // Programar nuevo stop después de 15s desde ahora
        recordingTimeoutHandler?.postDelayed({
            stopRecording()
        }, POST_INCIDENT_DURATION)
    }

    /**
     * Inicia la grabación continua en modo buffer circular.
     * 
     * En este modo, se graban segmentos continuos que se descartan automáticamente
     * a menos que se marque un incidente con markNextSegmentForPersist().
     * Cada segmento tiene una duración de PRE_INCIDENT_DURATION.
     * 
     * Este modo permite tener siempre disponibles los últimos N segundos de video
     * antes de un incidente.
     */
    fun startLoopRecording() {
        if (isLoopRecordingActive) return

        isLoopRecordingActive = true
        shouldPersistNextSegment = false
        loopSegmentMillis = PRE_INCIDENT_DURATION
        startSingleRecording()
    }

    /**
     * Marca que el segmento actual debe persistirse al finalizar.
     * 
     * Si hay una grabación activa en modo bucle:
     * - Extiende la grabación actual por POST_INCIDENT_DURATION adicionales
     * - Desactiva el modo bucle
     * - El video resultante incluirá los momentos antes y después del incidente
     * 
     * Si no hay grabación activa, marca el siguiente segmento para ser guardado.
     */
    fun markNextSegmentForPersist() {
        if (activeRecording != null && isLoopRecordingActive) {
            // Hay grabación en curso: extenderla
            shouldPersistNextSegment = true
            isLoopRecordingActive = false // ya no es bucle, es grabación final

            extendRecordingForPostIncident()
            Log.d(TAG, "Incident activated: extending current recording")
        } else {
            // No hay grabación activa: marcar para el siguiente segmento
            shouldPersistNextSegment = true
            Log.d(TAG, "Marked for persist (no active recording)")
        }
    }

    /**
     * Detiene la grabación del segmento actual.
     */
    private fun stopRecording() {
        val recording = activeRecording ?: return
        recording.stop()
        activeRecording = null
        Log.d(TAG, "Recording stopped")
    }

    /**
     * Maneja los eventos del ciclo de vida de la grabación.
     * 
     * Procesa eventos Start y Finalize:
     * - Start: Registra el inicio de la grabación
     * - Finalize: Procesa el archivo grabado según el modo:
     *   - Si shouldPersistNextSegment: comprime y notifica
     *   - Si isLoopRecordingActive: descarta el segmento y comienza uno nuevo
     *   - Modo normal: notifica el archivo
     * 
     * @param event evento de grabación de CameraX
     */
    private fun handleRecordingEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Start -> {
                Log.d(TAG, "Recording started")
            }

            is VideoRecordEvent.Finalize -> {
                val file = recordingFile

                if (event.hasError() || file == null || !file.exists()) {
                    Log.e(TAG, "Recording error: ${event.error}")
                    file?.delete()
                    recordingFile = null
                    activeRecording = null
                    return
                }

                Log.d(TAG, "Recording finalized: ${file.absolutePath}, size: ${String.format("%.2f", file.length() / (1024.0 * 1024.0))} MB")

                lastTempFile = file

                if (shouldPersistNextSegment) {
                    shouldPersistNextSegment = false

                    Log.d(TAG, "Starting compression before saving...")

                    // Comprimir ANTES de invocar callback
                    compressVideoWithMedia3(file) { compressed ->
                        val finalFile = if (compressed != null && compressed.exists()) {
                            Log.d(TAG, "Using compressed video")
                            file.delete() // borrar original
                            compressed
                        } else {
                            Log.d(TAG, "Compression failed, using original")
                            file
                        }

                        // Ahora sí, notificar con el archivo correcto
                        onRecordingStopped?.invoke(finalFile)
                    }
                } else if (isLoopRecordingActive) {
                    // Segmento descartable del bucle
                    try {
                        if (file.exists()) {
                            file.delete()
                            Log.d(TAG, "Segment discarded")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error deleting temporary segment", e)
                    }

                    recordingFile = null
                    activeRecording = null

                    Handler(Looper.getMainLooper()).postDelayed({
                        if (isLoopRecordingActive) {
                            startSingleRecording()
                        }
                    }, 300L)
                } else {
                    // Modo normal: guardar
                    onRecordingStopped?.invoke(file)
                }

                activeRecording = null
            }
        }
    }

    /**
     * Guarda el video en la galería del dispositivo.
     * 
     * Utiliza MediaStore para almacenar el video en la carpeta Movies/CameraWasi.
     * Compatible con Android Q+ (scoped storage) y versiones anteriores.
     * 
     * @param videoFile archivo de video a guardar, por defecto usa recordingFile
     * @return true si el guardado fue exitoso, false en caso contrario
     */
    fun saveVideoToGallery(videoFile: File? = recordingFile): Boolean {
        val file = videoFile ?: run {
            Log.e(TAG, "No file to save")
            return false
        }

        if (!file.exists() || file.length() == 0L) {
            Log.e(TAG, "Invalid file: ${file.absolutePath}, size=${file.length()}")
            return false
        }

        return try {
            val name = "CWASI_${System.currentTimeMillis()}.mp4"
            Log.d(TAG, "Saving to gallery: $name")

            val contentValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.DATE_ADDED, System.currentTimeMillis() / 1000)
                put(MediaStore.Video.Media.DATE_TAKEN, System.currentTimeMillis())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CameraWasi")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }

            val uri = context.contentResolver.insert(collection, contentValues)
            if (uri == null) {
                Log.e(TAG, "Could not create URI in MediaStore")
                return false
            }

            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                file.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val updateValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, updateValues, null, null)
            } else {
                @Suppress("DEPRECATION")
                context.sendBroadcast(
                    android.content.Intent(
                        android.content.Intent.ACTION_MEDIA_SCANNER_SCAN_FILE,
                        uri
                    )
                )
            }

            Log.d(TAG, "Video saved to gallery: $uri")
            true

        } catch (e: Exception) {
                        Log.e(TAG, "Error saving video to gallery: ${file.absolutePath}", e)
            false
        } finally {
            // si quieres que desaparezca el temporal:
            // file.delete()
            // recordingFile = null
        }
    }


    /**
     * Comprime un video usando Media3 Transformer.
     * 
     * Configuración de compresión:
     * - Códec de video: HEVC (H.265) para mejor compresión
     * - Resolución máxima: 720p
     * - Códec de audio: AAC
     * 
     * El proceso es asíncrono y el resultado se entrega mediante callback.
     * 
     * @param inputFile archivo de video original a comprimir
     * @param callback función que recibe el archivo comprimido o null si falla
     */
    @OptIn(UnstableApi::class)
    private fun compressVideoWithMedia3(inputFile: File, callback: (File?) -> Unit) {
        val outputFile = File(context.externalCacheDir, "compressed_${System.currentTimeMillis()}.mp4")

        try {
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H265) // HEVC
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .build()

            val editedMediaItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(inputFile)))
                .setEffects(
                    Effects(
                        /* audioProcessors */ emptyList(),
                        /* videoEffects */ listOf(
                            // Forzar encoding con parámetros específicos
                            Presentation.createForHeight(720) // máximo 720p
                        )
                    )
                )
                .build()

            transformer.start(editedMediaItem, outputFile.absolutePath)

            // Listener para monitorear progreso y finalización
            transformer.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    Log.d(TAG, "Compression completed, size: ${String.format("%.2f", outputFile.length() / (1024.0 * 1024.0))} MB")
                    callback(outputFile)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    Log.e(TAG, "Compression error", exportException)
                    outputFile.delete()
                    callback(null)
                }
            })

        } catch (e: Exception) {
            Log.e(TAG, "Error starting Transformer", e)
            outputFile.delete()
            callback(null)
        }
    }
    

    /**
     * Crea un archivo temporal para almacenar la grabación de video.
     * 
     * @return File objeto en el directorio de caché externo
     */
    private fun createTempVideoFile(): File {
        val fileName = "temp_video_${System.currentTimeMillis()}.mp4"
        return File(context.externalCacheDir, fileName)
    }

    /**
     * Verifica si la aplicación tiene los permisos necesarios para grabar.
     * 
     * @return true si tiene permiso de cámara
     */
    private fun hasRequiredPermissions(): Boolean {
        val cameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PermissionChecker.PERMISSION_GRANTED

        return cameraPermission
    }

    /**
     * Limpia todos los recursos y detiene grabaciones activas.
     * 
     * Debe llamarse cuando el gestor ya no se necesita para liberar recursos.
     * Cancela timeouts pendientes y elimina archivos temporales.
     */
    fun cleanup() {
        stopRecording()
                recordingTimeoutRunnable?.let { recordingTimeoutHandler?.removeCallbacks(it) }
        recordingTimeoutHandler = null
        recordingTimeoutRunnable = null
        recordingFile?.delete()
        recordingFile = null
    }
}