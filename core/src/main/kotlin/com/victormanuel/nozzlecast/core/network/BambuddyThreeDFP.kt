package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.scan.FilamentDbFields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

// 3D Filament Profiles through Bambuddy (1.4.0+): `/api/v1/threedfp/*` (iOS PR 211). Each Bambuddy user
// connects their own 3DFP account in Bambuddy's web Settings; the token never reaches the app. The free
// plan allows 100 requests a month, so lookups run only after the open databases found nothing.

@Serializable
data class ThreeDFPFilamentDto(
    val id: Int,
    @SerialName("brand_name") val brandName: String? = null,
    val material: String? = null,
    @SerialName("material_type") val materialType: String? = null,
    val color: String? = null,
    val rgb: String? = null,
    val discontinued: Boolean? = null,
    @SerialName("nominal_weight") val nominalWeight: Double? = null,
    @SerialName("temp_min") val tempMin: Double? = null,
    @SerialName("temp_max") val tempMax: Double? = null,
)

@Serializable
internal data class ThreeDFPLookupResponse(val results: List<ThreeDFPFilamentDto> = emptyList())

/** Why a 3DFP lookup couldn't answer, in words for the review screen. */
enum class ThreeDFPLookupIssue(val message: String) {
    NOT_CONNECTED("No match in the open databases. Connect 3D Filament Profiles in Bambuddy's web Settings to look up more barcodes."),
    NEEDS_CLOUD_SCOPE("No match in the open databases. This API key needs Bambuddy's cloud access to use 3D Filament Profiles."),
    RATE_LIMITED("No match in the open databases, and this month's 3D Filament Profiles lookups are used up."),
    UNAVAILABLE("No match in the open databases, and 3D Filament Profiles couldn't be reached through Bambuddy."),
    ;

    companion object {
        /** Null means "not found / not offered": 404 is Bambuddy older than 1.4.0 (or PrintBuddy). */
        fun from(error: Throwable): ThreeDFPLookupIssue? {
            if (error !is BambuddyApiException.Http) return UNAVAILABLE
            return when (error.statusCode) {
                404, 405 -> null
                409 -> NOT_CONNECTED
                403 -> NEEDS_CLOUD_SCOPE
                429 -> RATE_LIMITED
                else -> UNAVAILABLE
            }
        }
    }
}

object ThreeDFPMapper {
    /** Picks the filament to use for a barcode: a current product over a discontinued one. */
    fun preferred(results: List<ThreeDFPFilamentDto>): ThreeDFPFilamentDto? =
        results.firstOrNull { it.discontinued != true } ?: results.firstOrNull()

    fun fields(dto: ThreeDFPFilamentDto): FilamentDbFields {
        fun clean(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() }
        val brand = clean(dto.brandName)
        val subtype = clean(dto.materialType)
        val colorName = clean(dto.color)
        val rgb = dto.rgb?.trim()?.trim('#')?.takeIf { it.length == 6 && it.all { c -> c.isLetterOrDigit() } }
        return FilamentDbFields(
            material = clean(dto.material),
            brand = brand,
            subtype = subtype,
            colorName = colorName,
            rgba = rgb?.uppercase(),
            labelWeight = dto.nominalWeight?.roundToInt()?.takeIf { it > 0 },
            nozzleTempMin = dto.tempMin?.roundToInt()?.takeIf { it > 0 },
            nozzleTempMax = dto.tempMax?.roundToInt()?.takeIf { it > 0 },
            title = listOfNotNull(brand, subtype, colorName).joinToString(" "),
        )
    }
}
