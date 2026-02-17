package com.wasiprotect.camerawasi.domain.usecase

import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.domain.model.BackendDevice
import com.wasiprotect.camerawasi.domain.repository.WasiBackendRepository

class RegisterDeviceUseCase(
    private val repository: WasiBackendRepository
) {
    suspend operator fun invoke(device: BackendDevice): NetworkResult<Unit> {
        return repository.registerDevice(device)
    }
}
