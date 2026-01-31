package com.wasiprotect.camerawasi.models

import com.google.gson.annotations.SerializedName

/**
 * Backblaze B2 authentication response
 */
data class AuthResponse(
    @SerializedName("accountId") val accountId: String,
    @SerializedName("authorizationToken") val authToken: String,
    @SerializedName("apiUrl") val apiUrl: String,
    @SerializedName("downloadUrl") val downloadUrl: String
)

/**
 * Response to obtain upload URL
 */
data class UploadUrlResponse(
    @SerializedName("bucketId") val bucketId: String,
    @SerializedName("uploadUrl") val uploadUrl: String,
    @SerializedName("authorizationToken") val authToken: String
)

/**
 * Response when uploading a file
 */
data class FileUploadResponse(
    @SerializedName("fileId") val fileId: String,
    @SerializedName("fileName") val fileName: String,
    @SerializedName("contentType") val contentType: String,
    @SerializedName("contentLength") val contentLength: Long
)