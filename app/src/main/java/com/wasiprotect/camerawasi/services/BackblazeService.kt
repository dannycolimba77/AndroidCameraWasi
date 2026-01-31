package com.wasiprotect.camerawasi.services

import android.util.Log
import com.wasiprotect.camerawasi.models.AuthResponse
import com.wasiprotect.camerawasi.models.FileUploadResponse
import com.wasiprotect.camerawasi.models.UploadUrlResponse
import com.google.gson.Gson
import com.wasiprotect.camerawasi.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Servicio para gestionar la comunicación con Backblaze B2 Cloud Storage.
 * 
 * Esta clase proporciona funcionalidades para:
 * - Autenticación con la API de Backblaze
 * - Obtención de URLs de subida
 * - Subida de archivos JPEG y videos
 * - Cálculo de checksums SHA-1 para integridad de archivos
 * 
 * El servicio mantiene el estado de autenticación y reutiliza las credenciales
 * para optimizar las llamadas a la API.
 */
class BackblazeService {
    companion object {
        private const val TAG = "BackblazeService"
        private const val BASE_URL = "https://api.backblazeb2.com" //URL base de la API de Backblaze B2
    }

    private val gson = Gson()
    private lateinit var incidentUploadURL: UploadUrlResponse
    private var authResponse: AuthResponse? = null //Respuesta de autenticación cacheada para evitar llamadas innecesarias a la API

    /** Cliente HTTP configurado con timeouts y logging para comunicación con la API */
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

    /**
     * Inicializa el servicio pre-autenticando la cuenta con Backblaze.
     *
          * Este método debe llamarse al inicio para preparar el servicio.
     * Realiza la autenticación anticipadamente para evitar latencia en la primera subida.
     *
     * @throws Exception si hay un error durante la inicialización o autenticación
     */
    suspend fun initialize() {
        try {
            authorizeAccount()
            Log.d(TAG, "Service initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing service: ${e.message}", e)
            throw e
        }
    }

