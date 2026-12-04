package com.victormanuel.nozzlecast.ui.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.AMSUnit
import com.victormanuel.nozzlecast.core.model.HMSError
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun PrinterState.localizedLabel(context: Context): String = when (this) {
    PrinterState.PRINTING -> context.getString(R.string.printer_state_printing)
    PrinterState.PAUSED -> context.getString(R.string.printer_state_paused)
    PrinterState.IDLE -> context.getString(R.string.printer_state_idle)
    PrinterState.FINISHED -> context.getString(R.string.printer_state_finished)
    PrinterState.FAILED -> context.getString(R.string.printer_state_failed)
    PrinterState.OFFLINE -> context.getString(R.string.printer_state_offline)
}

@Composable
fun PrinterState.localizedLabel(): String = when (this) {
    PrinterState.PRINTING -> stringResource(R.string.printer_state_printing)
    PrinterState.PAUSED -> stringResource(R.string.printer_state_paused)
    PrinterState.IDLE -> stringResource(R.string.printer_state_idle)
    PrinterState.FINISHED -> stringResource(R.string.printer_state_finished)
    PrinterState.FAILED -> stringResource(R.string.printer_state_failed)
    PrinterState.OFFLINE -> stringResource(R.string.printer_state_offline)
}

fun localizedJobStateLabel(context: Context, rawState: String): String =
    when (rawState.trim().lowercase(Locale.ROOT)) {
        "printing" -> context.getString(R.string.printer_state_printing)
        "paused" -> context.getString(R.string.printer_state_paused)
        "idle" -> context.getString(R.string.printer_state_idle)
        "finished" -> context.getString(R.string.printer_state_finished)
        "failed", "error" -> context.getString(R.string.printer_state_failed)
        "completed" -> context.getString(R.string.print_outcome_completed)
        "cancelled", "canceled" -> context.getString(R.string.print_outcome_cancelled)
        "offline" -> context.getString(R.string.printer_state_offline)
        else -> rawState.lowercase(Locale.getDefault()).replaceFirstChar { it.uppercase() }
    }

@Composable
fun HMSError.Level.localizedCaption(): String = when (this) {
    HMSError.Level.ERROR -> stringResource(R.string.hms_level_error)
    HMSError.Level.WARNING -> stringResource(R.string.hms_level_warning)
    HMSError.Level.NOTIFICATION -> stringResource(R.string.hms_level_notification)
    HMSError.Level.UNKNOWN -> stringResource(R.string.hms_level_unknown)
}

@Composable
fun PrintRecord.Outcome.localizedLabel(): String = when (this) {
    PrintRecord.Outcome.Completed -> stringResource(R.string.print_outcome_completed)
    PrintRecord.Outcome.Failed -> stringResource(R.string.print_outcome_failed)
    PrintRecord.Outcome.Cancelled -> stringResource(R.string.print_outcome_cancelled)
    is PrintRecord.Outcome.Other -> raw
}

@Composable
fun ShoppingListItem.Status.localizedTitle(): String = when (this) {
    ShoppingListItem.Status.PENDING -> stringResource(R.string.shopping_status_pending)
    ShoppingListItem.Status.PURCHASED -> stringResource(R.string.shopping_status_purchased)
    ShoppingListItem.Status.RECEIVED -> stringResource(R.string.shopping_status_received)
}

@Composable
fun localizedSpoolEffectLabel(value: String): String = when (value) {
    "" -> stringResource(R.string.effect_none)
    "sparkle" -> stringResource(R.string.effect_sparkle)
    "wood" -> stringResource(R.string.effect_wood)
    "marble" -> stringResource(R.string.effect_marble)
    "glow" -> stringResource(R.string.effect_glow)
    "matte" -> stringResource(R.string.effect_matte)
    "silk" -> stringResource(R.string.effect_silk)
    "galaxy" -> stringResource(R.string.effect_galaxy)
    "rainbow" -> stringResource(R.string.effect_rainbow)
    "metal" -> stringResource(R.string.effect_metal)
    "translucent" -> stringResource(R.string.effect_translucent)
    "gradient" -> stringResource(R.string.effect_gradient)
    "dual-color" -> stringResource(R.string.effect_dual_color)
    "tri-color" -> stringResource(R.string.effect_tri_color)
    "multicolor" -> stringResource(R.string.effect_multicolor)
    else -> value.replaceFirstChar { it.uppercase() }
}

fun Spool.localizedLocationCaption(
    context: Context,
    printerName: (String) -> String?,
    amsUnitName: (String, Int) -> String? = { _, _ -> null },
    now: Instant = Instant.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val archived = archivedAt
    if (archived != null) {
        if (!archivedDateIsKnown) return context.getString(R.string.spool_location_archived)
        val archivedDate = archived.atZone(zoneId).toLocalDate()
        val currentYear = now.atZone(zoneId).year
        val pattern = if (archivedDate.year == currentYear) "MMM d" else "MMM d, yyyy"
        val formatted = DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(archivedDate)
        return context.getString(R.string.spool_location_archived_date, formatted)
    }
    return when (val loc = location) {
        is SpoolLocation.Storage -> {
            val trimmed = loc.name?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmed != null) {
                context.getString(R.string.spool_location_storage_named, trimmed)
            } else {
                context.getString(R.string.spool_location_storage)
            }
        }

        is SpoolLocation.Ams -> {
            val name = printerName(loc.printerId) ?: context.getString(R.string.printer_fallback_name)
            val unitName = amsUnitName(loc.printerId, loc.amsIndex)
                ?: AMSUnit.fallbackName(loc.amsIndex)
            context.getString(R.string.spool_location_ams, name, unitName, loc.trayIndex + 1)
        }
    }
}

fun formatDurationMinutesLeft(context: Context, totalMinutes: Int): String {
    val safe = totalMinutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return if (h > 0) {
        context.getString(R.string.duration_hours_minutes_left, h, m)
    } else {
        context.getString(R.string.duration_minutes_left, m)
    }
}

@Composable
fun formatLocalizedDuration(seconds: Long): String {
    val totalMinutes = (seconds / 60).coerceAtLeast(0).toInt()
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) {
        stringResource(R.string.duration_hours_minutes, h, m)
    } else {
        stringResource(R.string.duration_minutes, m)
    }
}
