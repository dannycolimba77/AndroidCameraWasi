package com.wasiprotect.camerawasi.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.wasiprotect.camerawasi.models.LocationData
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await

/**
 * Helper class to handle location operations
 */
class LocationHelper(private val context: Context) {

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    /**
     * Check if location permissions are granted
     */
    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Get current location
     * @return LocationData with current coordinates or null if failed
     */
    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    suspend fun getCurrentLocation(): LocationData? {
        if (!hasLocationPermission()) {
            throw SecurityException("Location permission not granted")
        }

        return try {
            val cancellationTokenSource = CancellationTokenSource()

            val location: Location? = fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                cancellationTokenSource.token
            ).await()

            location?.let {
                LocationData(
                    lat = it.latitude,
                    lng = it.longitude,
                    address = null // Can be implemented later with Geocoding if needed
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Get last known location (faster but may be outdated)
     * @return LocationData with last known coordinates or null if failed
     */
    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    suspend fun getLastKnownLocation(): LocationData? {
        if (!hasLocationPermission()) {
            throw SecurityException("Location permission not granted")
        }

        return try {
            val location: Location? = fusedLocationClient.lastLocation.await()

            location?.let {
                LocationData(
                    lat = it.latitude,
                    lng = it.longitude,
                    address = null
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Try to get current location, fallback to last known if fails
     * @return LocationData or null if both methods fail
     */
    @RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION])
    suspend fun getLocationWithFallback(): LocationData? {
        return getCurrentLocation() ?: getLastKnownLocation()
    }
}
