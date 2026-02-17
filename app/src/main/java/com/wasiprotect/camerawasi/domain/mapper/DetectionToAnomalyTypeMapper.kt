package com.wasiprotect.camerawasi.domain.mapper

import com.wasiprotect.camerawasi.domain.model.BackendAnomalyType

object DetectionToAnomalyTypeMapper {

    fun map(detectedObject: String): BackendAnomalyType? {
        return when (detectedObject.lowercase()) {
            "gun", "knife", "aiming" -> BackendAnomalyType.ROBBERY
            "handsup", "violence" -> BackendAnomalyType.PHYSICAL_VIOLENCE
            else -> null
        }
    }
}
