package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `GET /api/v1/queue/todo` (Bambuddy 1.4+): what the waiting queue needs a person for, grouped by printer. */
@Serializable
data class BambuddyQueueTodoJobDto(
    val id: Int,
    val name: String = "",
    @SerialName("can_start") val canStart: Boolean? = null,
)

@Serializable
data class BambuddyQueueTodoFilamentDto(
    val type: String = "",
    val color: String? = null,
    @SerialName("color_name") val colorName: String? = null,
    @SerialName("no_stock") val noStock: Boolean? = null,
    val nozzle: Int? = null,
    val short: Boolean? = null,
    @SerialName("required_grams") val requiredGrams: Double? = null,
)

@Serializable
data class BambuddyQueueTodoEntryDto(
    val kind: String,
    val jobs: List<BambuddyQueueTodoJobDto> = emptyList(),
    val filaments: List<BambuddyQueueTodoFilamentDto>? = null,
    val detail: String? = null,
)

@Serializable
data class BambuddyQueueTodoGroupDto(
    @SerialName("printer_id") val printerId: Int? = null,
    @SerialName("printer_name") val printerName: String = "",
    @SerialName("target_model") val targetModel: String? = null,
    val entries: List<BambuddyQueueTodoEntryDto> = emptyList(),
)

@Serializable
data class BambuddyQueueTodoResponseDto(
    val count: Int = 0,
    val groups: List<BambuddyQueueTodoGroupDto> = emptyList(),
)
