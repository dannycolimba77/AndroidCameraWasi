package com.wasiprotect.camerawasi.domain.repository

import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.domain.model.BackendAnomaly
import com.wasiprotect.camerawasi.domain.model.BackendDevice
import com.wasiprotect.camerawasi.domain.model.BackendLocation

interface WasiBackendRepository {
    suspend fun registerDevice(device: BackendDevice): NetworkResult<Unit>

    suspend fun updateDeviceLocation(deviceId: String, location: BackendLocation): NetworkResult<Unit>

    suspend fun reportAnomaly(anomaly: BackendAnomaly): NetworkResult<Unit>
}
