package com.wasiprotect.camerawasi.data.local

import android.content.Context
import android.location.Location
import com.wasiprotect.camerawasi.core.BackendConstants
import com.wasiprotect.camerawasi.domain.model.BackendLocation

class BackendSyncPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(BackendConstants.PREFS_NAME, Context.MODE_PRIVATE)

    fun isDeviceRegistered(): Boolean {
        return prefs.getBoolean(BackendConstants.PREF_DEVICE_REGISTERED, false)
    }

    fun setDeviceRegistered(registered: Boolean) {
        prefs.edit().putBoolean(BackendConstants.PREF_DEVICE_REGISTERED, registered).apply()
    }

    fun shouldUpdateLocation(location: BackendLocation, nowMs: Long = System.currentTimeMillis()): Boolean {
        val lastSyncMs = prefs.getLong(BackendConstants.PREF_LAST_LOCATION_SYNC_MS, 0L)
        if (nowMs - lastSyncMs >= BackendConstants.LOCATION_SYNC_INTERVAL_MS) {
            return true
        }

        val lastLat = prefs.getString(BackendConstants.PREF_LAST_LAT, null)?.toDoubleOrNull()
        val lastLng = prefs.getString(BackendConstants.PREF_LAST_LNG, null)?.toDoubleOrNull()
        if (lastLat == null || lastLng == null) {
            return true
        }

        val distanceMeters = FloatArray(1)
        Location.distanceBetween(
            lastLat,
            lastLng,
            location.latitude,
            location.longitude,
            distanceMeters
        )

        val currentDistance = distanceMeters.firstOrNull() ?: 0f
        return currentDistance >= BackendConstants.LOCATION_CHANGE_THRESHOLD_METERS
    }

    fun markLocationSynced(location: BackendLocation, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(BackendConstants.PREF_LAST_LOCATION_SYNC_MS, nowMs)
            .putString(BackendConstants.PREF_LAST_LAT, location.latitude.toString())
            .putString(BackendConstants.PREF_LAST_LNG, location.longitude.toString())
            .apply()
    }
}
