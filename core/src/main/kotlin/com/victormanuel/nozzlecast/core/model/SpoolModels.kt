package com.victormanuel.nozzlecast.core.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class FilamentMaterial(val rawValue: String) {
    PLA("PLA"),
    PETG("PETG"),
    ABS("ABS"),
    TPU("TPU"),
    ;

    val id: String
        get() = rawValue
}

/**
 * Bambu-style material names put the base material first and any variant after it ("PLA Matte",
 * "PLA-CF", "PETG HF"), while printers report the plain base ("PLA") for an AMS tray. The family
 * is that first token split on spaces or hyphens, so "Support for PLA" does not count as PLA.
 */
object MaterialFamily {
    fun of(material: String): String? =
        material.split(' ', '-')
            .firstOrNull { it.isNotEmpty() }
            ?.uppercase(Locale.ROOT)

    fun same(a: String, b: String): Boolean {
        val fa = of(a) ?: return false
        val fb = of(b) ?: return false
        return fa == fb
    }

    private fun materialTokenRegex(material: String): Regex? {
        val trimmed = material.trim()
        if (trimmed.isEmpty()) return null
        val pattern = "(?<![A-Za-z0-9])" + Regex.escape(trimmed) + "(?![A-Za-z0-9])"
        return Regex(pattern, RegexOption.IGNORE_CASE)
    }

    fun strippingMaterialToken(material: String, from: String): String {
        val regex = materialTokenRegex(material) ?: return from
        return regex.replace(from, "")
    }

    fun containsMaterialToken(material: String, inText: String): Boolean {
        val regex = materialTokenRegex(material) ?: return false
        return regex.containsMatchIn(inText)
    }
}

sealed interface SpoolLocation {
    data class Ams(val printerId: String, val amsIndex: Int, val trayIndex: Int) : SpoolLocation
    data class Storage(val name: String? = null) : SpoolLocation
}

data class SpoolSupplier(
    val name: String,
    val articleNumber: String? = null,
    val pricePerKg: Double? = null,
    val isPurchaseSource: Boolean = false,
)

data class SpoolUsageRecord(
    val id: Int,
    val printName: String,
    val printerName: String? = null,
    val grams: Double,
    val cost: Double? = null,
    val date: Instant? = null,
    val outcome: PrintRecord.Outcome,
)

data class Spool(
    val id: String,
    val material: String,
    val colorName: String,
    val colorHex: String,
    val colorAlpha: Double = 1.0,
    val extraColorHexes: List<String> = emptyList(),
    val brand: String,
    val remainingPercent: Int,
    val netWeightGrams: Int,
    val location: SpoolLocation,
    /** Bambuddy's numeric location id for nested-location filtering (null in an AMS or when unmapped). */
    val storageLocationId: Int? = null,
    val subtype: String? = null,
    val effectType: String? = null,
    val slicerFilamentId: String? = null,
    val nozzleTempMin: Int? = null,
    val nozzleTempMax: Int? = null,
    val costPerKg: Double? = null,
    val category: String? = null,
    val note: String? = null,
    val archivedAt: Instant? = null,
    val archivedDateIsKnown: Boolean = true,
    val isLowStock: Boolean = false,
    val materialNumber: String? = null,
    val suppliers: List<SpoolSupplier> = emptyList(),
    val lastUsedAt: Instant? = null,
    val tagUid: String? = null,
    val trayUuid: String? = null,
    /** Empty spool weight from Bambuddy; null when the server does not report one (Spoolman). */
    val coreWeightGrams: Int? = null,
    /** Bambuddy's exact `weight_used`; [remainingPercent] is the rounded view of it. */
    val usedWeightGrams: Double? = null,
) {
    val hasTag: Boolean
        get() = !tagUid.isNullOrEmpty() || !trayUuid.isNullOrEmpty()

    val materialWithSubtype: String
        get() {
            val trimmed = subtype?.trim()?.takeIf { it.isNotEmpty() } ?: return material
            if (MaterialFamily.containsMaterialToken(material, trimmed)) return trimmed
            return "$material $trimmed"
        }

    val isArchived: Boolean
        get() = archivedAt != null

    val remainingGrams: Int
        get() {
            val clamped = min(max(remainingPercent, 0), 100)
            return (max(0, netWeightGrams).toDouble() * clamped / 100.0).roundToInt()
        }

    /** Filament left to the gram-fraction Bambuddy stores, or null when usage is unknown. */
    val exactRemainingGrams: Double?
        get() = usedWeightGrams?.let { MeasuredWeight.remainingFromUsed(it, netWeightGrams) }

    fun locationCaption(
        printerName: (String) -> String?,
        amsUnitName: (String, Int) -> String? = { _, _ -> null },
        now: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (archivedAt != null) {
            if (!archivedDateIsKnown) return "Archived"
            val archivedDate = archivedAt.atZone(zoneId).toLocalDate()
            val currentYear = now.atZone(zoneId).year
            val pattern = if (archivedDate.year == currentYear) "MMM d" else "MMM d, yyyy"
            val formatted = DateTimeFormatter.ofPattern(pattern, Locale.US).format(archivedDate)
            return "Archived · $formatted"
        }
        return when (location) {
            is SpoolLocation.Storage -> {
                val trimmed = location.name?.trim()?.takeIf { it.isNotEmpty() }
                if (trimmed != null) "In storage · $trimmed" else "In storage"
            }

            is SpoolLocation.Ams -> {
                val name = printerName(location.printerId) ?: "Printer"
                val unitName = amsUnitName(location.printerId, location.amsIndex)
                    ?: AMSUnit.fallbackName(location.amsIndex)
                "$name · $unitName · Slot ${location.trayIndex + 1}"
            }
        }
    }
}