    /**
     * Autoriza la cuenta con Backblaze B2 usando las credenciales de la aplicación.
     * 
     * Este metodo realiza la autenticación básica con Backblaze B2 y cachea la respuesta
     * para reutilizarla en llamadas subsecuentes. Las credenciales se obtienen de BuildConfig.
     * 
     * @return AuthResponse objeto que contiene el token de autorización y URL de la API
     * @throws Exception si hay un error en la autenticación o la respuesta está vacía
     */
    private suspend fun authorizeAccount(): AuthResponse = withContext(Dispatchers.IO) {
        val appKeyId = BuildConfig.APP_KEY_ID
        val appKey = BuildConfig.APP_KEY
        authResponse?.let { return@withContext it }

        val credentials = "$appKeyId:$appKey"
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
                ?: throw Exception("Empty response on authorization")

            gson.fromJson(responseBody, AuthResponse::class.java).also {
                authResponse = it
            }
        }
    }
    
    /**
     * Obtiene una URL de subida temporal de Backblaze B2.
     * 
     * Esta URL es específica del bucket y tiene un token de autorización asociado.
     * Debe llamarse antes de subir cualquier archivo. La URL obtenida se almacena
     * en la propiedad incidentUploadURL para uso posterior.
     * 
     * @throws Exception si hay un error al obtener la URL o la respuesta está vacía
     */
    suspend fun getUploadUrl() = withContext(Dispatchers.IO) {
        val bucketId = BuildConfig.BUCKET_ID
        val auth = authorizeAccount()

        val requestBody = """{"bucketId":"$bucketId"}"""
            .toRequestBody("application/json".toMediaType())

        val request = Request.Builder()
            .url("${auth.apiUrl}/b2api/v2/b2_get_upload_url")
            .header("Authorization", auth.authToken)
            .post(requestBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errorBody = response.body?.string() ?: "No details"
                Log.e(TAG, "Error getting upload URL ${response.code}: $errorBody")
                throw Exception("Error: ${response.code} - ${response.message}")
            }

            val responseBody = response.body?.string()
                ?: throw Exception("Empty response")

            incidentUploadURL = gson.fromJson(responseBody, UploadUrlResponse::class.java)
            Log.d(TAG, "Upload URL obtained successfully")
        }
    }

    /**
     * Calcula el hash SHA-1 de un arreglo de bytes.
     * 
     * Este hash es requerido por Backblaze B2 para verificar la integridad
     * de los archivos subidos.
     * 
     * @param bytes arreglo de bytes del cual calcular el hash
     * @return String representación hexadecimal del hash SHA-1
     */
    private fun calculateSha1(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val hash = digest.digest(bytes)
        return hash.joinToString("") { "%02x".format(it) }
    }

    /**
     * Sube un arreglo de bytes de una imagen JPEG a Backblaze B2.
     * 
     * Este method calcula el SHA-1 del contenido, configura los headers apropiados
     * y realiza la subida usando la URL obtenida previamente con getUploadUrl().
     * 
     * @param jpegBytes arreglo de bytes de la imagen JPEG a subir
     * @param fileName nombre del archivo en el bucket (será codificado en URL)
     * @param contentType tipo MIME del contenido (por defecto "image/jpeg")
     * @return String ID del archivo subido en Backblaze, o null si hay error
     */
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
                    Log.e(TAG, "Error uploading file: ${response.code} - ${response.message}")
                    return@withContext null
                }

                val responseBody = response.body?.string()
                    ?: throw Exception("Empty response on file upload")

                val uploadResponse = gson.fromJson(responseBody, FileUploadResponse::class.java)
                uploadResponse.fileId
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error uploading file $fileName: ${e.message}", e)
            null
        }
    }

    /**
     * Sube un archivo de video a Backblaze B2.
     * 
     * Este method obtiene los bytes del video procesado, calcula su SHA-1,
     * y lo sube al bucket configurado. Es adecuado para videos de tamaño moderado.
     * 
     * @param videoFile archivo File del video a subir
     * @param fileName nombre opcional del archivo en el bucket (se genera automáticamente si es null)
     * @param contentType tipo MIME del contenido (por defecto "video/mp4")
     * @return String ID del archivo subido en Backblaze, o null si hay error
     */
    suspend fun uploadVideoFile(
        videoFile: File,
        fileName: String? = null,
        contentType: String = "video/mp4"
    ): String? = withContext(Dispatchers.IO) {
        return@withContext try {
            val finalFileName = fileName ?: "incident_${System.currentTimeMillis()}.mp4"
            val fileBytes = videoFile.readBytes()
            val sha1 = calculateSha1(fileBytes)

            Log.d(TAG, "Uploading video: $finalFileName (${String.format("%.2f", fileBytes.size / (1024.0 * 1024.0))} MB)")

            val requestBody = fileBytes.toRequestBody(contentType.toMediaType())

            val request = Request.Builder()
                .url(incidentUploadURL.uploadUrl)
                .header("Authorization", incidentUploadURL.authToken)
                .header("X-Bz-File-Name", encodeFileName(finalFileName))
                .header("Content-Type", contentType)
                .header("Content-Length", fileBytes.size.toString())
                .header("X-Bz-Content-Sha1", sha1)
                .post(requestBody)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string() ?: "No details"
                    Log.e(TAG, "Error uploading video: ${response.code} - $errorBody")
                    return@withContext null
                }

                val responseBody = response.body?.string()
                    ?: throw Exception("Empty response on video upload")

                val uploadResponse = gson.fromJson(responseBody, FileUploadResponse::class.java)
                Log.d(TAG, "Video uploaded: ${uploadResponse.fileName} (ID: ${uploadResponse.fileId})")

                uploadResponse.fileId
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error uploading video: ${e.message}", e)
            null
        }
    }

    /**
     * Codifica el nombre de archivo para uso en URLs.
     * 
     * Backblaze B2 requiere que los nombres de archivo estén correctamente codificados
     * en URLs.
     * 
     * @param fileName nombre del archivo a codificar
     * @return String nombre del archivo codificado para URL
     */
    private fun encodeFileName(fileName: String): String {
        return java.net.URLEncoder.encode(fileName, "UTF-8")
            .replace("+", "%20")
    }

    /**
     * Resetea la autorización cacheada.
     * 
     * Útil cuando el token ha expirado o se necesita forzar una nueva autenticación.
     * La siguiente llamada a authorizeAccount() generará una nueva autorización.
     */
    fun resetAuthorization() {
        authResponse = null
    }
}