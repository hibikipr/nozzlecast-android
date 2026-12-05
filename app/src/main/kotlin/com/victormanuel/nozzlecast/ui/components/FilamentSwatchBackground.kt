package com.victormanuel.nozzlecast.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class ResolvedSwatch(
    val colors: List<Color>,
    val isOpaque: Boolean,
)

/**
 * Renders the multi-color, transparent checkerboard, and finish-effect swatch surface
 * matching the iOS `FilamentSwatchView`.
 */
@Composable
fun FilamentSwatchBackground(
    colorHex: String?,
    extraColorHexes: List<String> = emptyList(),
    colorAlpha: Double? = null,
    subtype: String? = null,
    effectType: String? = null,
    seedKey: String? = null,
    modifier: Modifier = Modifier,
) {
    val clampedAlpha = remember(colorAlpha) {
        (colorAlpha ?: 1.0).coerceIn(0.0, 1.0)
    }
    val resolved = remember(colorHex, extraColorHexes, clampedAlpha) {
        resolveSwatch(
            colorHex = colorHex,
            extraColorHexes = extraColorHexes,
            alpha = clampedAlpha,
        )
    }
    val normalizedSubtype = remember(subtype) {
        subtype?.trim()?.takeIf { it.isNotEmpty() }
    }
    val normalizedEffect = remember(effectType) {
        effectType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    }
    val seed = remember(seedKey, colorHex, extraColorHexes, normalizedEffect) {
        fnv1a32(
            buildString {
                append(seedKey.orEmpty())
                append('|')
                append(colorHex.orEmpty())
                append('|')
                append(extraColorHexes.joinToString(","))
                append('|')
                append(normalizedEffect.orEmpty())
            },
        )
    }

    Canvas(modifier = modifier) {
        if (!resolved.isOpaque) {
            drawCheckerboard()
        }

        drawColorLayer(
            colors = resolved.colors,
            subtype = normalizedSubtype,
            effectType = normalizedEffect,
        )

        if (normalizedEffect != null) {
            drawEffectOverlay(
                effect = normalizedEffect,
                seed = seed,
                primaryColor = resolved.colors.firstOrNull() ?: Color(0xFF808080),
            )
        }
    }
}

@Composable
fun FilamentSwatchBackground(
    spool: Spool,
    modifier: Modifier = Modifier,
) {
    FilamentSwatchBackground(
        colorHex = spool.colorHex,
        extraColorHexes = spool.extraColorHexes,
        colorAlpha = spool.colorAlpha,
        subtype = spool.subtype,
        effectType = spool.effectType,
        seedKey = spool.id,
        modifier = modifier,
    )
}

/**
 * Resolves the swatch stop colors and opacity following the Bambuddy/iOS rule:
 * when valid [extraColorHexes] stops are provided, they replace [colorHex],
 * supporting both 6-digit (`RRGGBB`) and 8-digit (`RRGGBBAA`) stops.
 */
fun resolveSwatch(
    colorHex: String?,
    extraColorHexes: List<String>,
    alpha: Double = 1.0,
): ResolvedSwatch {
    val stops = extraColorHexes.mapNotNull(::parseStopColor)
    if (stops.isNotEmpty()) {
        return ResolvedSwatch(
            colors = stops.map { it.first },
            isOpaque = stops.all { it.second },
        )
    }
    val clampedAlpha = alpha.coerceIn(0.0, 1.0)
    return ResolvedSwatch(
        colors = listOf(parseHexColor(colorHex, alpha = clampedAlpha)),
        isOpaque = clampedAlpha >= 0.999,
    )
}

fun resolveSwatchColors(
    colorHex: String?,
    extraColorHexes: List<String>,
    alpha: Double = 1.0,
): List<Color> = resolveSwatch(colorHex, extraColorHexes, alpha).colors

private fun parseStopColor(token: String): Pair<Color, Boolean>? {
    val clean = token.trim().trimStart('#').trim()
    if (clean.length != 6 && clean.length != 8) return null
    if (!clean.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) return null
    if (clean.length == 8) {
        val alphaByte = clean.takeLast(2).toIntOrNull(16) ?: return null
        val stopAlpha = alphaByte / 255.0
        return parseHexColor(clean.take(6), alpha = stopAlpha) to (alphaByte == 255)
    }
    return parseHexColor(clean, alpha = 1.0) to true
}

