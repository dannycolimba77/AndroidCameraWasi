package com.example.camerawasi.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amplifyframework.core.Amplify
import com.example.camerawasi.services.BackblazeService
import kotlinx.coroutines.launch
import java.io.File

class DetectionViewModel : ViewModel() {

    //create a variable to hold the recording state

    // LiveData para exponer estado de subida y la key del archivo subido
    private val _uploadStatus = MutableLiveData<String>()
    val uploadStatus: LiveData<String> = _uploadStatus

    private val _uploadKey = MutableLiveData<String?>()
    val uploadKey: LiveData<String?> = _uploadKey
    var isRecording: Boolean = false

    fun setRecordingState(state: Boolean) {
        isRecording = state
    }

    private val backblazeService = BackblazeService()

    /*
    * LiveData that verifies if an incident has been triggered and send frames to the CDN
    */
    private val _isIncidentActive = MutableLiveData(false)
    val isIncidentActive: LiveData<Boolean> = _isIncidentActive

    private val _frameCounter = MutableLiveData(0)
    val frameCounter: LiveData<Int> = _frameCounter
    //arreglo de bitmaps para almacenar los frames de evidencia
    private val _evidenceFrames = MutableLiveData<List<Bitmap>>()

    fun setIncidentActive(active: Boolean) {
        _isIncidentActive.postValue(active)
        if (active) {
            _frameCounter.postValue(0)
        }
    }

    fun incrementFrameCounter() {
        val currentCount = _frameCounter.value ?: 0
        _frameCounter.postValue(currentCount + 1)
    }

    fun initServiceB2() {
        viewModelScope.launch {
            backblazeService.initialize()
        }
    }

    fun getNewUrlUpload() {
        viewModelScope.launch {
            backblazeService.getUploadUrl()
        }
    }


    fun processEvidenceFrame(imgBitmap: Bitmap) {
        val currentList = _evidenceFrames.value ?: emptyList()
        if (currentList.size >= 30) {
            // Ya alcanzó el máximo, no agregar más
            return
        }
        val newList = currentList.toMutableList().apply { add(imgBitmap) }
        _evidenceFrames.postValue(newList)
        incrementFrameCounter()

        // Desactivar después de 30 frames (si se alcanzó tras añadir)
        if (newList.size >= 30) {
            setIncidentActive(false)
        }
    }

    fun sendToBackblaze() {
        val bitmaps = _evidenceFrames.value ?: emptyList()
        if (bitmaps.isEmpty()) {
            Log.d("DetectionViewModel", "No hay frames para subir")
            return
        }
        viewModelScope.launch {
            val bitmap = bitmaps[0]
            //for (bitmap in bitmaps) {
                val jpegImg = preprocessImageToJpeg(bitmap)
                val fileName = "detection_${System.currentTimeMillis()}.jpg"
                val fileId = backblazeService.uploadJpegBytes(jpegImg, fileName)

                if (fileId != null) {
                    Log.d("DetectionViewModel", "Imagen subida exitosamente: $fileId")
                } else {
                    Log.e("DetectionViewModel", "Fallo al subir imagen")
                }
            //}
            // Limpiar la lista global después de subir
            _evidenceFrames.postValue(emptyList())
            _frameCounter.postValue(0)
        }
    }

    private fun preprocessImageToJpeg(bitmap: Bitmap, quality: Int = 85): ByteArray {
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
            Log.e("DetectionViewModel", "preprocessImageToJpeg error", e)
            ByteArray(0)
        } finally {
            if (bitmapToCompress != null && bitmapToCompress !== bitmap && !bitmapToCompress.isRecycled) {
                bitmapToCompress.recycle()
            }
        }
    }


    fun uploadAudioToS3(recordedFilePath: String) {
        val file = File(recordedFilePath)
        if (!file.exists()) {
            Log.e("UploadS3", "File not found: $recordedFilePath")
            _uploadStatus.postValue("FILE_NOT_FOUND")
            return
        }

        // Define una key única para S3 (puedes ajustar la ruta/key según prefieras)
        val key = "audio/${System.currentTimeMillis()}_${file.name}"

        _uploadStatus.postValue("UPLOADING")
        Amplify.Storage.uploadFile(
            key,
            file,
            { result ->
                Log.i("AmplifyUpload", "Successfully uploaded: ${result.key}")
                _uploadStatus.postValue("SUCCESS")
                _uploadKey.postValue(result.key)
            },
            { error ->
                Log.e("AmplifyUpload", "Upload failed", error)
                _uploadStatus.postValue("ERROR: ${error.message}")
                _uploadKey.postValue(null)
            }
        )
    }


}