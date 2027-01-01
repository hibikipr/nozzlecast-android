package com.victormanuel.nozzlecast.core.network

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DailyPrintActivityTests {
    private val today = LocalDate.of(2027, 1, 1)
    private fun rec(status: String, at: String) = BambuddyArchiveSlimDto(status = status, completedAt = at)

    @Test
    fun timestampsWithAndWithoutAZoneParse() {
        assertNotNull(DailyPrintActivity.parseTimestamp("2026-12-30T14:22:01Z"))
        assertNotNull(DailyPrintActivity.parseTimestamp("2026-12-30T14:22:01.123456+00:00"))
        assertEquals(
            DailyPrintActivity.parseTimestamp("2026-12-30T14:22:01Z"),
            DailyPrintActivity.parseTimestamp("2026-12-30T14:22:01"),
        )
        assertNull(DailyPrintActivity.parseTimestamp("not a date"))
        assertNull(DailyPrintActivity.parseTimestamp(null))
    }

    @Test
    fun aWeekHasSevenDaysWithOutcomesCounted() {
        val buckets = DailyPrintActivity.build(
            listOf(rec("completed", "2026-12-31T10:00:00Z"), rec("failed", "2026-12-31T11:00:00Z"), rec("stopped", "2027-01-01T01:00:00Z"), rec("running", "2027-01-01T02:00:00Z")),
            StatsRange.WEEK, today, ZoneOffset.UTC,
        )
        assertEquals(7, buckets.size)
        assertEquals(LocalDate.of(2026, 12, 26), buckets.first().day)
        assertEquals(today, buckets.last().day)
        val dec31 = buckets.first { it.day == LocalDate.of(2026, 12, 31) }
        assertEquals(1, dec31.finished); assertEquals(1, dec31.failed)
        assertEquals(1, buckets.last().cancelled)
        assertEquals(0, buckets.last().finished)
    }

    @Test
    fun allTimeStartsAtTheFirstPrintNotAtNinetyDays() {
        val buckets = DailyPrintActivity.build(
            listOf(rec("completed", "2026-01-10T10:00:00Z"), rec("completed", "2010-01-10T10:00:00Z")),
            StatsRange.ALL, today, ZoneOffset.UTC,
        )
        assertEquals(LocalDate.of(2026, 1, 10), buckets.first().day)
        assertEquals(today, buckets.last().day)
        assertTrue(buckets.size > 90)
        assertEquals(1, buckets.sumOf { it.finished })
    }

    @Test
    fun noUsableRecordsGiveNoBuckets() {
        assertTrue(DailyPrintActivity.build(emptyList(), StatsRange.WEEK, today, ZoneOffset.UTC).isEmpty())
        assertTrue(DailyPrintActivity.build(listOf(rec("running", "2027-01-01T00:00:00Z")), StatsRange.WEEK, today, ZoneOffset.UTC).isEmpty())
    }

    @Test
    fun monthsSumTheirDaysAndIncludeEmptyOnes() {
        val daily = DailyPrintActivity.build(
            listOf(rec("completed", "2026-10-15T10:00:00Z"), rec("failed", "2026-12-20T10:00:00Z"), rec("completed", "2026-12-21T10:00:00Z")),
            StatsRange.ALL, today, ZoneOffset.UTC,
        )
        val months = DailyPrintActivity.monthlyBuckets(daily)
        assertEquals(listOf(10, 11, 12, 1), months.map { it.day.monthValue })
        assertEquals(listOf(1, 0, 1, 0), months.map { it.finished })
        assertEquals(1, months[2].failed)
    }

    @Test
    fun calendarWeeksPadTheFirstAndLastWeek() {
        val daily = (0 until 10).map { DailyPrintActivity.Bucket(LocalDate.of(2026, 12, 23).plusDays(it.toLong()), 1, 0, 0) }
        // 2026-12-23 is a Wednesday; with Monday as the first day that is column 2.
        val weeks = DailyPrintActivity.calendarWeeks(daily, Locale.FRANCE)
        assertEquals(DayOfWeek.MONDAY, java.time.temporal.WeekFields.of(Locale.FRANCE).firstDayOfWeek)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals(listOf(null, null), weeks.first().take(2))
        assertEquals(daily.first(), weeks.first()[2])
        assertEquals(10, weeks.flatten().filterNotNull().size)
    }
}
