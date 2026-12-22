package com.victormanuel.nozzlecast.core.scan

import kotlin.math.sqrt

/** One AMS tray as the slot suggestion sees it: what the printer reports in it, and which spool is assigned. */
data class SlotCandidate(
    val printerId: String,
    val amsIndex: Int,
    val trayIndex: Int,
    val isLoaded: Boolean,
    val assignedSpoolId: String?,
    val materialLabel: String?,
    /** "#RRGGBB", "RRGGBB" or "RRGGBBAA" (Bambu's tray colour carries alpha). */
    val colorHex: String?,
)

/**
 * Which AMS slot a scanned spool was probably just loaded into: a tray the printer reports loaded but
 * that no inventory spool is assigned to, with the same material family and a close colour. A
 * suggestion only; the user still confirms, because assigning makes Bambuddy push filament settings
 * to that slot.
 */
object SlotSuggestion {
    /**
     * Euclidean RGB distance still treated as the same colour. 60 (of ~441) absorbs the gap between
     * Bambu's catalog hex and what an AMS reads off a tag (#515151 vs #555555 is ~7) while keeping
     * neighbours like dark gray and black (~140) apart.
     */
    const val COLOR_THRESHOLD = 60.0

    fun rank(
        candidates: List<SlotCandidate>,
        spoolMaterial: String,
        spoolColorHex: String,
        sameFamily: (String, String) -> Boolean,
    ): List<SlotCandidate> = candidates
        .mapNotNull { candidate ->
            if (!candidate.isLoaded || candidate.assignedSpoolId != null) return@mapNotNull null
            val material = candidate.materialLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (!sameFamily(material, spoolMaterial)) return@mapNotNull null
            val distance = colorDistance(candidate.colorHex ?: return@mapNotNull null, spoolColorHex)
                ?: return@mapNotNull null
            if (distance > COLOR_THRESHOLD) return@mapNotNull null
            candidate to distance
        }
        .sortedWith(
            compareBy<Pair<SlotCandidate, Double>> { it.second }
                .thenBy { it.first.printerId }
                .thenBy { it.first.amsIndex }
                .thenBy { it.first.trayIndex },
        )
        .map { it.first }

    /** Euclidean distance between two colours in RGB (alpha ignored); null if either can't be read. */
    fun colorDistance(a: String, b: String): Double? {
        val ca = rgb(a) ?: return null
        val cb = rgb(b) ?: return null
        val dr = ca[0] - cb[0]
        val dg = ca[1] - cb[1]
        val db = ca[2] - cb[2]
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private fun rgb(hex: String): DoubleArray? {
        val digits = hex.trim().removePrefix("#")
        if (digits.length != 6 && digits.length != 8) return null
        val value = digits.take(6).toIntOrNull(16) ?: return null
        return doubleArrayOf(((value shr 16) and 0xFF).toDouble(), ((value shr 8) and 0xFF).toDouble(), (value and 0xFF).toDouble())
    }
}
