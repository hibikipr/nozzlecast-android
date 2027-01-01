package com.victormanuel.nozzlecast.ui.prints

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import com.victormanuel.nozzlecast.core.network.DailyPrintActivity
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.network.BambuddyArchiveStatsDto
import com.victormanuel.nozzlecast.core.network.StatsRange
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import java.text.NumberFormat
import java.util.Locale

/** "142 h" from 142.4, "1,204 h" for large totals. */
internal fun formatStatsHours(hours: Double): String =
    NumberFormat.getIntegerInstance().format(Math.round(hours)) + " h"

/** Grams up to 999, then kilograms with one decimal. */
internal fun formatStatsGrams(grams: Double): String =
    if (grams >= 1000) {
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 1 }.format(grams / 1000) + " kg"
    } else {
        NumberFormat.getIntegerInstance().format(Math.round(grams)) + " g"
    }

/** The Prints tab's Stats segment: Bambuddy's totals for a date range. Items go into the screen's LazyColumn. */
internal fun LazyListScope.printStatsItems(
    state: AppState,
    range: StatsRange,
    onRange: (StatsRange) -> Unit,
) {
    item(key = "stats-ranges") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(StatsRange.entries.toList()) { option ->
                val label = when (option) {
                    StatsRange.WEEK -> stringResource(R.string.stats_range_week)
                    StatsRange.MONTH -> stringResource(R.string.stats_range_month)
                    StatsRange.QUARTER -> stringResource(R.string.stats_range_quarter)
                    StatsRange.ALL -> stringResource(R.string.stats_range_all)
                }
                FilterChip(
                    selected = range == option,
                    onClick = { onRange(option) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                        selectedLabelColor = NCColor.TextPrimary,
                        containerColor = NCColor.WellAlt,
                        labelColor = NCColor.TextSecondary,
                    ),
                )
            }
        }
    }

    val stats = state.archiveStats
    when {
        state.isShowingDemoData -> item(key = "stats-demo") { StatsMessage(stringResource(R.string.stats_demo)) }
        stats != null && state.statsRange == range -> statsContent(state, stats)
        state.statsLoadError != null -> item(key = "stats-error") {
            StatsMessage(stringResource(R.string.stats_load_error, state.statsLoadError.orEmpty()))
        }
        else -> item(key = "stats-loading") {
            Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NCColor.AccentLight)
            }
        }
    }
}

private fun LazyListScope.statsContent(state: AppState, stats: BambuddyArchiveStatsDto) {
    if (stats.totalPrints == 0) {
        item(key = "stats-empty") { StatsMessage(stringResource(R.string.stats_empty)) }
        return
    }
    item(key = "stats-tiles") {
        val percent = stats.successRate?.let { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 }.format(it) } ?: "–"
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                StatsTile(stringResource(R.string.stats_tile_prints), NumberFormat.getIntegerInstance().format(stats.totalPrints), Modifier.weight(1f).fillMaxHeight())
                StatsTile(stringResource(R.string.stats_tile_success), percent, Modifier.weight(1f).fillMaxHeight())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                StatsTile(stringResource(R.string.stats_tile_time), formatStatsHours(stats.totalPrintTimeHours), Modifier.weight(1f).fillMaxHeight())
                StatsTile(stringResource(R.string.stats_tile_filament), formatStatsGrams(stats.totalFilamentGrams), Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    item(key = "stats-outcome") { OutcomeCard(state, stats) }
    if (state.statsActivity.isNotEmpty()) {
        item(key = "stats-activity") { ActivityCard(state.statsActivity, state.statsRange ?: StatsRange.MONTH) }
    }
    val kwh = stats.totalEnergyKwh
    if (kwh != null && kwh > 0) {
        item(key = "stats-energy") { EnergyCard(kwh, stats.totalEnergyCost, stats.energyDataWarmingUp == true, state.statsCurrency) }
    }
    if (stats.totalCost > 0) {
        item(key = "stats-cost") {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(R.string.stats_section_cost))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.stats_cost_row), color = NCColor.TextPrimary, fontSize = 14.sp)
                    Text(
                        formatMoney(stats.totalCost, state.statsCurrency),
                        color = NCColor.TextPrimary, fontSize = 14.sp,
                    )
                }
                val wear = stats.totalWearCost
                if (wear != null && wear > 0) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.stats_wear_row), color = NCColor.TextPrimary, fontSize = 14.sp)
                        Text(
                            formatMoney(wear, state.statsCurrency),
                            color = NCColor.TextPrimary, fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }
    if (stats.filamentTypeCounts.isNotEmpty()) {
        item(key = "stats-filament") { BarsCard(stringResource(R.string.stats_section_filament), stats.filamentTypeCounts, NCColor.Accent) }
    }
    val liveNames = state.printers.associate { it.id to it.name }
    val printers = stats.printerCounts(liveNames)
    if (printers.size > 1) {
        item(key = "stats-printers") { BarsCard(stringResource(R.string.stats_section_printers), printers, NCColor.Accent) }
    }
    val reasons = state.failureAnalysis?.reasonCounts.orEmpty()
    if (reasons.isNotEmpty()) {
        item(key = "stats-reasons") { BarsCard(stringResource(R.string.stats_section_reasons), reasons, NCColor.StatusError) }
    }
}

