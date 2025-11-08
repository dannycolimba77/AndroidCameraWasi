package com.example.camerawasi.views

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaPlayer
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
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.example.camerawasi.databinding.FragmentDetectionBinding
import com.example.camerawasi.detection.BoundingBox
import com.example.camerawasi.detection.GunDetectorHelper
import com.example.camerawasi.detection.PersonDetectorHelper
import com.example.camerawasi.viewmodel.DetectionViewModel
import org.tensorflow.lite.task.vision.detector.Detection
import java.io.File
import java.util.LinkedList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import androidx.core.graphics.createBitmap

class DetectionFragment : Fragment(), PersonDetectorHelper.DetectorListener, GunDetectorHelper.DetectorListener {

    private val TAG = "DetectionFragment"

    //binding
    private var _detectionBinding: FragmentDetectionBinding? = null
    private val detectionBinding get() = _detectionBinding!!
    private lateinit var bitmapBuffer: Bitmap

    private var preview: Preview? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null

    /** Blocking camera operations are performed using this executor */
    private lateinit var cameraExecutor: ExecutorService

    private lateinit var personDetectorHelper: PersonDetectorHelper
    private var gunDetectorHelper: GunDetectorHelper? = null

    private val viewModel: DetectionViewModel by viewModels()
    private var mediaRecorder: MediaRecorder? = null
    private var recordedFilePath: String? = null
    private val recordHandler = Handler(Looper.getMainLooper())
    //private var mediaPlayer: MediaPlayer? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _detectionBinding = FragmentDetectionBinding.inflate(inflater, container, false)
        return detectionBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        personDetectorHelper = PersonDetectorHelper(
            context = requireContext(),
            objectDetectorListener = this
        )

        gunDetectorHelper = GunDetectorHelper(
            context = requireContext(),
            modelPath = "yolov11n.tflite",
            labelPath = "obj_labels.txt",
            detectorListener = this
        )