private fun DrawScope.drawCheckerboard() {
    val cellPx = 6.dp.toPx().coerceAtLeast(2f)
    val light = Color(0xFFF5F5F5)
    val dark = Color(0xFF969696)
    drawRect(color = light)
    val cols = (size.width / cellPx).toInt() + 1
    val rows = (size.height / cellPx).toInt() + 1
    for (row in 0 until rows) {
        for (col in 0 until cols) {
            if ((row + col) % 2 == 1) {
                drawRect(
                    color = dark,
                    topLeft = Offset(col * cellPx, row * cellPx),
                    size = Size(cellPx, cellPx),
                )
            }
        }
    }
}

private fun hardEdgeStops(colors: List<Color>): Array<Pair<Float, Color>> {
    val n = colors.size
    if (n == 0) return emptyArray()
    return colors.flatMapIndexed { index, color ->
        val start = index.toFloat() / n
        val end = min((index + 1).toFloat() / n, 1f)
        listOf(start to color, end to color)
    }.toTypedArray()
}

private fun DrawScope.drawColorLayer(
    colors: List<Color>,
    subtype: String?,
    effectType: String?,
) {
    if (colors.size <= 1) {
        drawRect(color = colors.firstOrNull() ?: Color(0xFF808080))
        return
    }

    val isMulticolor = subtype.equals("Multicolor", ignoreCase = true) || effectType == "multicolor"
    val isHardSplit = effectType == "dual-color" || effectType == "tri-color"

    when {
        isMulticolor -> {
            drawRect(
                brush = Brush.sweepGradient(
                    colorStops = hardEdgeStops(colors),
                    center = Offset(size.width / 2f, size.height / 2f),
                ),
            )
        }
        isHardSplit -> {
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = hardEdgeStops(colors),
                    start = Offset.Zero,
                    end = Offset(size.width, 0f),
                ),
            )
        }
        else -> {
            drawRect(
                brush = Brush.linearGradient(
                    colors = colors,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
            )
        }
    }
}

private fun DrawScope.drawEffectOverlay(
    effect: String,
    seed: UInt,
    primaryColor: Color,
) {
    val rng = Mulberry32(seed)
    val luminance = 0.299f * primaryColor.red + 0.587f * primaryColor.green + 0.114f * primaryColor.blue
    when {
        effect.contains("sparkle") -> drawSparkle(rng)
        effect.contains("galaxy") -> drawGalaxy(rng)
        effect.contains("silk") -> drawSilk()
        effect.contains("wood") -> drawWood(rng)
        effect.contains("marble") -> drawMarble(rng, luminance)
        effect.contains("glow") -> drawGlow()
        effect.contains("matte") -> drawMatte(rng)
        effect.contains("metal") -> drawMetal(rng)
    }
}

private fun DrawScope.drawSparkle(rng: Mulberry32) {
    val w = size.width
    val h = size.height
    val count = ((w * h) / 260f).toInt().coerceIn(14, 42)
    repeat(count) { idx ->
        val x = rng.nextFloat() * w
        val y = rng.nextFloat() * h
        val r = (0.7f + rng.nextFloat() * 1.4f).dp.toPx()
        val alpha = 0.45f + rng.nextFloat() * 0.50f
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = r,
            center = Offset(x, y),
        )
        if (idx % 5 == 0) {
            val arm = r * 2.4f
            drawLine(
                color = Color.White.copy(alpha = alpha * 0.85f),
                start = Offset(x - arm, y),
                end = Offset(x + arm, y),
                strokeWidth = 0.8.dp.toPx(),
            )
            drawLine(
                color = Color.White.copy(alpha = alpha * 0.85f),
                start = Offset(x, y - arm),
                end = Offset(x, y + arm),
                strokeWidth = 0.8.dp.toPx(),
            )
        }
    }
}

private fun DrawScope.drawGalaxy(rng: Mulberry32) {
    val w = size.width
    val h = size.height
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0x380B1026),
                Color(0x1E3B236E),
                Color(0x42050814),
            ),
            start = Offset.Zero,
            end = Offset(w, h),
        ),
    )
    val count = ((w * h) / 220f).toInt().coerceIn(18, 48)
    repeat(count) { idx ->
        val x = rng.nextFloat() * w
        val y = rng.nextFloat() * h
        val r = (0.5f + rng.nextFloat() * 1.1f).dp.toPx()
        val tint = when (idx % 3) {
            0 -> Color.White
            1 -> Color(0xFFC7D7FF)
            else -> Color(0xFFE7C6FF)
        }
        drawCircle(
            color = tint.copy(alpha = 0.40f + rng.nextFloat() * 0.55f),
            radius = r,
            center = Offset(x, y),
        )
    }
}

