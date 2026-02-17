package com.wasiprotect.camerawasi.data.remote.dto

data class DetectDeviceAnomalyRequestDto(
    val id: String,
    val deviceId: String,
    val type: String,
    val location: LocationDto
)
