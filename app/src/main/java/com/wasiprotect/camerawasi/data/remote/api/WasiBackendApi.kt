package com.wasiprotect.camerawasi.data.remote.api

import com.wasiprotect.camerawasi.data.remote.dto.CreateDeviceRequestDto
import com.wasiprotect.camerawasi.data.remote.dto.DetectDeviceAnomalyRequestDto
import com.wasiprotect.camerawasi.data.remote.dto.RelocateDeviceRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface WasiBackendApi {

    @POST("devices")
    suspend fun registerDevice(
        @Body request: CreateDeviceRequestDto
    ): Response<Unit>

    @PATCH("devices/{id}/location")
    suspend fun updateDeviceLocation(
        @Path("id") id: String,
        @Body request: RelocateDeviceRequestDto
    ): Response<Unit>

    @POST("device-anomalies")
    suspend fun reportDeviceAnomaly(
        @Body request: DetectDeviceAnomalyRequestDto
    ): Response<Unit>
}
