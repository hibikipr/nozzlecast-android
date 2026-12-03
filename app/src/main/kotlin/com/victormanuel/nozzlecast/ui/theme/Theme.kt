package com.victormanuel.nozzlecast.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.victormanuel.nozzlecast.core.model.HMSError
import com.victormanuel.nozzlecast.core.model.PrinterState

object NCColor {
    val CanvasBackground = Color(0xFF1A1A1A)
    val CardFill = Color(0x8C2D2D2D)
    val CardBorder = Color(0x14FFFFFF)
    val Well = Color(0xFF111111)
    val WellAlt = Color(0xFF141414)
    val PrinterWell = Color(0xFF242424)
    val PrinterWellBorder = Color(0x24FFFFFF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0x99EBEBF5)
    val TextTertiary = Color(0x73EBEBF5)

    val Accent = Color(0xFF4F7FE0)
    val AccentLight = Color(0xFF8FB4FF)
    val AccentDark = Color(0xFF3A66C8)
    val OnAccent = Color(0xFFFFFFFF)

    val StatusPrinting = Color(0xFF22C55E)
    val StatusWarning = Color(0xFFF59E0B)
    val StatusError = Color(0xFFEF4444)
    val StatusOffline = Color(0xFF6B6B6B)
    val StatusOfflineDark = Color(0xFF4A4A4A)

    val Destructive = Color(0xFFEF4444)
    val SheetBackground = Color(0xFF212121)
    val SettingsBackground = Color(0xFF1C1C1E)
    val Divider = Color(0x14FFFFFF)
}

private val NozzleCastDarkColorScheme = darkColorScheme(
    primary = NCColor.Accent,
    onPrimary = NCColor.OnAccent,
    secondary = NCColor.AccentLight,
    background = NCColor.CanvasBackground,
    onBackground = NCColor.TextPrimary,
    surface = NCColor.SettingsBackground,
    onSurface = NCColor.TextPrimary,
    surfaceVariant = Color(0xFF2A2A2E),
    onSurfaceVariant = NCColor.TextSecondary,
    error = NCColor.StatusError,
)

@Composable
fun NozzleCastTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NozzleCastDarkColorScheme,
        content = content,
    )
}

fun PrinterState.accentColor(): Color = when (this) {
    PrinterState.PRINTING -> NCColor.Accent
    PrinterState.PAUSED -> NCColor.StatusWarning
    PrinterState.IDLE -> NCColor.StatusOffline
    PrinterState.FINISHED -> NCColor.AccentLight
    PrinterState.FAILED -> NCColor.StatusError
    PrinterState.OFFLINE -> NCColor.StatusOfflineDark
}

fun HMSError.Level.accentColor(): Color = when (this) {
    HMSError.Level.ERROR -> NCColor.StatusError
    HMSError.Level.WARNING -> NCColor.StatusWarning
    HMSError.Level.NOTIFICATION -> NCColor.AccentLight
    HMSError.Level.UNKNOWN -> NCColor.TextTertiary
}

fun HMSError.Level.caption(): String = when (this) {
    HMSError.Level.ERROR -> "Error · stopped the print"
    HMSError.Level.WARNING -> "Warning · paused the print"
    HMSError.Level.NOTIFICATION -> "Notification"
    HMSError.Level.UNKNOWN -> "Unknown level"
}

fun parseHexColor(hex: String?, alpha: Double = 1.0): Color {
    if (hex.isNullOrBlank()) return Color(0xFF808080)
    val clean = hex.trim().trimStart('#')
    if (clean.length < 6) return Color(0xFF808080)
    val rgb = clean.take(6).toLongOrNull(16) ?: return Color(0xFF808080)
    val clampedAlpha = alpha.coerceIn(0.0, 1.0).toFloat()
    val r = ((rgb shr 16) and 0xFF) / 255f
    val g = ((rgb shr 8) and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    return Color(red = r, green = g, blue = b, alpha = clampedAlpha)
}
