package com.wasiprotect.camerawasi.core

object BackendConstants {
    const val BASE_URL = "https://wasiprotectbackend-production.up.railway.app/api/"

    const val PREFS_NAME = "wasi_backend_prefs"
    const val PREF_DEVICE_ID = "backend_device_id"
    const val PREF_DEVICE_REGISTERED = "backend_device_registered"
    const val PREF_LAST_LOCATION_SYNC_MS = "backend_last_location_sync_ms"
    const val PREF_LAST_LAT = "backend_last_lat"
    const val PREF_LAST_LNG = "backend_last_lng"

    const val LOCATION_SYNC_INTERVAL_MS = 60L * 60L * 1000L
    const val LOCATION_CHANGE_THRESHOLD_METERS = 50f
}
