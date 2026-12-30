package com.victormanuel.nozzlecast.core.model

// Kotlin port of the iOS app's SpoolPresetCatalog.swift.

/**
 * One filament preset a spool can be paired with for a printer model, from any of the three places
 * Bambuddy's own spool form reads. [code] is exactly what Bambuddy stores in `slicer_filament`: a cloud
 * preset's setting id, a local preset's numeric id as a string, or a built-in filament id.
 */
data class SpoolPresetOption(val code: String, val name: String, val source: Source) {
    enum class Source { CLOUD, LOCAL, BUILTIN }

    val id: String get() = "${source.name}/$code"
}

/** One stored per-printer-model preset row. [nozzleDiameter] is empty for "any nozzle of this model". */
data class SpoolModelPresetRow(
    val printerModel: String,
    val nozzleDiameter: String,
    val slicerFilament: String?,
    val slicerFilamentName: String?,
)

data class CloudPresetEntry(val settingId: String, val name: String, val filamentId: String?, val isCustom: Boolean)

object SpoolPresetCatalog {
    /** The nozzle sizes Bambuddy's spool form draws a preset row for on every printer model. */
    val standardNozzleDiameters = listOf("0.2", "0.4", "0.6", "0.8")

    /**
     * Merges the three sources like Bambuddy's spool form: every cloud and local preset is kept, and a
     * built-in filament is dropped when the cloud already lists it (by filament id or by the setting id
     * derived from it), so the same filament isn't offered twice.
     */
    fun options(
        cloud: List<CloudPresetEntry>,
        local: List<Pair<Int, String>>,
        builtin: List<Pair<String, String>>,
    ): List<SpoolPresetOption> {
        val cloudCodes = HashSet<String>()
        val cloudOptions = ArrayList<SpoolPresetOption>()
        for (preset in cloud) {
            if (preset.settingId.isEmpty()) continue
            cloudCodes += preset.settingId
            if (!preset.filamentId.isNullOrEmpty()) cloudCodes += preset.filamentId
            val name = if (preset.isCustom) "${preset.name} (Custom)" else preset.name
            cloudOptions += SpoolPresetOption(preset.settingId, name, SpoolPresetOption.Source.CLOUD)
        }
        val localOptions = local.map { SpoolPresetOption(it.first.toString(), it.second, SpoolPresetOption.Source.LOCAL) }
        val builtinOptions = builtin.mapNotNull { (filamentId, name) ->
            if (filamentId in cloudCodes || settingId(filamentId) in cloudCodes) null
            else SpoolPresetOption(filamentId, name, SpoolPresetOption.Source.BUILTIN)
        }
        val byName = compareBy<SpoolPresetOption, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        return cloudOptions.sortedWith(byName) + localOptions.sortedWith(byName) + builtinOptions.sortedWith(byName)
    }

    /**
     * The setting id Bambu derives from a filament id ("GFA00" is "GFSA00", SUNLU's "GFSNL03" is
     * "GFSNLS03"); anything that isn't a Bambu filament id comes back unchanged.
     */
    fun settingId(filamentId: String): String {
        val id = filamentId
        if (id.startsWith("GFSNL") && id.length > 5 && id.drop(5).all { it.isDigit() }) return "GFSNLS" + id.drop(5)
        if (id.startsWith("GFS") && id.getOrNull(3)?.isLetter() == true) return id
        return if (id.startsWith("GF")) "GFS" + id.drop(2) else id
    }

    /**
     * Whether the preset's name says it is made for this printer model: "Bambu PLA Basic @BBL X1C 0.4
     * nozzle" for "X1C". Only a hint to float likely choices to the top.
     */
    fun isSuggested(presetName: String, model: String): Boolean {
        val wanted = model.trim().uppercase()
        if (wanted.isEmpty()) return false
        val upper = presetName.uppercase()
        var from = 0
        while (true) {
            val tag = upper.indexOf("@BBL ", from)
            if (tag < 0) return false
            val start = tag + 5
            if (upper.startsWith(wanted, start)) {
                val after = upper.getOrNull(start + wanted.length)
                if (after == null || !after.isLetterOrDigit()) return true
            }
            from = start
        }
    }