data class ShoppingListItem(
    val id: String,
    val bambuddyId: Int,
    val material: String,
    val subtype: String? = null,
    val brand: String? = null,
    val colorName: String? = null,
    val quantity: Int,
    val note: String? = null,
    val status: Status,
    val addedAt: Instant? = null,
) {
    enum class Status(val rawValue: String, val title: String) {
        PENDING("pending", "To Buy"),
        PURCHASED("purchased", "Ordered"),
        RECEIVED("received", "Received"),
        ;

        companion object {
            fun fromRaw(raw: String): Status =
                entries.firstOrNull { it.rawValue.equals(raw, ignoreCase = true) } ?: PENDING
        }
    }

    val title: String
        get() {
            val trimmedBrand = brand?.trim()?.takeIf { it.isNotEmpty() }
            val trimmedSubtype = subtype?.trim()?.takeIf { it.isNotEmpty() }
            val materialPart = if (trimmedSubtype != null) {
                if (MaterialFamily.containsMaterialToken(material, trimmedSubtype)) {
                    trimmedSubtype
                } else {
                    "$material $trimmedSubtype"
                }
            } else {
                material
            }
            val product = listOfNotNull(trimmedBrand, materialPart).joinToString(" ")
            val color = colorName?.trim()?.takeIf { it.isNotEmpty() } ?: return product
            return "$product · $color"
        }

    /**
     * Same material, brand, subtype, and color name (case-insensitive). Prevents duplicate adds.
     */
    fun describes(spool: Spool): Boolean {
        fun same(a: String?, b: String?): Boolean =
            (a ?: "").trim().equals((b ?: "").trim(), ignoreCase = true)

        val spoolBrand = if (spool.brand == "Unknown") null else spool.brand
        return same(material, spool.material) &&
            same(brand, spoolBrand) &&
            same(subtype, spool.subtype) &&
            same(colorName, spool.colorName)
    }
}

/**
 * The spool id a "#<number>" query asks for, or null for any other query. Bambuddy treats it as an exact
 * lookup, while a plain number still matches any id that contains it.
 */
fun exactSpoolIdQuery(query: String): String? {
    val trimmed = query.trim()
    if (trimmed.length < 2 || !trimmed.startsWith("#")) return null
    val digits = trimmed.substring(1)
    if (!digits.all { it in '0'..'9' }) return null
    return digits.toBigInteger().toString()
}

/**
 * Whether the spool matches an inventory search, over the same fields as Bambuddy's inventory search: id,
 * material, subtype, brand, colour name, note, slicer filament name, storage location, material number and
 * suppliers. Case-insensitive; an empty query matches. Effect type is searched too, as before.
 */
fun Spool.matchesSearch(rawQuery: String): Boolean {
    val query = rawQuery.trim()
    if (query.isEmpty()) return true
    exactSpoolIdQuery(query)?.let { return id == it }
    val storageName = (location as? SpoolLocation.Storage)?.name
    val fields = listOf(id, material, brand, colorName, subtype, effectType, note, slicerFilamentId, storageName, materialNumber)
    if (fields.any { it?.contains(query, ignoreCase = true) == true }) return true
    return suppliers.any { it.name.contains(query, ignoreCase = true) || it.articleNumber?.contains(query, ignoreCase = true) == true }
}
