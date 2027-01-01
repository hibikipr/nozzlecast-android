@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

val NozzleCastJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    isLenient = false
}

@Serializable
data class BambuddyAuthMeDto(
    val username: String,
    val permissions: List<String>,
)

@Serializable
data class BambuddyWebSocketTokenDto(
    val token: String,
)

@Serializable
data class BambuddyPrinterDto(
    val id: Int,
    val name: String,
    val model: String,
    /** PrintBuddy's printer provider ("bambu", "moonraker", ...). Bambuddy omits it; null means Bambu. */
    val provider: String? = null,
)

@Serializable
data class BambuddyTemperaturesDto(
    val bed: Double? = null,
    @SerialName("bed_target") val bedTarget: Double? = null,
    val nozzle: Double? = null,
    @SerialName("nozzle_target") val nozzleTarget: Double? = null,
    @SerialName("nozzle_2") val nozzle2: Double? = null,
    @SerialName("nozzle_2_target") val nozzle2Target: Double? = null,
    val chamber: Double? = null,
    @SerialName("chamber_target") val chamberTarget: Double? = null,
)

@Serializable
data class BambuddyTrayDto(
    val id: Int,
    @SerialName("tray_color") val trayColor: String? = null,
    @SerialName("tray_type") val trayType: String? = null,
    @SerialName("tray_sub_brands") val traySubBrands: String? = null,
    val remain: Int? = null,
    val exists: Boolean? = null,
)

@Serializable
data class BambuddyAmsUnitDto(
    val id: Int,
    val tray: List<BambuddyTrayDto>,
    @SerialName("is_ams_ht") val isAmsHt: Boolean? = null,
    val humidity: Int? = null,
    val temp: Double? = null,
    @SerialName("dry_status") val dryStatus: Int? = null,
    @SerialName("dry_target_temp") val dryTargetTemp: Int? = null,
    @SerialName("dry_filament") val dryFilament: String? = null,
    @SerialName("ams_type") val amsType: Int? = null,
)

@Serializable
data class BambuddyHmsErrorDto(
    val severity: Int,
    @SerialName("full_code") val fullCode: String,
    val description: String? = null,
)

@Serializable
data class BambuddyNozzleDto(
    @SerialName("nozzle_type") val nozzleType: String,
    @SerialName("nozzle_diameter") val nozzleDiameter: String,
)

@Serializable
data class BambuddyNozzleRackSlotDto(
    val id: Int,
    @SerialName("nozzle_diameter") val nozzleDiameter: String,
    @SerialName("max_temp") val maxTemp: Int,
    @SerialName("serial_number") val serialNumber: String,
    @SerialName("filament_color") val filamentColor: String,
)

/**
 * One tool of a multi-tool Klipper printer (PrintBuddy's `tool_slots`, e.g. a Snapmaker U1). Every
 * field but the id is optional: the server builds them from whatever sensors the machine has.
 */
@Serializable
data class BambuddyToolSlotDto(
    val id: Int,
    @SerialName("nozzle_diameter") val nozzleDiameter: String? = null,
    val active: Boolean? = null,
    @SerialName("filament_present") val filamentPresent: Boolean? = null,
    val docked: Boolean? = null,
)

/** An archived print as `GET /archives/` lists it, newest first: only what choosing its thumbnail needs. */
@Serializable
data class BambuddyArchiveSummaryDto(
    val id: Int,
    val filename: String? = null,
    @SerialName("print_name") val printName: String? = null,
    @SerialName("thumbnail_path") val thumbnailPath: String? = null,
)