    /**
     * The full list to send after choosing [option] for ([model], [diameter]), or clearing that row when
     * [option] is null. Bambuddy replaces the whole set on save, so every other row travels unchanged
     * and the row keeps its place.
     */
    fun rowsReplacing(
        rows: List<SpoolModelPresetRow>,
        model: String,
        diameter: String,
        option: SpoolPresetOption?,
    ): List<SpoolModelPresetRow> {
        val result = rows.filterNot { it.printerModel == model && it.nozzleDiameter == diameter }.toMutableList()
        if (option != null) {
            val row = SpoolModelPresetRow(model, diameter, option.code, option.name)
            val index = rows.indexOfFirst { it.printerModel == model && it.nozzleDiameter == diameter }
            if (index >= 0) result.add(minOf(index, result.size), row) else result.add(row)
        }
        return result
    }

    /** The standard sizes plus any other size already stored for [model], smallest first. */
    fun nozzleSizes(model: String, rows: List<SpoolModelPresetRow>): List<String> {
        val stored = rows.filter { it.printerModel == model && it.nozzleDiameter.isNotEmpty() }.map { it.nozzleDiameter }
        return (standardNozzleDiameters + stored).distinct().sortedBy { it.toDoubleOrNull() ?: 0.0 }
    }

    private val nozzleSizeRegex = Regex("""(\d+(?:\.\d+)?)\s*(?:mm)?\s*nozzle""", RegexOption.IGNORE_CASE)

    /** The nozzle size a preset's name states: "...@BBL H2C 0.4 nozzle" is "0.4". Null when it states none. */
    fun nozzleSizeInPresetName(name: String): String? = nozzleSizeRegex.find(name)?.groupValues?.get(1)

    /**
     * The full list to send after moving [model]'s row from nozzle size [from] to [to] (either may be
     * empty for "any nozzle"): the preset travels with it, any row already at [to] is replaced, every
     * other row is unchanged. Unchanged when there's no row to move.
     */
    fun rowsMoving(rows: List<SpoolModelPresetRow>, model: String, from: String, to: String): List<SpoolModelPresetRow> {
        if (from == to) return rows
        val index = rows.indexOfFirst { it.printerModel == model && it.nozzleDiameter == from }
        if (index < 0) return rows
        val moved = rows[index].copy(nozzleDiameter = to)
        val result = rows.filterNot { it.printerModel == model && it.nozzleDiameter == to }.toMutableList()
        val position = result.indexOfFirst { it.printerModel == model && it.nozzleDiameter == from }
        if (position >= 0) result[position] = moved else result.add(moved)
        return result
    }
}

/** A K profile (pressure advance) of a spool for one hotend of one printer. Read-only. */
data class SpoolKProfile(
    val printerId: String,
    val printerName: String,
    val extruder: Int,
    val nozzleDiameter: String,
    val kValue: Double,
    val name: String?,
) {
    val id: String get() = "$printerId/$extruder/$nozzleDiameter/${name.orEmpty()}"
}

/** A stored preset row, shown by name. [presetCode] is what a re-pick compares against. */
data class SpoolModelPreset(
    val printerModel: String,
    val nozzleDiameter: String,
    val presetName: String,
    val presetCode: String?,
) {
    val id: String get() = "$printerModel/$nozzleDiameter"
}

data class SpoolPrinterProfiles(val kProfiles: List<SpoolKProfile>, val presets: List<SpoolModelPreset>) {
    val isEmpty: Boolean get() = kProfiles.isEmpty() && presets.isEmpty()
}

/** What the spool card's Printers section has to show: the pairings, or why it can't. */
sealed interface SpoolPrinterProfilesState {
    data object Loading : SpoolPrinterProfilesState
    data object Unavailable : SpoolPrinterProfilesState
    data class Loaded(val profiles: SpoolPrinterProfiles) : SpoolPrinterProfilesState
    data class Failed(val reason: Reason) : SpoolPrinterProfilesState

    enum class Reason { REFUSED, NEEDS_NEWER_SERVER, UNREADABLE, FAILED }
}
