package com.wasiprotect.camerawasi.models

/**
 * Types of incidents that can be detected and reported
 */
enum class IncidentType(val value: String) {
    ROBBERY("robbery"),
    MEDICAL("medical"),
    FIRE("fire"),
    DOMESTIC("domestic"),
    VANDALISM("vandalism"),
    SUSPICIOUS("suspicious"),
    OTHER("other")
}
