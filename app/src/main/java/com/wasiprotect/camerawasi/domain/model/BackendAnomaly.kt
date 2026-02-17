package com.wasiprotect.camerawasi.domain.model

data class BackendAnomaly(
    val id: String,
    val deviceId: String,
    val type: BackendAnomalyType,
    val location: BackendLocation
)
