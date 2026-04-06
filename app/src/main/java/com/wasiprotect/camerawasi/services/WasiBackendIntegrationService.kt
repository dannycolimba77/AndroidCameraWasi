package com.wasiprotect.camerawasi.services

import android.content.Context
import android.os.Build
import android.util.Log
import com.wasiprotect.camerawasi.data.local.BackendSyncPreferences
import com.wasiprotect.camerawasi.data.local.DeviceIdentityDataSource
import com.wasiprotect.camerawasi.data.remote.NetworkModule
import com.wasiprotect.camerawasi.data.remote.NetworkResult
import com.wasiprotect.camerawasi.data.repository.WasiBackendRepositoryImpl
import com.wasiprotect.camerawasi.domain.mapper.DetectionToAnomalyTypeMapper
import com.wasiprotect.camerawasi.domain.model.BackendAnomaly
import com.wasiprotect.camerawasi.domain.model.BackendDevice
import com.wasiprotect.camerawasi.domain.model.BackendLocation
import com.wasiprotect.camerawasi.domain.usecase.RegisterDeviceUseCase
import com.wasiprotect.camerawasi.domain.usecase.ReportAnomalyUseCase
import com.wasiprotect.camerawasi.domain.usecase.UpdateDeviceLocationUseCase

class WasiBackendIntegrationService(context: Context) {

    private val appContext = context.applicationContext
    private val locationHelper = LocationHelper(appContext)
    private val syncPrefs = BackendSyncPreferences(appContext)
    private val identityDataSource = DeviceIdentityDataSource(appContext)

    private val repository = WasiBackendRepositoryImpl(NetworkModule.wasiBackendApi)
    private val registerDeviceUseCase = RegisterDeviceUseCase(repository)
    private val updateDeviceLocationUseCase = UpdateDeviceLocationUseCase(repository)
    private val reportAnomalyUseCase = ReportAnomalyUseCase(repository)

    suspend fun syncDeviceRegistrationAndLocation() {
        if (!locationHelper.hasLocationPermission()) {
            Log.w(TAG, "No location permission, skipping backend device sync")
            return
        }

        val location = locationHelper.getLocationWithFallback()?.toBackendLocation() ?: run {
            Log.w(TAG, "No location available, skipping backend device sync")
            return
        }

        val deviceId = identityDataSource.getDeviceId()

        if (!syncPrefs.isDeviceRegistered()) {
            val registerResult = registerDeviceUseCase(
                BackendDevice(
                    id = deviceId,
                    name = buildDeviceName(),
                    location = location
                )
            )

            when (registerResult) {
                is NetworkResult.Success -> {
                    syncPrefs.setDeviceRegistered(true)
                    syncPrefs.markLocationSynced(location)
                    Log.d(TAG, "Device registered in backend: $deviceId")
                }
                is NetworkResult.HttpError -> {
                    if (registerResult.code == 409 || registerResult.code == 400) {
                        syncPrefs.setDeviceRegistered(true)
                        Log.d(TAG, "Device already registered in backend: $deviceId")
                    } else {
                        Log.e(TAG, "Failed to register device (${registerResult.code}): ${registerResult.message}")
                        return
                    }
                }
                is NetworkResult.NetworkError -> {
                    Log.e(TAG, "Network error while registering device", registerResult.throwable)
                    return
                }
            }
        }

        syncDeviceLocationIfNeeded(location)
    }

    suspend fun syncDeviceLocationIfNeeded(currentLocation: BackendLocation? = null) {
        if (!syncPrefs.isDeviceRegistered()) {
            return
        }

        val location = currentLocation ?: run {
            if (!locationHelper.hasLocationPermission()) {
                return
            }
            locationHelper.getLocationWithFallback()?.toBackendLocation() ?: return
        }

        if (!syncPrefs.shouldUpdateLocation(location)) {
            return
        }

        val deviceId = identityDataSource.getDeviceId()
        when (val result = updateDeviceLocationUseCase(deviceId, location)) {
            is NetworkResult.Success -> {
                syncPrefs.markLocationSynced(location)
                Log.d(TAG, "Device location synced")
            }
            is NetworkResult.HttpError -> {
                if (result.code == 404) {
                    syncPrefs.setDeviceRegistered(false)
                    syncDeviceRegistrationAndLocation()
                } else {
                    Log.e(TAG, "Failed to update device location (${result.code}): ${result.message}")
                }
            }
            is NetworkResult.NetworkError -> {
                Log.e(TAG, "Network error while updating device location", result.throwable)
            }
        }
    }

