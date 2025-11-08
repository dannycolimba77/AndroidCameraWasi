package com.example.camerawasi.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.amplifyframework.core.Amplify
import java.io.File

class DetectionViewModel : ViewModel() {
    // TODO: Implement the ViewModel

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