package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyRequiredFilamentDto
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Matches a 3MF's filament requirements against a printer's loaded trays, to pre-fill and encode
 * Bambuddy's `ams_mapping` array for `POST /api/v1/queue/`.
 */
object ReprintAmsMatcher {
    data class SlotOption(
        val globalId: Int,
        val label: String,
        val material: String,
        val colorHex: String?,
        val isExternal: Boolean,
    )

    /** Loaded trays; the label lambdas let the UI localize, `spoolById` resolves assigned spools. */
    fun loadedOptions(
        printer: Printer,
        spoolById: (String) -> Spool?,
        slotLabel: (unitLabel: String, slot: Int) -> String,
        externalLabel: (count: Int, trayIndex: Int) -> String,
    ): List<SlotOption> {
        val options = mutableListOf<SlotOption>()
        for (unit in printer.amsUnits) {
            val unitName = printer.amsUnitName(unit.index) ?: "AMS ${unit.index + 1}"
            for (tray in unit.trays.filter { it.isLoaded }) {
                val spool = tray.spoolId?.let(spoolById)
                options += SlotOption(
                    globalId = tray.globalId(isExternal = false),
                    label = if (unit.isHT) unitName else slotLabel(unitName, tray.trayIndex + 1),
                    material = spool?.material ?: tray.rawMaterialLabel.orEmpty(),
                    colorHex = spool?.colorHex ?: tray.rawColorHex,
                    isExternal = false,
                )
            }
        }
        for (tray in printer.externalTrays.filter { it.isLoaded }) {
            val spool = tray.spoolId?.let(spoolById)
            options += SlotOption(
                globalId = tray.globalId(isExternal = true),
                label = externalLabel(printer.externalTrays.size, tray.trayIndex),
                material = spool?.material ?: tray.rawMaterialLabel.orEmpty(),
                colorHex = spool?.colorHex ?: tray.rawColorHex,
                isExternal = true,
            )
        }
        return options
    }

    fun activeRequirements(requirements: List<BambuddyRequiredFilamentDto>): List<BambuddyRequiredFilamentDto> =
        requirements.filter { it.usedInPlate != false && it.slotId > 0 }.sortedBy { it.slotId }

    /** `slotId -> tray globalId`: prefers unused trays of the same material family, then the closest colour. */
    fun autoMap(requirements: List<BambuddyRequiredFilamentDto>, options: List<SlotOption>): Map<Int, Int> {
        val active = activeRequirements(requirements)
        if (active.isEmpty() || options.isEmpty()) return emptyMap()
        val used = mutableSetOf<Int>()
        val mapping = mutableMapOf<Int, Int>()
        for (req in active) {
            val chosen = options
                .filter { it.globalId !in used && sameMaterialFamily(it.material, req.type) }
                .minWithOrNull(
                    compareBy<SlotOption> { rgbDistance(it.colorHex, req.color) ?: Double.MAX_VALUE }.thenBy { it.globalId },
                ) ?: continue
            mapping[req.slotId] = chosen.globalId
            used += chosen.globalId
        }
        return mapping
    }

    /**
     * Bambuddy's 0-indexed `ams_mapping` (`position = slotId - 1`, `-1` for unmapped). Null when nothing is
     * chosen, so the server does its own matching.
     */
    fun buildAmsMapping(requirements: List<BambuddyRequiredFilamentDto>, selections: Map<Int, Int>): List<Int>? {
        val chosen = selections.filterKeys { it > 0 }
        if (chosen.isEmpty()) return null
        val maxSlot = maxOf(requirements.maxOfOrNull { it.slotId } ?: 0, chosen.keys.max())
        if (maxSlot <= 0) return null
        val array = MutableList(maxSlot) { -1 }
        chosen.forEach { (slot, global) -> array[slot - 1] = global }
        return array
    }

    fun sameMaterialFamily(a: String, b: String): Boolean {
        fun family(raw: String) = raw.trim().split(' ', '-').firstOrNull { it.isNotEmpty() }?.uppercase()
        val fa = family(a) ?: return false
        val fb = family(b) ?: return false
        return fa == fb
    }

    fun rgbDistance(hexA: String?, hexB: String?): Double? {
        val a = parseRgb(hexA) ?: return null
        val b = parseRgb(hexB) ?: return null
        val dr = a[0] - b[0]
        val dg = a[1] - b[1]
        val db = a[2] - b[2]
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private fun parseRgb(raw: String?): DoubleArray? {
        val cleaned = raw?.trim()?.replace("#", "") ?: return null
        if (cleaned.length < 6) return null
        val value = cleaned.take(6).toLongOrNull(16) ?: return null
        return doubleArrayOf(
            ((value shr 16) and 0xFF) / 255.0,
            ((value shr 8) and 0xFF) / 255.0,
            (value and 0xFF) / 255.0,
        )
    }
}
