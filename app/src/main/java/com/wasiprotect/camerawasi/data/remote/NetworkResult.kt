package com.wasiprotect.camerawasi.data.remote

sealed class NetworkResult<out T> {
    data class Success<out T>(val data: T? = null) : NetworkResult<T>()
    data class HttpError(val code: Int, val message: String?) : NetworkResult<Nothing>()
    data class NetworkError(val throwable: Throwable) : NetworkResult<Nothing>()
}
