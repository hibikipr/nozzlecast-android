package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyQueueTodoGroupDto
import com.victormanuel.nozzlecast.core.network.BambuddyQueueTodoResponseDto

/** The "Needs action" list on the Queue segment (Bambuddy 1.4+). */
data class QueueTodoJob(val id: Int, val name: String, val canStart: Boolean)

data class QueueTodoFilament(
    val type: String,
    val colorHex: String?,
    val colorName: String?,
    val noStock: Boolean,
    val isShort: Boolean,
    val requiredGrams: Double?,
    val nozzle: Int?,
) {
    val id: String get() = "$type|${colorHex.orEmpty()}|${nozzle ?: -1}|$isShort"
}

enum class QueueTodoKind(val raw: String, val isWarning: Boolean) {
    PLATE_CLEAR("plate_clear", false),
    PLATE_CHANGER_EMPTY("plate_changer_empty", false),
    NO_SD_CARD("no_sd_card", true),
    LOAD_FILAMENT("load_filament", false),
    START_STAGED("start_staged", false),
    SENSOR_INTERLOCK("sensor_interlock", true),
    POWER_ON_FAILED("power_on_failed", true),
    LAST_PRINT_FAILED("last_print_failed", true),
    RESTORE_FILE("restore_file", true),
    OTHER("", false),
    ;

    companion object {
        fun from(raw: String): QueueTodoKind =
            entries.firstOrNull { it != OTHER && it.raw == raw.lowercase() } ?: OTHER
    }
}

data class QueueTodoEntry(
    val kind: QueueTodoKind,
    /** The server's own key, shown humanized for kinds this app doesn't know. */
    val rawKind: String,
    val jobs: List<QueueTodoJob>,
    val filaments: List<QueueTodoFilament>,
    val detail: String?,
) {
    val id: String get() = "$rawKind|${jobs.joinToString(",") { it.id.toString() }}"
    val fallbackTitle: String
        get() = rawKind.replace('_', ' ').split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}

data class QueueTodoGroup(
    /** Local printer id (`bb-<n>`) when pinned to one printer. */
    val printerId: String?,
    val printerName: String,
    val targetModel: String?,
    val entries: List<QueueTodoEntry>,
) {
    val id: String get() = printerId ?: "model-${targetModel ?: printerName}"
}

object QueueTodoMapper {
    fun mapGroup(dto: BambuddyQueueTodoGroupDto): QueueTodoGroup = QueueTodoGroup(
        printerId = dto.printerId?.let { "bb-$it" },
        printerName = dto.printerName,
        targetModel = dto.targetModel,
        entries = dto.entries.map { e ->
            QueueTodoEntry(
                kind = QueueTodoKind.from(e.kind),
                rawKind = e.kind,
                jobs = e.jobs.map { QueueTodoJob(it.id, it.name, it.canStart ?: false) },
                filaments = (e.filaments ?: emptyList()).map { f ->
                    QueueTodoFilament(
                        type = f.type,
                        colorHex = f.color?.trim()?.takeIf { it.isNotEmpty() },
                        colorName = f.colorName?.trim()?.takeIf { it.isNotEmpty() },
                        noStock = f.noStock ?: false,
                        isShort = f.short ?: false,
                        requiredGrams = f.requiredGrams,
                        nozzle = f.nozzle,
                    )
                },
                detail = e.detail?.trim()?.takeIf { it.isNotEmpty() },
            )
        },
    )

    fun mapResponse(dto: BambuddyQueueTodoResponseDto): Pair<List<QueueTodoGroup>, Int> =
        dto.groups.map(::mapGroup) to dto.count
}
