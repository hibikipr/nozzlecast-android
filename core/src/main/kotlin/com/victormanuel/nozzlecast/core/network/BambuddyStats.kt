package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneId

// Kotlin port of the iOS app's BambuddyStats.swift.

/**
 * `GET /api/v1/archives/stats`: totals over Bambuddy's print log for a date range. Bambuddy counts one
 * row per print, so a reprint adds to the totals. Counts per filament type and per printer are numbers of
 * prints, not grams.
 */
@Serializable
data class BambuddyArchiveStatsDto(
    @SerialName("total_prints") val totalPrints: Int = 0,
    @SerialName("successful_prints") val successfulPrints: Int = 0,
    @SerialName("failed_prints") val failedPrints: Int = 0,
    @SerialName("cancelled_prints") val cancelledPrints: Int? = null,
    @SerialName("total_print_time_hours") val totalPrintTimeHours: Double = 0.0,
    @SerialName("total_filament_grams") val totalFilamentGrams: Double = 0.0,
    @SerialName("total_cost") val totalCost: Double = 0.0,
    @SerialName("prints_by_filament_type") val printsByFilamentType: Map<String, Int>? = null,
    @SerialName("prints_by_printer") val printsByPrinter: Map<String, Int>? = null,
    /** The name each printer id was last recorded under; keeps a deleted printer's history labelled. */
    @SerialName("printer_names") val printerNames: Map<String, String>? = null,
    @SerialName("total_energy_kwh") val totalEnergyKwh: Double? = null,
    @SerialName("total_energy_cost") val totalEnergyCost: Double? = null,
    @SerialName("total_wear_cost") val totalWearCost: Double? = null,
    @SerialName("energy_data_warming_up") val energyDataWarmingUp: Boolean? = null,
) {
    /** Share of prints that finished, 0..1. Null with no prints, so a quiet week doesn't read "0%". */
    val successRate: Double? get() = if (totalPrints > 0) successfulPrints.toDouble() / totalPrints else null

    /** Filament types, most prints first (ties by name so the order is stable). */
    val filamentTypeCounts: List<Pair<String, Int>>
        get() = (printsByFilamentType ?: emptyMap()).map { it.key to it.value }.sortedWith(countThenName)

    /**
     * Printers, most prints first. [liveNames] (current printer names by id) wins over the name the print
     * log recorded, so a rename shows straight away.
     */
    fun printerCounts(liveNames: Map<String, String>): List<Pair<String, Int>> =
        (printsByPrinter ?: emptyMap()).map { (id, count) -> (liveNames[id] ?: printerNames?.get(id) ?: "#$id") to count }
            .sortedWith(countThenName)
}

/**
 * `GET /api/v1/archives/analysis/failures`. `rejects_by_reason` and `yield_rate` come from the verdicts
 * people gave finished prints.
 */
@Serializable
data class BambuddyFailureAnalysisDto(
    @SerialName("total_prints") val totalPrints: Int = 0,
    @SerialName("failed_prints") val failedPrints: Int = 0,
    @SerialName("failure_rate") val failureRate: Double? = null,
    @SerialName("rejected_prints") val rejectedPrints: Int? = null,
    @SerialName("yield_rate") val yieldRate: Double? = null,
    @SerialName("failures_by_reason") val failuresByReason: Map<String, Int>? = null,
    @SerialName("rejects_by_reason") val rejectsByReason: Map<String, Int>? = null,
) {
    /** Failure reasons, most common first. */
    val reasonCounts: List<Pair<String, Int>>
        get() = (failuresByReason ?: emptyMap()).map { it.key to it.value }.sortedWith(countThenName)
}

private val countThenName = Comparator<Pair<String, Int>> { a, b ->
    val byCount = b.second.compareTo(a.second)
    if (byCount != 0) byCount else a.first.compareTo(b.first)
}

/** The date ranges the Stats view offers. */
enum class StatsRange(val days: Int?) {
    WEEK(7), MONTH(30), QUARTER(90), ALL(null);

    /**
     * `date_from` / `date_to` as calendar days in [zone] plus `tz`, which tells Bambuddy to read those days
     * in this zone rather than its own. All time sends nothing.
     */
    fun query(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, String>> {
        val n = days ?: return emptyList()
        return listOf(
            "date_from" to today.minusDays((n - 1).toLong()).toString(),
            "date_to" to today.toString(),
            "tz" to zone.id,
        )
    }
}
