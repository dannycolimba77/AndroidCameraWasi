package com.wasiprotect.camerawasi.domain.usecase

import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.domain.model.BackendLocation
import com.wasiprotect.camerawasi.domain.repository.WasiBackendRepository

class UpdateDeviceLocationUseCase(
    private val repository: WasiBackendRepository
) {
    suspend operator fun invoke(deviceId: String, location: BackendLocation): NetworkResult<Unit> {
        return repository.updateDeviceLocation(deviceId, location)
    }
}
