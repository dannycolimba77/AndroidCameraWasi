package com.wasiprotect.camerawasi.data.remote.dto

data class CreateDeviceRequestDto(
    val id: String,
    val name: String,
    val location: LocationDto
)
