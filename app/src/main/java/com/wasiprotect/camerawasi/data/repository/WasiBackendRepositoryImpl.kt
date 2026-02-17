package com.wasiprotect.camerawasi.data.repository

import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.data.remote.api.WasiBackendApi
import com.wasiprotect.camerawasi.data.remote.dto.CreateDeviceRequestDto
import com.wasiprotect.camerawasi.data.remote.dto.DetectDeviceAnomalyRequestDto
import com.wasiprotect.camerawasi.data.remote.dto.LocationDto
import com.wasiprotect.camerawasi.data.remote.dto.RelocateDeviceRequestDto
import com.wasiprotect.camerawasi.domain.model.BackendAnomaly
import com.wasiprotect.camerawasi.domain.model.BackendDevice
import com.wasiprotect.camerawasi.domain.model.BackendLocation
import com.wasiprotect.camerawasi.domain.repository.WasiBackendRepository
import retrofit2.Response
import java.io.IOException

class WasiBackendRepositoryImpl(
    private val api: WasiBackendApi
) : WasiBackendRepository {

    override suspend fun registerDevice(device: BackendDevice): NetworkResult<Unit> {
        return safeCall {
            api.registerDevice(
                CreateDeviceRequestDto(
                    id = device.id,
                    name = device.name,
                    location = device.location.toDto()
                )
            )
        }
    }

    override suspend fun updateDeviceLocation(
        deviceId: String,
        location: BackendLocation
    ): NetworkResult<Unit> {
        return safeCall {
            api.updateDeviceLocation(
                id = deviceId,
                request = RelocateDeviceRequestDto(
                    id = deviceId,
                    location = location.toDto()
                )
            )
        }
    }

    override suspend fun reportAnomaly(anomaly: BackendAnomaly): NetworkResult<Unit> {
        return safeCall {
            api.reportDeviceAnomaly(
                DetectDeviceAnomalyRequestDto(
                    id = anomaly.id,
                    deviceId = anomaly.deviceId,
                    type = anomaly.type.apiValue,
                    location = anomaly.location.toDto()
                )
            )
        }
    }

    private suspend fun safeCall(call: suspend () -> Response<Unit>): NetworkResult<Unit> {
        return try {
            val response = call()
            if (response.isSuccessful) {
                NetworkResult.Success(Unit)
            } else {
                val errorBody = try {
                    response.errorBody()?.string()
                } catch (_: Exception) {
                    null
                }
                NetworkResult.HttpError(
                    code = response.code(),
                    message = errorBody ?: response.message()
                )
            }
        } catch (io: IOException) {
            NetworkResult.NetworkError(io)
        } catch (e: Exception) {
            NetworkResult.NetworkError(e)
        }
    }

    private fun BackendLocation.toDto(): LocationDto {
        return LocationDto(
            latitude = latitude,
            longitude = longitude
        )
    }
}