@Serializable
data class BambuddyStatusDto(
    val id: Int = 0,
    val name: String = "",
    val connected: Boolean,
    val state: String,
    @SerialName("subtask_name") val subtaskName: String? = null,
    val progress: Double? = null,
    @SerialName("remaining_time") val remainingTime: Int? = null,
    @SerialName("layer_num") val layerNum: Int? = null,
    @SerialName("total_layers") val totalLayers: Int? = null,
    val temperatures: BambuddyTemperaturesDto? = null,
    val ams: List<BambuddyAmsUnitDto>? = null,
    @SerialName("vt_tray") val vtTray: List<BambuddyTrayDto>? = null,
    @SerialName("wifi_signal") val wifiSignal: Int? = null,
    @SerialName("door_open") val doorOpen: Boolean? = null,
    @SerialName("firmware_version") val firmwareVersion: String? = null,
    @SerialName("developer_mode") val developerMode: Boolean? = null,
    @SerialName("hms_errors") val hmsErrors: List<BambuddyHmsErrorDto>? = null,
    val nozzles: List<BambuddyNozzleDto>? = null,
    @SerialName("nozzle_rack") val nozzleRack: List<BambuddyNozzleRackSlotDto>? = null,
    /** PrintBuddy only, and only for a Klipper machine with more than one extruder. */
    @SerialName("tool_slots") val toolSlots: List<BambuddyToolSlotDto>? = null,
    @SerialName("ams_switch_inlet") val amsSwitchInlet: Map<String, String>? = null,
    @SerialName("cooling_fan_speed") val coolingFanSpeed: Int? = null,
    @SerialName("big_fan1_speed") val bigFan1Speed: Int? = null,
    @SerialName("big_fan2_speed") val bigFan2Speed: Int? = null,
    @SerialName("chamber_light") val chamberLight: Boolean? = null,
    @SerialName("awaiting_plate_clear") val awaitingPlateClear: Boolean? = null,
    @SerialName("tray_now") val trayNow: Int? = null,
    @SerialName("stg_cur_name") val stgCurName: String? = null,
    /** 1 Silent, 2 Standard, 3 Sport, 4 Ludicrous. */
    @SerialName("speed_level") val speedLevel: Int? = null,
    @SerialName("allow_skip_parts") val allowSkipParts: Boolean? = null,
    @SerialName("printable_objects_count") val printableObjectsCount: Int? = null,
)

@Serializable
data class BambuddyMaintenanceItemDto(
    val id: Int,
    @SerialName("maintenance_type_name") val maintenanceTypeName: String,
    @SerialName("maintenance_type_icon") val maintenanceTypeIcon: String? = null,
    @SerialName("maintenance_type_wiki_url") val maintenanceTypeWikiUrl: String? = null,
    val enabled: Boolean,
    @SerialName("interval_hours") val intervalHours: Double,
    @SerialName("interval_type") val intervalType: String,
    @SerialName("hours_since_maintenance") val hoursSinceMaintenance: Double,
    @SerialName("hours_until_due") val hoursUntilDue: Double,
    @SerialName("days_since_maintenance") val daysSinceMaintenance: Double? = null,
    @SerialName("days_until_due") val daysUntilDue: Double? = null,
    @SerialName("is_due") val isDue: Boolean,
    @SerialName("is_warning") val isWarning: Boolean,
    @SerialName("last_performed_at") val lastPerformedAt: String? = null,
)

@Serializable
data class BambuddyMaintenanceSummaryDto(
    @SerialName("total_print_hours") val totalPrintHours: Double,
    @SerialName("due_count") val dueCount: Int,
    @SerialName("warning_count") val warningCount: Int,
    @SerialName("maintenance_items") val maintenanceItems: List<BambuddyMaintenanceItemDto>? = null,
)

@Serializable
data class BambuddySmartPlugSummaryDto(
    val id: Int,
    val name: String,
)

@Serializable
data class BambuddySmartPlugEnergyDto(
    val power: Double? = null,
)

@Serializable
data class BambuddySmartPlugStatusDto(
    val state: String? = null,
    val reachable: Boolean,
    val energy: BambuddySmartPlugEnergyDto? = null,
)

@Serializable
data class BambuddyObicoStatusDto(
    val enabled: Boolean,
    @SerialName("per_printer") val perPrinter: Map<String, JsonElement> = emptyMap(),
    @SerialName("last_error") val lastError: String? = null,
)

@Serializable
data class BambuddySpoolSupplierDto(
    @SerialName("supplier_id") val supplierId: Int,
    @SerialName("supplier_name") val supplierName: String,
    @SerialName("supplier_article_number") val supplierArticleNumber: String? = null,
    @SerialName("quoted_price_per_kg") val quotedPricePerKg: Double? = null,
    @SerialName("is_purchase_source") val isPurchaseSource: Boolean? = null,
)

