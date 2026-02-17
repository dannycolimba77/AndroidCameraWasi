package com.wasiprotect.camerawasi.domain.usecase

import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.domain.model.BackendAnomaly
import com.wasiprotect.camerawasi.domain.repository.WasiBackendRepository

class ReportAnomalyUseCase(
    private val repository: WasiBackendRepository
) {
    suspend operator fun invoke(anomaly: BackendAnomaly): NetworkResult<Unit> {
        return repository.reportAnomaly(anomaly)
    }
}