    fun obtainDeviceId(): String {
        return identityDataSource.getDeviceId()
    }

    suspend fun reportDetectionAnomaly(detectedObject: String): NetworkResult<Unit> {
        Log.d(TAG, "🔍 [ANOMALY] Starting reportDetectionAnomaly for: $detectedObject")
        
        val anomalyType = DetectionToAnomalyTypeMapper.map(detectedObject)
        if (anomalyType == null) {
            Log.d(TAG, "⚠️ [ANOMALY] Detected object '$detectedObject' is not mapped to anomaly type, skipping")
            return NetworkResult.Success(Unit)
        }
        Log.d(TAG, "✅ [ANOMALY] Mapped '$detectedObject' to anomaly type: ${anomalyType.apiValue}")

        if (!locationHelper.hasLocationPermission()) {
            Log.e(TAG, "❌ [ANOMALY] Location permission not granted")
            return NetworkResult.HttpError(400, "Location permission not granted")
        }

        val location = locationHelper.getLocationWithFallback()?.toBackendLocation()
        if (location == null) {
            Log.e(TAG, "❌ [ANOMALY] Location unavailable")
            return NetworkResult.HttpError(400, "Location unavailable")
        }
        Log.d(TAG, "📍 [ANOMALY] Location obtained: lat=${location.latitude}, lng=${location.longitude}")

        Log.d(TAG, "🔄 [ANOMALY] Syncing device registration before anomaly report...")
        syncDeviceRegistrationAndLocation()

        val deviceId = identityDataSource.getDeviceId()
        Log.d(TAG, "📱 [ANOMALY] Device ID: $deviceId")
        
        val anomaly = BackendAnomaly(
            id = identityDataSource.newNanoId(),
            deviceId = deviceId,
            type = anomalyType,
            location = location
        )
        Log.d(TAG, "📤 [ANOMALY] Sending anomaly to backend: ${anomaly.type.apiValue} from device $deviceId at (${location.latitude}, ${location.longitude})")

        val result = reportAnomalyUseCase(anomaly)
        when (result) {
            is NetworkResult.Success -> {
                syncPrefs.markLocationSynced(location)
                Log.i(TAG, "✅ [ANOMALY] SUCCESS! Backend anomaly sent: ${anomaly.type.apiValue}")
            }
            is NetworkResult.HttpError -> {
                Log.e(TAG, "❌ [ANOMALY] HTTP Error (${result.code}): ${result.message}")
                if (result.code == 404) {
                    Log.d(TAG, "🔄 [ANOMALY] Device not found (404), re-registering device...")
                    syncPrefs.setDeviceRegistered(false)
                    syncDeviceRegistrationAndLocation()
                    Log.d(TAG, "📤 [ANOMALY] Retrying anomaly send after re-registration...")
                    return reportAnomalyUseCase(anomaly)
                }
            }
            is NetworkResult.NetworkError -> {
                Log.e(TAG, "❌ [ANOMALY] Network error while reporting anomaly: ${result.throwable.message}", result.throwable)
            }
        }

        return result
    }

    private fun buildDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val merged = "$manufacturer $model".trim()
        return if (merged.isNotBlank()) merged else "Wasi Camera Android"
    }

    private fun com.wasiprotect.camerawasi.models.LocationData.toBackendLocation(): BackendLocation {
        return BackendLocation(latitude = lat, longitude = lng)
    }

    companion object {
        private const val TAG = "WasiBackendIntegration"
    }
}
