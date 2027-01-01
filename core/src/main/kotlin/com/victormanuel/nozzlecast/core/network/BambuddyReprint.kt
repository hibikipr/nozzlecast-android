package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One filament slot a 3MF needs (`GET /archives/{id}/filament-requirements`, `/library/files/{id}/filament-requirements`). */
@Serializable
data class BambuddyRequiredFilamentDto(
    @SerialName("slot_id") val slotId: Int,
    val type: String = "",
    val color: String? = null,
    @SerialName("used_grams") val usedGrams: Double? = null,
    @SerialName("used_in_plate") val usedInPlate: Boolean? = null,
    @SerialName("nozzle_id") val nozzleId: Int? = null,
)

@Serializable
data class BambuddyFilamentRequirementsDto(
    val filename: String? = null,
    @SerialName("plate_id") val plateId: Int? = null,
    val filaments: List<BambuddyRequiredFilamentDto> = emptyList(),
)

/** `POST /api/v1/queue/`: adds an archived print or a library file to the print queue. */
@Serializable
data class BambuddyQueueCreateBody(
    @SerialName("archive_id") val archiveId: Int? = null,
    @SerialName("library_file_id") val libraryFileId: Int? = null,
    @SerialName("printer_id") val printerId: Int,
    @SerialName("ams_mapping") val amsMapping: List<Int>? = null,
    @SerialName("plate_id") val plateId: Int? = null,
    @SerialName("manual_start") val manualStart: Boolean,
    @SerialName("insert_at_top") val insertAtTop: Boolean,
    @SerialName("use_ams") val useAms: Boolean,
)
