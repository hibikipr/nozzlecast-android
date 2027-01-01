package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale

// Kotlin port of the activity helpers in the iOS app's BambuddyStats.swift (iOS PRs 225 and 228).

/** A print from `GET /api/v1/archives/slim`, enough to draw the activity chart and heatmap. */
@Serializable
data class BambuddyArchiveSlimDto(
    @SerialName("printer_id") val printerId: Int? = null,
    @SerialName("print_name") val printName: String? = null,
    val status: String = "",
    @SerialName("started_at") val startedAt: String? = null,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/** Prints per day (or per month, see [monthlyBuckets]) by outcome. */
object DailyPrintActivity {
    data class Bucket(val day: LocalDate, val finished: Int, val failed: Int, val cancelled: Int) {
        val total: Int get() = finished + failed + cancelled
    }

    /** Offset timestamps as sent, or a naive one ("2026-12-30T14:22:01", no zone), which Bambuddy means as UTC. */
    fun parseTimestamp(raw: String?): Instant? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        runCatching { return OffsetDateTime.parse(text).toInstant() }
        runCatching { return Instant.parse(text) }
        runCatching { return LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }
        return null
    }

    fun build(
        records: List<BambuddyArchiveSlimDto>,
        range: StatsRange,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Bucket> {
        if (records.isEmpty()) return emptyList()
        // All time is capped at five years back, so one stray old record can't make thousands of empty days.
        val minAllowed = if (range.days != null) today.minusDays((range.days - 1).toLong()) else today.minusYears(5)
        val counts = HashMap<LocalDate, IntArray>()
        for (record in records) {
            val instant = parseTimestamp(record.completedAt ?: record.startedAt ?: record.createdAt) ?: continue
            val day = instant.atZone(zone).toLocalDate()
            if (day < minAllowed || day > today) continue
            val slot = when (record.status.lowercase(Locale.ROOT)) {
                "completed", "finished", "success" -> 0
                "failed" -> 1
                "stopped", "cancelled", "canceled", "aborted", "skipped" -> 2
                else -> continue
            }
            counts.getOrPut(day) { IntArray(3) }[slot] += 1
        }
        if (counts.isEmpty()) return emptyList()
        val startDay = if (range.days != null) minAllowed else counts.keys.min()
        val totalDays = ChronoUnit.DAYS.between(startDay, today).toInt() + 1
        return (0 until totalDays.coerceAtLeast(1)).map { offset ->
            val day = startDay.plusDays(offset.toLong())
            val c = counts[day] ?: IntArray(3)
            Bucket(day, c[0], c[1], c[2])
        }
    }

    /** One bucket per calendar month, each dated the 1st, from the first to the last month of [buckets]. */
    fun monthlyBuckets(buckets: List<Bucket>): List<Bucket> {
        val first = buckets.firstOrNull() ?: return emptyList()
        val last = buckets.last()
        val sums = HashMap<LocalDate, IntArray>()
        for (b in buckets) {
            val c = sums.getOrPut(b.day.withDayOfMonth(1)) { IntArray(3) }
            c[0] += b.finished; c[1] += b.failed; c[2] += b.cancelled
        }
        val result = ArrayList<Bucket>()
        var cursor = first.day.withDayOfMonth(1)
        val end = last.day.withDayOfMonth(1)
        while (!cursor.isAfter(end)) {
            val c = sums[cursor] ?: IntArray(3)
            result.add(Bucket(cursor, c[0], c[1], c[2]))
            cursor = cursor.plusMonths(1)
        }
        return result
    }

    /** The days as calendar weeks of seven cells (null outside the range), starting on the locale's first weekday. */
    fun calendarWeeks(buckets: List<Bucket>, locale: Locale = Locale.getDefault()): List<List<Bucket?>> {
        val first = buckets.firstOrNull() ?: return emptyList()
        val firstDay = WeekFields.of(locale).firstDayOfWeek
        val leading = (first.day.dayOfWeek.value - firstDay.value + 7) % 7
        val flat = ArrayList<Bucket?>(List(leading) { null })
        flat.addAll(buckets)
        while (flat.size % 7 != 0) flat.add(null)
        return flat.chunked(7)
    }
}
