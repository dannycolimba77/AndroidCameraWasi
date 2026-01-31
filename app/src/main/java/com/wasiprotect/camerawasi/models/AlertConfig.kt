package com.wasiprotect.camerawasi.models

/**
 * Configuration for alert detection thresholds
 *
 * @param detectedObject The object type being detected (e.g., "person", "weapon")
 * @param framesThreshold Number of consecutive frames needed to trigger alert
 * @param minConfidence Minimum confidence score (0.0 to 1.0) to count detection
 * @param cooldownPeriodMs Milliseconds to wait before sending another alert of same type
 * @param incidentType Type of incident to report to Firebase
 * @param priority Priority level of the alert
 * @param description Description to include in the alert
 */
data class AlertConfig(
    val detectedObject: String,
    val framesThreshold: Int = 20,
    val minConfidence: Float = 0.65f,
    val cooldownPeriodMs: Long = 30_000, // 30 seconds
    val incidentType: IncidentType = IncidentType.SUSPICIOUS,
    val priority: Priority = Priority.MEDIUM,
    val description: String = "Continuous detection alert"
) {
    companion object {
        /**
         * Default configuration for person detection
         */
        fun personDetection() = AlertConfig(
            detectedObject = "person",
            framesThreshold = 15,
            minConfidence = 0.6f,
            cooldownPeriodMs = 30_000,
            incidentType = IncidentType.SUSPICIOUS,
            priority = Priority.MEDIUM,
            description = "Persona detectada continuamente"
        )

        /**
         * Configuration for weapon detection
         * Note: Detects "pistol" from YOLO model
         */
        fun pistolDetection() = AlertConfig(
            detectedObject = "gun",
            framesThreshold = 6,
            minConfidence = 0.65f,
            cooldownPeriodMs = 60_000,
            incidentType = IncidentType.ROBBERY,
            priority = Priority.HIGH,
            description = "Arma de fuego detectada"
        )

        /**
         * Configuration for weapon detection
         * Note: Detects "knife" from YOLO model
         */
        fun knifeDetection() = AlertConfig(
            detectedObject = "knife",
            framesThreshold = 6,
            minConfidence = 0.65f,
            cooldownPeriodMs = 60_000,
            incidentType = IncidentType.ROBBERY,
            priority = Priority.HIGH,
            description = "Arma blanca detectada"
        )

        /**
         * Configuration for hands-up detection
         * Note: Detects "hands_up" based on pose classification (MlKit)
         */
        fun handsUpDetection() = AlertConfig(
            detectedObject = "handsup",
            framesThreshold = 8,
            minConfidence = 0.65f,
            cooldownPeriodMs = 45_000,
            incidentType = IncidentType.ROBBERY,
            priority = Priority.HIGH,
            description = "Manos en alto detectadas"
        )

        /**
         * Configuration for aiming detection
         * Note: Detects "aiming" based on pose classification (MlKit)
         */
        fun aimingDetection() = AlertConfig(
            detectedObject = "aiming",
            framesThreshold = 6,
            minConfidence = 0.65f,
            cooldownPeriodMs = 60_000,
            incidentType = IncidentType.ROBBERY,
            priority = Priority.HIGH,
            description = "Persona apuntando un arma detectada"
        )

        /**
         * Configuration for violence detection (future use)
         */
        fun violenceDetection() = AlertConfig(
            detectedObject = "violence",
            framesThreshold = 10,
            minConfidence = 0.65f,
            cooldownPeriodMs = 45_000,
            incidentType = IncidentType.DOMESTIC,
            priority = Priority.HIGH,
            description = "Acto de violencia detectado"
        )
    }
}
