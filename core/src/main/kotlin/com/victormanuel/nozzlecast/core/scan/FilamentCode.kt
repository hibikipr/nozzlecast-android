package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.network.SpoolCreateExtras
import kotlinx.serialization.Serializable

enum class FilamentCodeKind {
    GTIN,
    SKU,
}

@Serializable
data class FilamentDbFields(
    val material: String? = null,
    val brand: String? = null,
    val subtype: String? = null,
    val colorName: String? = null,
    val rgba: String? = null,
    val labelWeight: Int? = null,
    val nozzleTempMin: Int? = null,
    val nozzleTempMax: Int? = null,
    val title: String? = null,
    val effectType: String? = null,
    val extraColorHexes: List<String>? = null,
)

data class ScannedResult(
    val material: String,
    val colorName: String,
    val colorHex: String,
    val brand: String,
    val netWeightGrams: Int,
    val barcode: String? = null,
    val alsoMatches: String? = null,
    val subtype: String? = null,
    val effectType: String? = null,
    val extraColorHexes: List<String> = emptyList(),
    val nozzleTempMin: Int? = null,
    val nozzleTempMax: Int? = null,
    val matchedCode: String? = null,
    val matchedCodeIsSku: Boolean = false,
    val tagUid: String? = null,
    val trayUuid: String? = null,
    val slicerFilament: String? = null,
    val slicerFilamentName: String? = null,
    val coreWeight: Int? = null,
) {
    val createExtras: SpoolCreateExtras
        get() = SpoolCreateExtras(
            subtype = subtype?.trim()?.takeIf { it.isNotEmpty() },
            effectType = effectType?.takeIf { it.isNotEmpty() },
            extraColors = extraColorHexes.takeIf { it.isNotEmpty() }?.joinToString(","),
            coreWeight = coreWeight,
            slicerFilament = slicerFilament,
            slicerFilamentName = slicerFilamentName,
            nozzleTempMin = nozzleTempMin,
            nozzleTempMax = nozzleTempMax,
        )
}

object FilamentCode {
    private val labelledBarcodeRegex = Regex(
        """(?:EAN|UPC|GTIN|BARCODE)\s*[:#]?\s*(\d[\d\s-]{6,16}\d)""",
        RegexOption.IGNORE_CASE,
    )
    private val bareBarcodeRegex = Regex("""(?<!\d)(\d{8}|\d{12,14})(?!\d)""")

    fun canon(barcode: String): String {
        val digits = barcode.filter { it in '0'..'9' }
        val stripped = digits.dropWhile { it == '0' }
        return stripped.ifEmpty { "0" }
    }

    private fun gtinChecksumValid(digits: String): Boolean {
        if (digits.any { it !in '0'..'9' }) return false
        var sum = 0
        for ((index, ch) in digits.reversed().withIndex()) {
            val digit = ch.digitToInt()
            sum += if (index % 2 == 0) digit else digit * 3
        }
        return sum % 10 == 0
    }

    fun isValidGtin(digits: String): Boolean {
        if (digits.length !in 8..14 || digits.any { it !in '0'..'9' }) return false
        val padded = "0".repeat(14 - digits.length) + digits
        return gtinChecksumValid(padded)
    }

    fun classify(raw: String): Pair<String, FilamentCodeKind> {
        val trimmed = raw.trim()
        val isDigitSeparatorOnly = trimmed.isNotEmpty() && trimmed.all { it in '0'..'9' || it == ' ' || it == '-' }
        if (isDigitSeparatorOnly) {
            val digitsOnly = trimmed.filter { it in '0'..'9' }
            if (isValidGtin(digitsOnly)) {
                return canon(digitsOnly) to FilamentCodeKind.GTIN
            }
        }
        return trimmed.uppercase() to FilamentCodeKind.SKU
    }

    fun extractBarcode(text: String): String? {
        var labelledFallback: String? = null
        for (match in labelledBarcodeRegex.findAll(text)) {
            val digits = match.groupValues[1].filter { it in '0'..'9' }
            if (digits.length !in 8..14) continue
            if (isValidGtin(digits)) return digits
            if (labelledFallback == null) labelledFallback = digits
        }

        var bareFallback: String? = null
        for (match in bareBarcodeRegex.findAll(text)) {
            val digits = match.groupValues[1]
            if (isValidGtin(digits)) return digits
            if (bareFallback == null) bareFallback = digits
        }

        return labelledFallback ?: bareFallback
    }
}

object SpoolEffectOptions {
    val all: List<Pair<String, String>> = listOf(
        "" to "None",
        "sparkle" to "Sparkle",
        "wood" to "Wood",
        "marble" to "Marble",
        "glow" to "Glow",
        "matte" to "Matte",
        "silk" to "Silk",
        "galaxy" to "Galaxy",
        "rainbow" to "Rainbow",
        "metal" to "Metal",
        "translucent" to "Translucent",
        "gradient" to "Gradient",
        "dual-color" to "Dual Color",
        "tri-color" to "Tri Color",
        "multicolor" to "Multicolor",
    )
}

object BambuddyMaterials {
    val common: List<String> = listOf(
        "PLA", "PETG", "ABS", "TPU", "ASA", "PC", "PA", "PVA", "HIPS", "PA-CF", "PETG-CF", "PLA-CF",
    )

    val knownVariants: List<String> = listOf(
        "Basic", "Matte", "Silk", "Silk+", "Tough", "Tough+", "HF", "High Flow", "Engineering",
        "CF", "GF",
        "Galaxy", "Glow", "Marble", "Metal", "Rainbow", "Sparkle", "Wood",
        "Translucent", "Transparent", "Clear", "Lite", "Pro", "Plus", "Max",
        "Super", "Ultra", "Flex", "Soft", "Hard", "Strong", "Impact",
        "Heat Resistant", "UV Resistant", "ESD", "Conductive", "Magnetic",
        "Gradient", "Dual Color", "Tri Color", "Multicolor",
    )

    private val nylonNames = listOf("NYLON", "PA6", "PA12", "PA66")

    fun canonical(raw: String): String {
        val trimmed = raw.trim()
        val upper = trimmed.uppercase().replace(' ', '-')
        common.firstOrNull { it == upper }?.let { return it }
        if (upper in nylonNames) return "PA"
        if (nylonNames.any { upper == "$it-CF" }) return "PA-CF"
        return trimmed.take(50)
    }

    fun stripMaterialToken(material: String, fromText: String): String =
        MaterialFamily.strippingMaterialToken(material, fromText)
}