        cameraExecutor = Executors.newSingleThreadExecutor()
        // Wait for the views to be properly laid out
        detectionBinding.previewView.post {
            // Set up the camera and its use cases
            setUpCamera()
        }
        setUpListeners()
    }

    private fun setUpListeners() {
        detectionBinding.apply {
            captureButton.setOnClickListener {
                // Calls the function to init a new audio recording over to 10 seconds
                // Check for audio recording permission
                if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    Toast.makeText(requireContext(), "Audio permission required", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if(!viewModel.isRecording){
                    startRecording()
                }
            }
        }
    }


    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // API 31+: usar el Builder recomendado
            MediaRecorder(requireContext())
        } else {
            // Versiones antiguas: seguir usando el constructor (suprimir advertencia)
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    private fun startRecording() {
        try {
            val outputDir = requireContext().externalCacheDir
            val file = File.createTempFile("rec_", ".m4a", outputDir)
            recordedFilePath = file.absolutePath

            mediaRecorder = createMediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4) // MPEG_4
                setOutputFile(recordedFilePath)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC) // AAC
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                prepare()
                start()
            }
            timer.start()
            Toast.makeText(requireContext(), "Recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Failed to start recording: ${e.message}", Toast.LENGTH_LONG).show()
            mediaRecorder?.release()
            mediaRecorder = null
            viewModel.isRecording = false
        }
    }

    val timer = object: CountDownTimer(15000, 1000){
        override fun onFinish() {
            stopRecording()
            //playRecording()
            if (!recordedFilePath.isNullOrEmpty()) {
                //sendRecording()
            }
        }

        override fun onTick(millisUntilFinished: Long) {}
    }

    private fun sendRecording() {
        Toast.makeText(requireContext(), "Enviando grabación: $recordedFilePath", Toast.LENGTH_SHORT).show()
        viewModel.uploadAudioToS3(recordedFilePath!!)
        viewModel.uploadStatus.observe(viewLifecycleOwner) { status ->
            when {
                status == "UPLOADING" -> {
                    Toast.makeText(requireContext(), "Uploading audio...", Toast.LENGTH_SHORT).show()
                    // bloquear UI si es necesario
                }
                status == "SUCCESS" -> {
                    Toast.makeText(requireContext(), "Upload successful", Toast.LENGTH_SHORT).show()
                    // desbloquear UI, actualizar estado local, etc.
                }
                status.startsWith("ERROR") -> {
                    Toast.makeText(requireContext(), "Upload error: ${status.removePrefix("ERROR: ")}", Toast.LENGTH_LONG).show()
                    // manejar error
                }
                status == "FILE_NOT_FOUND" -> {
                    Toast.makeText(requireContext(), "File not found for upload", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /*private fun playRecording() {
        if (recordedFilePath.isNullOrEmpty()) {
            Toast.makeText(requireContext(), "No hay audio grabado", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            // Liberar el reproductor anterior si existe
            mediaPlayer?.release()

            mediaPlayer = MediaPlayer().apply {
                setDataSource(recordedFilePath)
                prepare()
                start()

                // Listener para cuando termine de reproducirse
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
    }*/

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

    private fun setUpCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(requireContext())
        cameraProviderFuture.addListener({
            // Camera provider is now guaranteed to be available
            cameraProvider = cameraProviderFuture.get()

            // Build and bind the camera use cases
            bindCameraUseCases()
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun bindCameraUseCases() {
        // CameraProvider
        val cameraProvider =
            cameraProvider ?: throw IllegalStateException("Camera initialization failed.")

        // CameraSelector - makes assumption that we're only using the back camera
        val cameraSelector =
            CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()

        val resolutionSelector = ResolutionSelector.Builder()
            // Define la estrategia de relación de aspecto. Queremos 4:3.
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()

        // Preview. Only using the 4:3 ratio because this is the closest to our models
        preview =
            Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                //.setTargetRotation(detectionBinding.viewFinder.display.rotation)
                .build()


        imageAnalyzer =
            ImageAnalysis.Builder()
                //.setTargetAspectRatio(AspectRatio.RATIO_4_3)
                //.setTargetRotation(detectionBinding.viewFinder.display.rotation)
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                // The analyzer can then be assigned to the instance
                .also {
                    it.setAnalyzer(cameraExecutor) { image ->
                        if (!::bitmapBuffer.isInitialized) {
                            // The image rotation and RGB image buffer are initialized only once
                            // the analyzer has started running
                            bitmapBuffer = createBitmap(image.width, image.height)
                        }
                        image.use { bitmapBuffer.copyPixelsFromBuffer(image.planes[0].buffer) }
                        detectPersons(image)
                        detectObjects(image)
                        //imageProxy.close()
                    }
                }

        // Must unbind the use-cases before rebinding them
        cameraProvider.unbindAll()

        try {
            // A variable number of use-cases can be passed here -
            // camera provides access to CameraControl & CameraInfo
            camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)

            // Attach the viewfinder's surface provider to preview use case
            preview?.setSurfaceProvider(detectionBinding.previewView.surfaceProvider)
        } catch (exc: Exception) {
            Log.e(TAG, "Use case binding failed", exc)
        }
    }

    private fun detectObjects(image: ImageProxy){
        val matrix = Matrix().apply {
            postRotate(image.imageInfo.rotationDegrees.toFloat())
            /*if (isFrontCamera) {
                postScale(
                    -1f,
                    1f,
                    imageProxy.width.toFloat(),
                    imageProxy.height.toFloat()
                )
            }*/
        }

        val rotatedBitmap = Bitmap.createBitmap(
            bitmapBuffer, 0, 0, bitmapBuffer.width, bitmapBuffer.height,
            matrix, true
        )
        gunDetectorHelper?.detect(rotatedBitmap)
    }

    private fun detectPersons(image: ImageProxy){
        // Copy out RGB bits to the shared bitmap buffer
        //image.use { bitmapBuffer.copyPixelsFromBuffer(image.planes[0].buffer) }
        val imageRotation = image.imageInfo.rotationDegrees
        // Pass Bitmap and rotation to the object detector helper for processing and detection
        personDetectorHelper.detect(bitmapBuffer, imageRotation)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bindCameraUseCases()
    }

    override fun onResults(
        results: MutableList<Detection>?,
        inferenceTime: Long,
        imageHeight: Int,
        imageWidth: Int
    ) {
        activity?.runOnUiThread {
            // Pass necessary information to OverlayView for drawing on the canvas
            _detectionBinding?.let { binding ->
                binding.overlay.setPersonResults(
                    results ?: LinkedList<Detection>(),
                    imageHeight,
                    imageWidth
                )

                // Force a redraw
                binding.overlay.invalidate()
            }

        }
    }

    override fun onError(error: String) {
        activity?.runOnUiThread {
            Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onEmptyDetect() {
        requireActivity().runOnUiThread {
            detectionBinding.overlay.clear()
        }
    }

    override fun onDetectObject(
        boundingBoxes: List<BoundingBox>,
        inferenceTime: Long
    ) {
        //detectionBinding.inferenceTime.text = "${inferenceTime}ms"
        Log.d(TAG, "Inference time: $inferenceTime ms")
        detectionBinding.overlay.apply {
            setObjectResults(boundingBoxes)
            invalidate()
        }
    }

    override fun onDestroyView() {
        _detectionBinding = null
        super.onDestroyView()
        // Shut down our background executor
        cameraExecutor.shutdown()
        recordHandler.removeCallbacksAndMessages(null)
        mediaRecorder?.release()
        mediaRecorder = null
    }
}