@Serializable
data class BambuddySpoolDto(
    val id: Int,
    val material: String,
    val subtype: String? = null,
    @SerialName("color_name") val colorName: String? = null,
    val rgba: String? = null,
    val brand: String? = null,
    @SerialName("label_weight") val labelWeight: Int? = null,
    @SerialName("weight_used") val weightUsed: Double? = null,
    @SerialName("core_weight") val coreWeight: Int? = null,
    @SerialName("location_id") val locationId: Int? = null,
    @SerialName("archived_at") val archivedAt: String? = null,
    @SerialName("storage_location") val storageLocation: String? = null,
    @SerialName("color_name_is_synthesized") val colorNameIsSynthesized: Boolean? = null,
    @SerialName("slicer_filament") val slicerFilament: String? = null,
    @SerialName("nozzle_temp_min") val nozzleTempMin: Int? = null,
    @SerialName("nozzle_temp_max") val nozzleTempMax: Int? = null,
    @SerialName("cost_per_kg") val costPerKg: Double? = null,
    val category: String? = null,
    val note: String? = null,
    @SerialName("extra_colors") val extraColors: String? = null,
    @SerialName("effect_type") val effectType: String? = null,
    @SerialName("low_stock_threshold_pct") val lowStockThresholdPct: Int? = null,
    @SerialName("material_number") val materialNumber: String? = null,
    @SerialName("last_used") val lastUsed: String? = null,
    val suppliers: List<BambuddySpoolSupplierDto>? = null,
    @SerialName("tag_uid") val tagUid: String? = null,
    @SerialName("tray_uuid") val trayUuid: String? = null,
)

