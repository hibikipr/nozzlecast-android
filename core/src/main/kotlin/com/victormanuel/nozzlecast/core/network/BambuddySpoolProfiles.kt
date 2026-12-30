package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// DTOs for the spool Printers section (iOS PRs 208, 209, 212, 214, 217).

/** `GET {inventory}/spools/{id}/k-profiles`: a K profile for one hotend of one printer. */
@Serializable
data class BambuddySpoolKProfileDto(
    @SerialName("printer_id") val printerId: Int,
    val extruder: Int? = null,
    @SerialName("nozzle_diameter") val nozzleDiameter: String? = null,
    @SerialName("nozzle_type") val nozzleType: String? = null,
    @SerialName("k_value") val kValue: Double,
    val name: String? = null,
    @SerialName("cali_idx") val caliIdx: Int? = null,
)

/** `GET {inventory}/spools/{id}/filament-presets`. An empty nozzle diameter means any nozzle of that model. */
@Serializable
data class BambuddySpoolPresetDto(
    @SerialName("printer_model") val printerModel: String,
    @SerialName("nozzle_diameter") val nozzleDiameter: String? = null,
    @SerialName("slicer_filament") val slicerFilament: String? = null,
    @SerialName("slicer_filament_name") val slicerFilamentName: String? = null,
)

/** One row of `PUT {inventory}/spools/{id}/filament-presets`, which replaces the spool's whole set. */
@Serializable
data class BambuddySpoolPresetWriteDto(
    @SerialName("printer_model") val printerModel: String,
    @SerialName("nozzle_diameter") val nozzleDiameter: String,
    @SerialName("slicer_filament") val slicerFilament: String?,
    @SerialName("slicer_filament_name") val slicerFilamentName: String?,
)

/** `GET /cloud/settings` (filament slot only). 401 when the server isn't signed in to Bambu Cloud. */
@Serializable
data class BambuddyCloudSettingsDto(val filament: List<Preset>? = null) {
    @Serializable
    data class Preset(
        @SerialName("setting_id") val settingId: String,
        val name: String,
        @SerialName("is_custom") val isCustom: Boolean? = null,
        @SerialName("filament_id") val filamentId: String? = null,
    )
}

/** `GET /local-presets/` (filament slot only). */
@Serializable
data class BambuddyLocalPresetsDto(val filament: List<Preset>? = null) {
    @Serializable
    data class Preset(val id: Int, val name: String)
}

/** `GET /cloud/builtin-filaments`. */
@Serializable
data class BambuddyBuiltinFilamentDto(
    @SerialName("filament_id") val filamentId: String,
    val name: String,
)
