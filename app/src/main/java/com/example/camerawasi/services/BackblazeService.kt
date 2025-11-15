package com.example.camerawasi.services

import android.util.Log
import com.example.camerawasi.models.AuthResponse
import com.example.camerawasi.models.FileUploadResponse
import com.example.camerawasi.models.UploadUrlResponse
import com.google.gson.Gson
import com.example.camerawasi.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import java.security.MessageDigest
import java.util.concurrent.TimeUnit


class BackblazeService {
    companion object {
        private const val TAG = "BackblazeService"
        private const val BASE_URL = "https://api.backblazeb2.com"
    }

    private val gson = Gson()

    private lateinit var incidentUploadURL: UploadUrlResponse

    private val httpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }

        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private var authResponse: AuthResponse? = null

    private suspend fun authorizeAccount(): AuthResponse = withContext(Dispatchers.IO) {
        val APP_KEY_ID = BuildConfig.APP_KEY_ID
        val APP_KEY = BuildConfig.APP_KEY
        authResponse?.let { return@withContext it }

        val credentials = "$APP_KEY_ID:$APP_KEY"
        val encodedCredentials = android.util.Base64.encodeToString(
            credentials.toByteArray(),
            android.util.Base64.NO_WRAP
        )

        val request = Request.Builder()
            .url("$BASE_URL/b2api/v2/b2_authorize_account")
            .header("Authorization", "Basic $encodedCredentials")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("Error autorizando cuenta: ${response.code} - ${response.message}")
            }

            val responseBody = response.body?.string()
                ?: throw Exception("Respuesta vacía al autorizar")

            Log.d(TAG, "Autorización exitosa")
            gson.fromJson(responseBody, AuthResponse::class.java).also {
                authResponse = it
            }
        }
    }
    suspend fun getUploadUrl() = withContext(Dispatchers.IO) {
        val BUCKET_ID = BuildConfig.BUCKET_ID
        val auth = authorizeAccount()

        val requestBody = """{"bucketId":"$BUCKET_ID"}"""
            .toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url("${auth.apiUrl}/b2api/v2/b2_get_upload_url")
            .header("Authorization", auth.authToken)
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errorBody = response.body?.string() ?: "Sin detalles"
                Log.e(TAG, "✗ Error obteniendo upload URL ${response.code}: $errorBody")
                throw Exception("Error: ${response.code} - ${response.message}")
            }

            val responseBody = response.body?.string()
                ?: throw Exception("Respuesta vacía")

            incidentUploadURL = gson.fromJson(responseBody, UploadUrlResponse::class.java)
            Log.d(TAG, "✓ Upload URL obtenida correctamente")
        }
    }

    private fun calculateSha1(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val hash = digest.digest(bytes)
        return hash.joinToString("") { "%02x".format(it) }
    }

    suspend fun uploadJpegBytes(
        jpegBytes: ByteArray,
        fileName: String,
        contentType: String = "image/jpeg"
    ): String? = withContext(Dispatchers.IO) {
        return@withContext try {
            val sha1 = calculateSha1(jpegBytes)

            val requestBody = jpegBytes.toRequestBody(contentType.toMediaType())

            val request = Request.Builder()
                .url(incidentUploadURL.uploadUrl)
                .header("Authorization", incidentUploadURL.authToken)
                .header("X-Bz-File-Name", encodeFileName(fileName))
                .header("Content-Type", contentType)
                .header("Content-Length", jpegBytes.size.toString())
                .header("X-Bz-Content-Sha1", sha1)
                .post(requestBody)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "Error subiendo archivo: ${response.code} - ${response.message}")
                    return@withContext null
                }

                val responseBody = response.body?.string()
                    ?: throw Exception("Respuesta vacía al subir archivo")

                val uploadResponse = gson.fromJson(responseBody, FileUploadResponse::class.java)
                Log.d(TAG, "Archivo subido exitosamente: ${uploadResponse.fileName} (ID: ${uploadResponse.fileId})")

                uploadResponse.fileId
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error subiendo archivo $fileName: ${e.message}", e)
            null
        }
    }

    private fun encodeFileName(fileName: String): String {
        return java.net.URLEncoder.encode(fileName, "UTF-8")
            .replace("+", "%20") // Espacios como %20, no +
    }

    fun resetAuthorization() {
        authResponse = null
    }

    /**
     * Pre-inicializa el servicio autenticando la cuenta
     */
    suspend fun initialize() {
        try {
            authorizeAccount()
            Log.d(TAG, "Servicio inicializado correctamente")
        } catch (e: Exception) {
            Log.e(TAG, "Error inicializando servicio: ${e.message}", e)
            throw e
        }
    }
}