@Composable
private fun StatsMessage(text: String) {
    Text(
        text,
        color = NCColor.TextTertiary,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
    )
}

@Composable
private fun StatsTile(label: String, value: String, modifier: Modifier) {
    GlassCard(modifier = modifier) {
        Text(value, color = NCColor.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = NCColor.TextSecondary, fontSize = 12.5.sp)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = NCColor.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun OutcomeCard(state: AppState, stats: BambuddyArchiveStatsDto) {
    val parts = listOf(
        Triple(stringResource(R.string.stats_outcome_finished), stats.successfulPrints, NCColor.StatusPrinting),
        Triple(stringResource(R.string.stats_outcome_failed), stats.failedPrints, NCColor.StatusError),
        Triple(stringResource(R.string.stats_outcome_cancelled), stats.cancelledPrints ?: 0, NCColor.StatusWarning),
    )
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val total = parts.sumOf { it.second }
            Canvas(Modifier.size(92.dp)) {
                val stroke = 92.dp.toPx() * 0.19f
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                if (total <= 0) {
                    drawArc(NCColor.WellAlt, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                } else {
                    val shown = parts.filter { it.second > 0 }
                    val gap = if (shown.size > 1) 4f else 0f
                    var start = -90f
                    for ((_, count, color) in shown) {
                        val sweep = 360f * count / total
                        drawArc(color, start + gap / 2, (sweep - gap).coerceAtLeast(1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        start += sweep
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                for ((label, count, color) in parts) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Text(label, color = NCColor.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(count.toString(), color = NCColor.TextPrimary, fontSize = 13.sp)
                    }
                }
            }
        }
        val rejected = state.failureAnalysis?.rejectedPrints
        val yield = state.failureAnalysis?.yieldRate
        if (rejected != null && yield != null && rejected > 0) {
            val usable = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 }.format(yield / 100)
            Text(
                stringResource(R.string.stats_rejected_note, rejected, usable),
                color = NCColor.TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun BarsCard(title: String, rows: List<Pair<String, Int>>, tint: Color) {
    val top = maxOf(rows.maxOfOrNull { it.second } ?: 1, 1)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionTitle(title)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((name, count) in rows.take(8)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, color = NCColor.TextPrimary, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(String.format(Locale.getDefault(), "%d", count), color = NCColor.TextPrimary, fontSize = 13.5.sp)
                    }
                    // A bar as wide as its share of the biggest row, at least a sliver.
                    Box(Modifier.fillMaxWidth().height(6.dp)) {
                        Box(Modifier.fillMaxWidth(maxOf(count.toFloat() / top, 0.02f)).fillMaxHeight().clip(CircleShape).background(tint.copy(alpha = 0.85f)))
                    }
                }
            }
        }
    }
}

/** Amount with the server's currency symbol; plain number when the code is missing or unknown. */
private fun formatMoney(amount: Double, code: String?): String {
    val cur = code?.let { runCatching { java.util.Currency.getInstance(it) }.getOrNull() }
        ?: return NumberFormat.getNumberInstance().apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(amount)
    return NumberFormat.getCurrencyInstance().apply { currency = cur }.format(amount)
}

@Composable
private fun EnergyCard(kwh: Double, cost: Double?, warmingUp: Boolean, currency: String?) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.stats_section_energy))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${NumberFormat.getNumberInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(kwh)} kWh",
                color = NCColor.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
            if (cost != null && cost > 0) {
                Text(
                    formatMoney(cost, currency),
                    color = NCColor.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (warmingUp) {
            Text(stringResource(R.string.stats_energy_warming_up), color = NCColor.TextTertiary, fontSize = 11.5.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** Stacked bars of prints per day (per month for long all-time ranges), with a calendar heatmap under them. */
@Composable
private fun ActivityCard(daily: List<DailyPrintActivity.Bucket>, range: StatsRange) {
    val monthly = range == StatsRange.ALL && daily.size > 90
    val bars = if (monthly) DailyPrintActivity.monthlyBuckets(daily) else daily
    val finishedColor = NCColor.StatusPrinting
    val failedColor = NCColor.StatusError
    val cancelledColor = NCColor.StatusWarning
    val gridColor = NCColor.TextTertiary.copy(alpha = 0.25f)
    val maxTotal = (bars.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)
    val dateFormat = remember(monthly) {
        DateTimeFormatter.ofPattern(if (monthly) "MMM yy" else "MMM d", Locale.getDefault())
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.stats_section_activity))
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val n = bars.size
            if (n == 0) return@Canvas
            val gap = if (n > 60) 1.dp.toPx() else 3.dp.toPx()
            val barWidth = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
            drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            bars.forEachIndexed { index, bucket ->
                val x = index * (barWidth + gap)
                var bottom = size.height
                for ((count, color) in listOf(bucket.finished to finishedColor, bucket.failed to failedColor, bucket.cancelled to cancelledColor)) {
                    if (count == 0) continue
                    val h = size.height * count / maxTotal
                    drawRect(color, Offset(x, bottom - h), Size(barWidth, h))
                    bottom -= h
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(bars.first().day.format(dateFormat), color = NCColor.TextTertiary, fontSize = 11.sp)
            Text("max $maxTotal", color = NCColor.TextTertiary, fontSize = 11.sp)
            Text(bars.last().day.format(dateFormat), color = NCColor.TextTertiary, fontSize = 11.sp)
        }
        if (range != StatsRange.WEEK) Heatmap(daily)
    }
}

@Composable
private fun Heatmap(daily: List<DailyPrintActivity.Bucket>) {
    val weeks = remember(daily) { DailyPrintActivity.calendarWeeks(daily) }
    val maxCount = (daily.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)
    val listState = rememberLazyListState()
    LaunchedEffect(weeks.size) { if (weeks.isNotEmpty()) listState.scrollToItem(weeks.lastIndex) }
    LazyRow(state = listState, modifier = Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        items(weeks.size) { weekIndex ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (cell in weeks[weekIndex]) {
                    val color = when {
                        cell == null -> Color.Transparent
                        cell.total == 0 -> NCColor.WellAlt
                        else -> NCColor.Accent.copy(alpha = 0.28f + 0.72f * cell.total / maxCount)
                    }
                    Box(Modifier.size(15.dp).clip(RoundedCornerShape(3.dp)).background(color))
                }
            }
        }
    }
}
