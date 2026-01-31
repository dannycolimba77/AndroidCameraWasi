package com.wasiprotect.camerawasi.models

import com.google.firebase.Timestamp

/**
 * Data model for alerts sent to Firebase Firestore
 * Compatible with WasiOperator dashboard structure
 */
data class AlertData(
    val type: String,
    val priority: String,
    val status: String = "pending",
    val description: String,
    val location: LocationData,
    val reportedBy: String,
    val reportedAt: Timestamp = Timestamp.now(),
    val assignedUnitId: String? = null,
    val resolvedAt: Timestamp? = null,
    val notes: String = "",
    val images: List<String> = emptyList(),
    val detectionDetails: DetectionDetails? = null,
    val deviceInfo: DeviceInfo? = null
)

/**
 * Location information
 */
data class LocationData(
    val lat: Double,
    val lng: Double,
    val address: String? = null
)

/**
 * Additional detection details
 */
data class DetectionDetails(
    val confidence: Float,
    val framesDetected: Int,
    val detectionDuration: Double,
    val detectedObject: String
)

/**
 * Device information
 */
data class DeviceInfo(
    val deviceId: String,
    val model: String,
    val manufacturer: String
)

/**
 * Extension function to convert AlertData to Map for Firestore
 */
fun AlertData.toFirestoreMap(): Map<String, Any?> {
    return mapOf(
        "type" to type,
        "priority" to priority,
        "status" to status,
        "description" to description,
        "location" to mapOf(
            "lat" to location.lat,
            "lng" to location.lng,
            "address" to location.address
        ),
        "reportedBy" to reportedBy,
        "reportedAt" to reportedAt,
        "assignedUnitId" to assignedUnitId,
        "resolvedAt" to resolvedAt,
        "notes" to notes,
        "images" to images,
        "detectionDetails" to detectionDetails?.let {
            mapOf(
                "confidence" to it.confidence,
                "framesDetected" to it.framesDetected,
                "detectionDuration" to it.detectionDuration,
                "detectedObject" to it.detectedObject
            )
        },
        "deviceInfo" to deviceInfo?.let {
            mapOf(
                "deviceId" to it.deviceId,
                "model" to it.model,
                "manufacturer" to it.manufacturer
            )
        }
    )
}
