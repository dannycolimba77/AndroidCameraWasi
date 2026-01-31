package com.wasiprotect.camerawasi.services

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.wasiprotect.camerawasi.models.AlertData
import com.wasiprotect.camerawasi.models.DetectionDetails
import com.wasiprotect.camerawasi.models.DeviceInfo
import com.wasiprotect.camerawasi.models.LocationData
import com.wasiprotect.camerawasi.models.toFirestoreMap
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Service to send alerts to Firebase Firestore
 * Compatible with WasiOperator dashboard
 */
class FirebaseAlertService(private val context: Context) {

    private val firestore = FirebaseFirestore.getInstance()
    private val locationHelper = LocationHelper(context)

    // Collection name in Firestore
    private val INCIDENTS_COLLECTION = "incidents"

    /**
     * Send alert to Firebase Firestore
     * @param detectionResult The detection result that triggered the alert
     * @return Document ID if successful, null otherwise
     */
    suspend fun sendAlert(detectionResult: DetectionResult): String? {
        return try {
            // Get current location
            val location = locationHelper.getLocationWithFallback()
                ?: throw Exception("Could not obtain location")

            // Get device info
            val deviceInfo = getDeviceInfo()

            // Create alert data
            val alertData = AlertData(
                type = detectionResult.config.incidentType.value,
                priority = detectionResult.config.priority.value,
                status = "pending",
                description = detectionResult.config.description,
                location = location,
                reportedBy = "Cámara Android ${deviceInfo.deviceId.take(8)}",
                reportedAt = Timestamp.now(),
                detectionDetails = DetectionDetails(
                    confidence = detectionResult.confidence,
                    framesDetected = detectionResult.framesDetected,
                    detectionDuration = detectionResult.detectionDuration,
                    detectedObject = detectionResult.detectedObject
                ),
                deviceInfo = deviceInfo
            )

            // Send to Firestore
            val documentRef = firestore.collection(INCIDENTS_COLLECTION)
                .add(alertData.toFirestoreMap())
                .await()

            documentRef.id
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Send a simple alert with custom parameters
     */
    suspend fun sendSimpleAlert(
        type: String,
        priority: String,
        description: String,
        location: LocationData
    ): String? {
        return try {
            val deviceInfo = getDeviceInfo()

            val alertData = AlertData(
                type = type,
                priority = priority,
                status = "pending",
                description = description,
                location = location,
                reportedBy = "Cámara Android ${deviceInfo.deviceId.take(8)}",
                reportedAt = Timestamp.now(),
                deviceInfo = deviceInfo
            )

            val documentRef = firestore.collection(INCIDENTS_COLLECTION)
                .add(alertData.toFirestoreMap())
                .await()

            documentRef.id
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Get unique device identifier
     */
    private fun getDeviceId(): String {
        return try {
            // Try to get Android ID
            val androidId = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID
            )

            if (androidId != null && androidId != "9774d56d682e549c") {
                // Valid Android ID
                androidId
            } else {
                // Fallback to UUID stored in SharedPreferences
                getOrCreateUUID()
            }
        } catch (e: Exception) {
            // Fallback to UUID
            getOrCreateUUID()
        }
    }

    /**
     * Get or create UUID for device identification
     */
    private fun getOrCreateUUID(): String {
        val prefs = context.getSharedPreferences("camerawasi_prefs", Context.MODE_PRIVATE)
        var uuid = prefs.getString("device_uuid", null)

        if (uuid == null) {
            uuid = UUID.randomUUID().toString()
            prefs.edit().putString("device_uuid", uuid).apply()
        }

        return uuid
    }

    /**
     * Get device information
     */
    private fun getDeviceInfo(): DeviceInfo {
        return DeviceInfo(
            deviceId = getDeviceId(),
            model = Build.MODEL,
            manufacturer = Build.MANUFACTURER
        )
    }

    /**
     * Check if location permission is granted
     */
    fun hasLocationPermission(): Boolean {
        return locationHelper.hasLocationPermission()
    }

    /**
     * Test connection by sending a test alert
     */
    suspend fun sendTestAlert(): String? {
        val location = locationHelper.getLocationWithFallback()
            ?: LocationData(lat = -0.1807, lng = -78.4678, address = "Test Location")

        return sendSimpleAlert(
            type = "other",
            priority = "low",
            description = "TEST: Alert from Android CameraWasi",
            location = location
        )
    }
}