@Serializable
data class BambuddySpoolUsageDto(
    val id: Int,
    @SerialName("printer_id") val printerId: Int? = null,
    @SerialName("print_name") val printName: String? = null,
    @SerialName("weight_used") val weightUsed: Double,
    @SerialName("percent_used") val percentUsed: Int? = null,
    val status: String,
    val cost: Double? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class BambuddyShoppingListItemDto(
    val id: Int,
    val material: String,
    val subtype: String? = null,
    val brand: String? = null,
    @SerialName("color_name") val colorName: String? = null,
    @SerialName("quantity_spools") val quantitySpools: Int,
    val note: String? = null,
    val status: String,
    @SerialName("purchased_at") val purchasedAt: String? = null,
    @SerialName("added_at") val addedAt: String? = null,
)

@Serializable
data class ShoppingListItemCreateBody(
    val material: String,
    val subtype: String? = null,
    val brand: String? = null,
    @SerialName("color_name") val colorName: String? = null,
    @SerialName("quantity_spools") val quantitySpools: Int,
)

@Serializable
internal data class ShoppingListStatusBody(
    val status: String,
)

/**
 * Partial update for a spool — only non-null fields are serialized.
 * An empty string for [effectType] clears it on Bambuddy.
 */
@Serializable
data class BambuddySpoolUpdateBody(
    val material: String? = null,
    val subtype: String? = null,
    @SerialName("color_name") val colorName: String? = null,
    val rgba: String? = null,
    @SerialName("extra_colors") val extraColors: String? = null,
    @SerialName("effect_type") val effectType: String? = null,
    val brand: String? = null,
    @SerialName("label_weight") val labelWeight: Int? = null,
    @SerialName("weight_used") val weightUsed: Double? = null,
    @SerialName("slicer_filament") val slicerFilament: String? = null,
    @SerialName("nozzle_temp_min") val nozzleTempMin: Int? = null,
    @SerialName("nozzle_temp_max") val nozzleTempMax: Int? = null,
    @SerialName("cost_per_kg") val costPerKg: Double? = null,
    val category: String? = null,
    val note: String? = null,
)

@Serializable
data class BambuddyAssignmentDto(
    val id: Int,
    @SerialName("spool_id") val spoolId: Int,
    @SerialName("printer_id") val printerId: Int,
    @SerialName("printer_name") val printerName: String? = null,
    @SerialName("ams_id") val amsId: Int,
    @SerialName("tray_id") val trayId: Int,
    val spool: BambuddySpoolDto? = null,
)

@Serializable
data class BambuddyLocationDto(
    val id: Int,
    val name: String,
    /** Nested storage trees (Bambuddy 1.4.2+). */
    @SerialName("parent_id") val parentId: Int? = null,
    /** Pre-formatted path such as `Garage / Rack 1 / Shelf 2`. */
    val path: String? = null,
    @SerialName("spool_count") val spoolCount: Int? = null,
    @SerialName("max_spools") val maxSpools: Int? = null,
)

@Serializable
data class BambuddyNotificationProviderConfigDto(
    val server: String? = null,
    val topic: String? = null,
    @SerialName("auth_token") val authToken: String? = null,
)

@Serializable
data class BambuddyNotificationProviderDto(
    val id: Int,
    val name: String,
    @SerialName("provider_type") val providerType: String,
    val enabled: Boolean,
    val config: BambuddyNotificationProviderConfigDto,
)

@Serializable
data class BambuddySpoolmanStatusDto(
    val enabled: Boolean,
    val connected: Boolean,
)

@Serializable
internal data class SpoolmanSlotAssignmentDto(
    @SerialName("printer_id") val printerId: Int,
    @SerialName("printer_name") val printerName: String? = null,
    @SerialName("ams_id") val amsId: Int,
    @SerialName("tray_id") val trayId: Int,
    @SerialName("spoolman_spool_id") val spoolmanSpoolId: Int,
)

@Serializable
internal data class SpoolmanSlotAssignBody(
    @SerialName("spoolman_spool_id") val spoolmanSpoolId: Int,
    @SerialName("printer_id") val printerId: Int,
    @SerialName("ams_id") val amsId: Int,
    @SerialName("tray_id") val trayId: Int,
)

@Serializable
internal data class AssignmentCreateBody(
    @SerialName("spool_id") val spoolId: Int,
    @SerialName("printer_id") val printerId: Int,
    @SerialName("ams_id") val amsId: Int,
    @SerialName("tray_id") val trayId: Int,
)

@Serializable
internal data class SpoolCreateBody(
    val material: String,
    @SerialName("color_name") val colorName: String? = null,
    val rgba: String? = null,
    val brand: String? = null,
    @SerialName("label_weight") val labelWeight: Int,
    @SerialName("weight_used") val weightUsed: Double? = null,
    val subtype: String? = null,
    @SerialName("extra_colors") val extraColors: String? = null,
    @SerialName("effect_type") val effectType: String? = null,
    @SerialName("core_weight") val coreWeight: Int? = null,
    @SerialName("core_weight_catalog_id") val coreWeightCatalogId: Int? = null,
    @SerialName("slicer_filament") val slicerFilament: String? = null,
    @SerialName("slicer_filament_name") val slicerFilamentName: String? = null,
    @SerialName("nozzle_temp_min") val nozzleTempMin: Int? = null,
    @SerialName("nozzle_temp_max") val nozzleTempMax: Int? = null,
)

data class SpoolCreateExtras(
    val rgba: String? = null,
    val subtype: String? = null,
    val extraColors: String? = null,
    val effectType: String? = null,
    val coreWeight: Int? = null,
    val coreWeightCatalogId: Int? = null,
    val slicerFilament: String? = null,
    val slicerFilamentName: String? = null,
    val nozzleTempMin: Int? = null,
    val nozzleTempMax: Int? = null,
    /** Filament already gone from a weighed-in spool; built-in inventory only. */
    val weightUsed: Double? = null,
)

@Serializable
data class BambuddyNotificationLogDto(
    val id: Int,
    @SerialName("event_type") val eventType: String,
    val title: String,
    val message: String,
    val success: Boolean,
    @SerialName("printer_id") val printerId: Int? = null,
    @SerialName("printer_name") val printerName: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class BambuddyQueueItemDto(
    val id: Int,
    @SerialName("printer_id") val printerId: Int? = null,
    @SerialName("printer_name") val printerName: String? = null,
    @SerialName("target_model") val targetModel: String? = null,
    /** Other models of the same G-code family the job may also run on (Bambuddy 1.4.1). Absent on older servers. */
    @SerialName("extra_target_models") val extraTargetModels: List<String>? = null,
    @SerialName("archive_id") val archiveId: Int? = null,
    @SerialName("library_file_id") val libraryFileId: Int? = null,
    @SerialName("archive_name") val archiveName: String? = null,
    @SerialName("library_file_name") val libraryFileName: String? = null,
    val position: Int,
    val status: String,
    @SerialName("manual_start") val manualStart: Boolean,
    @SerialName("scheduled_time") val scheduledTime: String? = null,
    @SerialName("waiting_reason") val waitingReason: String? = null,
    @SerialName("print_time_seconds") val printTimeSeconds: Int? = null,
    @SerialName("filament_used_grams") val filamentUsedGrams: Double? = null,
    @SerialName("filament_type") val filamentType: String? = null,
    @SerialName("filament_color") val filamentColor: String? = null,
    @SerialName("confirm_outcome") val confirmOutcome: Boolean? = null,
    @SerialName("error_message") val errorMessage: String? = null,
    val label: String? = null,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    /** Who queued the job, when the server has users. */
    @SerialName("created_by_username") val createdByUsername: String? = null,
)

@Serializable
data class BambuddyPrintLogEntryDto(
    val id: Int,
    @SerialName("archive_id") val archiveId: Int? = null,
    @SerialName("print_name") val printName: String? = null,
    @SerialName("printer_name") val printerName: String? = null,
    @SerialName("printer_id") val printerId: Int? = null,
    val status: String,
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("filament_type") val filamentType: String? = null,
    @SerialName("filament_color") val filamentColor: String? = null,
    @SerialName("filament_used_grams") val filamentUsedGrams: Double? = null,
    val cost: Double? = null,
    @SerialName("failure_reason") val failureReason: String? = null,
    @SerialName("user_verdict") val userVerdict: String? = null,
    @SerialName("thumbnail_path") val thumbnailPath: String? = null,
    /** 1-indexed plate inside a multi-plate 3MF. */
    @SerialName("plate_id") val plateId: Int? = null,
    /** Relative path to this run's archived timelapse video, when present. */
    @SerialName("timelapse_path") val timelapsePath: String? = null,
    /** The queue job that started this print (Bambuddy 1.4.1+); null when not queued or on older servers. */
    @SerialName("queue_item_id") val queueItemId: Int? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class BambuddyPrintLogPageDto(
    val items: List<BambuddyPrintLogEntryDto>,
    val total: Int,
    @SerialName("deleted_archive_ids") val deletedArchiveIds: List<Int>? = null,
) {
    val ratesEachPrint: Boolean
        get() = deletedArchiveIds != null
}

@Serializable
internal data class QueueReorderBody(
    val items: List<Item>,
) {
    @Serializable
    data class Item(
        val id: Int,
        val position: Int,
    )
}

@Serializable
internal data class LowStockThresholdResponse(
    @SerialName("low_stock_threshold") val lowStockThreshold: Double? = null,
    /** ISO 4217 code of the currency the server's cost settings use (default "USD"). */
    val currency: String? = null,
)

@Serializable
internal data class ColorCatalogResponse(
    val colors: Map<String, String>,
)

@Serializable
internal data class ColorNameResponse(
    @SerialName("color_name") val colorName: String? = null,
)

@Serializable
internal data class StreamTokenResponse(
    val token: String,
)

@Serializable
internal data class SpoolTagLinkBody(
    @SerialName("tag_uid") val tagUid: String,
    @SerialName("tray_uuid") val trayUuid: String? = null,
    @SerialName("tag_type") val tagType: String? = null,
    @SerialName("data_origin") val dataOrigin: String? = null,
)

enum class TagLinkOrigin(val rawValue: String) {
    NEW_SPOOL("spoolbuddy"),
    EXISTING_SPOOL("nfc_link"),
}

/** `GET /printers/{id}/ams/{ams}/drying-plan`: the server's suggestion; `temp` is null when no loaded tray has settings. */
@Serializable
data class BambuddyDryingPlanDto(
    val dryer: String? = null,
    val printing: Boolean? = null,
    val temp: Int? = null,
    val hours: Int? = null,
    val filament: String? = null,
)
