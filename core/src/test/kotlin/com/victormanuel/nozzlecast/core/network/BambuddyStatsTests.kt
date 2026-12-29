package com.victormanuel.nozzlecast.core.network

import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BambuddyStatsTests {
    private val stats = NozzleCastJson.decodeFromString<BambuddyArchiveStatsDto>(
        """{"total_prints":10,"successful_prints":8,"failed_prints":1,"cancelled_prints":1,"total_print_time_hours":12.5,
        "total_filament_grams":820.0,"total_cost":4.2,"prints_by_filament_type":{"PLA":6,"PETG":2,"ABS":2},
        "prints_by_printer":{"1":7,"2":3},"printer_names":{"1":"Old name","2":"Gone"},"unknown_key":1}""",
    )

    @Test
    fun decodesAndSortsCounts() {
        assertEquals(0.8, stats.successRate)
        assertEquals(listOf("PLA" to 6, "ABS" to 2, "PETG" to 2), stats.filamentTypeCounts)
        assertEquals(listOf("New" to 7, "Gone" to 3), stats.printerCounts(mapOf("1" to "New")))
    }

    @Test
    fun noPrintsHasNoSuccessRate() {
        assertNull(BambuddyArchiveStatsDto().successRate)
    }

    @Test
    fun rangesSendCalendarDaysAndTimeZone() {
        val today = LocalDate.of(2026, 12, 29)
        assertEquals(
            listOf("date_from" to "2026-12-23", "date_to" to "2026-12-29", "tz" to "Europe/Madrid"),
            StatsRange.WEEK.query(today, ZoneId.of("Europe/Madrid")),
        )
        assertEquals(emptyList(), StatsRange.ALL.query(today))
    }

    @Test
    fun failureReasonsAreSorted() {
        val f = NozzleCastJson.decodeFromString<BambuddyFailureAnalysisDto>("""{"total_prints":5,"failed_prints":3,"failures_by_reason":{"Spaghetti":1,"Warping":2},"yield_rate":88.0,"rejected_prints":2}""")
        assertEquals(listOf("Warping" to 2, "Spaghetti" to 1), f.reasonCounts)
    }
}
