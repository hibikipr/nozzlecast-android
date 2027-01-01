package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /api/v1/printers/{id}/print/objects`. */
@Serializable
data class BambuddyPrintableObjectDto(
    val id: Int,
    val name: String = "",
    val x: Double? = null,
    val y: Double? = null,
    val skipped: Boolean = false,
)

@Serializable
data class BambuddyPrintableObjectsResponseDto(
    val objects: List<BambuddyPrintableObjectDto> = emptyList(),
    val total: Int = 0,
    @SerialName("skipped_count") val skippedCount: Int = 0,
    @SerialName("is_printing") val isPrinting: Boolean? = null,
    /** Plate bounds `[minX, minY, maxX, maxY]` the object positions are measured in. */
    @SerialName("bbox_all") val bboxAll: List<Double>? = null,
)

/** `POST /api/v1/printers/{id}/print/skip-objects`. */
@Serializable
data class BambuddySkipObjectsResponseDto(
    val success: Boolean? = null,
    val message: String? = null,
    @SerialName("skipped_objects") val skippedObjects: List<Int>? = null,
)