private fun DrawScope.drawSilk() {
    drawRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.04f),
                0.22f to Color.White.copy(alpha = 0.28f),
                0.38f to Color.White.copy(alpha = 0.05f),
                0.62f to Color.White.copy(alpha = 0.22f),
                0.78f to Color.Black.copy(alpha = 0.12f),
                1.00f to Color.White.copy(alpha = 0.06f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
    )
}

private fun DrawScope.drawWood(rng: Mulberry32) {
    val w = size.width
    val h = size.height
    val lines = 9
    for (i in 0 until lines) {
        val baseY = (i + 0.5f) * (h / lines)
        val wave = (rng.nextFloat() - 0.5f) * (h * 0.14f)
        val path = Path().apply {
            moveTo(0f, baseY)
            quadraticTo(w * 0.5f, baseY + wave, w, baseY - wave * 0.4f)
        }
        val isDark = i % 2 == 0
        drawPath(
            path = path,
            color = if (isDark) Color.Black.copy(alpha = 0.16f) else Color(0xFFD7B892).copy(alpha = 0.14f),
            style = Stroke(width = (1.0f + rng.nextFloat() * 1.2f).dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawMarble(rng: Mulberry32, luminance: Float) {
    val w = size.width
    val h = size.height
    val veinColor = if (luminance > 0.45f) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.22f)
    repeat(5) {
        val y1 = rng.nextFloat() * h
        val y2 = rng.nextFloat() * h
        val cx = w * (0.25f + rng.nextFloat() * 0.5f)
        val cy = h * (0.15f + rng.nextFloat() * 0.7f)
        val path = Path().apply {
            moveTo(0f, y1)
            quadraticTo(cx, cy, w, y2)
        }
        drawPath(
            path = path,
            color = veinColor,
            style = Stroke(width = (0.8f + rng.nextFloat() * 1.1f).dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawGlow() {
    val radius = min(size.width, size.height) * 0.78f
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color(0xFFD8FFE4).copy(alpha = 0.14f),
                Color.Transparent,
            ),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = radius.coerceAtLeast(1f),
        ),
    )
}

private fun DrawScope.drawMatte(rng: Mulberry32) {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.04f),
                Color.Black.copy(alpha = 0.10f),
            ),
        ),
    )
    val w = size.width
    val h = size.height
    val count = ((w * h) / 180f).toInt().coerceIn(20, 64)
    repeat(count) { idx ->
        val x = rng.nextFloat() * w
        val y = rng.nextFloat() * h
        drawCircle(
            color = if (idx % 2 == 0) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.06f),
            radius = 0.7.dp.toPx(),
            center = Offset(x, y),
        )
    }
}

private fun DrawScope.drawMetal(rng: Mulberry32) {
    drawRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.Black.copy(alpha = 0.16f),
                0.28f to Color.White.copy(alpha = 0.24f),
                0.52f to Color.Black.copy(alpha = 0.10f),
                0.76f to Color.White.copy(alpha = 0.18f),
                1.00f to Color.Black.copy(alpha = 0.20f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height * 0.45f),
        ),
    )
    val h = size.height
    repeat(8) {
        val y = rng.nextFloat() * h
        drawLine(
            color = Color.White.copy(alpha = 0.08f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 0.7.dp.toPx(),
        )
    }
}

private fun fnv1a32(input: String): UInt {
    var hash = 0x811C9DC5u
    for (byte in input.encodeToByteArray()) {
        hash = hash xor (byte.toUInt() and 0xFFu)
        hash *= 0x01000193u
    }
    return hash
}

private class Mulberry32(initialSeed: UInt) {
    private var state: UInt = if (initialSeed == 0u) 0x6D2B79F5u else initialSeed

    fun nextFloat(): Float {
        state += 0x6D2B79F5u
        var t = state
        t = (t xor (t shr 15)) * (t or 1u)
        t = t xor (t + (t xor (t shr 7)) * (t or 61u))
        t = t xor (t shr 14)
        return (t.toDouble() / 4294967296.0).toFloat()
    }
}
