package com.victormanuel.nozzlecast.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.core.model.AMSTray
import com.victormanuel.nozzlecast.core.model.AMSUnit
import com.victormanuel.nozzlecast.core.model.HMSError
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.ui.theme.localizedLabel
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        modifier = modifier
            .clip(shape)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier
                },
            ),
        shape = shape,
        color = NCColor.CardFill,
        border = BorderStroke(1.dp, NCColor.CardBorder),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun SectionEyebrow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(Locale.ROOT),
        color = NCColor.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = modifier,
    )
}

@Composable
fun PrinterStatusPill(
    state: PrinterState,
    modifier: Modifier = Modifier,
) {
    val color = state.accentColor()
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = state.localizedLabel(),
            color = color,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun HmsAlertPill(
    errors: List<HMSError>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val worstLevel = errors.minOfOrNull { it.level } ?: return
    val color = worstLevel.accentColor()
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.38f), CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = errors.size.toString(),
            color = color,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun FilamentSwatch(
    colorHex: String?,
    colorAlpha: Double = 1.0,
    extraColorHexes: List<String> = emptyList(),
    isMulticolorWheel: Boolean = false,
    isEmpty: Boolean = false,
    isActive: Boolean = false,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    val borderColor = when {
        isActive -> NCColor.Accent
        isEmpty -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.24f)
    }
    val borderWidth = if (isActive) 2.dp else 1.dp

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(borderWidth, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (isEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NCColor.Well),
            )
        } else {
            val primary = parseHexColor(colorHex, colorAlpha)
            val allColors = listOf(primary) + extraColorHexes.map { parseHexColor(it, colorAlpha) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Checkerboard backing for translucent filaments
                if (colorAlpha < 0.99) {
                    val cell = this.size.width / 4f
                    for (row in 0 until 4) {
                        for (col in 0 until 4) {
                            val light = (row + col) % 2 == 0
                            drawRect(
                                color = if (light) Color(0xFF555555) else Color(0xFF2B2B2B),
                                topLeft = Offset(col * cell, row * cell),
                                size = Size(cell, cell),
                            )
                        }
                    }
                }
                if (allColors.size == 1) {
                    drawCircle(color = primary)
                } else if (isMulticolorWheel) {
                    val sweep = 360f / allColors.size
                    allColors.forEachIndexed { idx, c ->
                        drawArc(
                            color = c,
                            startAngle = -90f + idx * sweep,
                            sweepAngle = sweep,
                            useCenter = true,
                        )
                    }
                } else {
                    drawRect(brush = Brush.linearGradient(allColors))
                }
            }
        }
    }
}

@Composable
fun CoverImage(
    bytes: ByteArray?,
    fallbackLabel: String,
    size: Dp = 60.dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = bytes) {
        value = if (bytes != null && bytes.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                runCatching {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        } else {
            null
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(NCColor.PrinterWell)
            .border(1.dp, NCColor.PrinterWellBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = fallbackLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Print,
                contentDescription = fallbackLabel,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(size * 0.42f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmsUnitCard(
    unit: AMSUnit,
    unitTitle: String,
    activeTrayId: Int?,
    spoolResolver: (String?) -> Spool?,
    isExternal: Boolean = false,
    onSlotClick: ((AMSTray) -> Unit)? = null,
    onSlotLongClick: ((AMSTray) -> Unit)? = null,
    /** Shown when the unit can dry and the printer allows control: "Dry filament", or "Stop drying" mid-cycle. */
    onDryingClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = unitTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NCColor.TextPrimary,
                )
                val meta = buildList {
                    unit.humidity?.let { add(stringResource(R.string.ams_humidity_rh, it)) }
                    unit.temperature?.let { add(stringResource(R.string.ams_temp_c, it.toInt())) }
                    if (unit.isDrying) {
                        val dryPrefix = stringResource(R.string.ams_drying_prefix)
                        val dryLabel = buildString {
                            append(dryPrefix)
                            unit.dryFilament?.let { append(" $it") }
                            unit.dryTargetTemp?.let { append(" · ${it}°C") }
                        }
                        add(dryLabel)
                    }
                    unit.feedsRightNozzle?.let { right ->
                        add(stringResource(if (right) R.string.ams_right_nozzle else R.string.ams_left_nozzle))
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        fontSize = 12.sp,
                        color = if (unit.isDrying) NCColor.StatusWarning else NCColor.TextSecondary,
                    )
                }
            }
            if (onDryingClick != null) {
                androidx.compose.material3.TextButton(onClick = onDryingClick) {
                    Text(
                        text = stringResource(if (unit.isDrying) R.string.ams_stop_drying else R.string.ams_dry_filament),
                        color = if (unit.isDrying) NCColor.Destructive else NCColor.AccentLight,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            unit.trays.forEach { tray ->
                val spool = spoolResolver(tray.spoolId)
                val isFeeding = activeTrayId != null && tray.globalId(isExternal = isExternal) == activeTrayId
                AmsSlotTile(
                    tray = tray,
                    spool = spool,
                    isFeeding = isFeeding,
                    slotLabel = if (isExternal) "Ext ${tray.trayIndex + 1}" else "Slot ${tray.trayIndex + 1}",
                    onClick = if (onSlotClick != null) ({ onSlotClick(tray) }) else null,
                    onLongClick = if (onSlotLongClick != null) ({ onSlotLongClick(tray) }) else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AmsSlotTile(
    tray: AMSTray,
    spool: Spool?,
    isFeeding: Boolean,
    slotLabel: String,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val hex = spool?.colorHex ?: tray.rawColorHex
    val alpha = spool?.colorAlpha ?: 1.0
    val extra = spool?.extraColorHexes ?: emptyList()
    val material = spool?.materialWithSubtype ?: tray.rawMaterialLabel
    val isEmpty = !tray.isLoaded && spool == null

    Column(
        modifier = Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isFeeding) NCColor.Accent.copy(alpha = 0.14f) else NCColor.WellAlt)
            .border(
                width = if (isFeeding) 1.5.dp else 1.dp,
                color = if (isFeeding) NCColor.Accent else NCColor.CardBorder,
                shape = RoundedCornerShape(12.dp),
            )
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FilamentSwatch(
            colorHex = hex,
            colorAlpha = alpha,
            extraColorHexes = extra,
            isMulticolorWheel = spool?.subtype.equals("Multicolor", ignoreCase = true),
            isEmpty = isEmpty,
            isActive = isFeeding,
            size = 26.dp,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = material ?: stringResource(if (isEmpty) R.string.tray_empty else R.string.tray_loaded),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (isEmpty) NCColor.TextTertiary else NCColor.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = when {
            spool != null -> "${spool.remainingPercent}%"
            tray.needsAssignment -> stringResource(R.string.tray_unassigned)
            else -> slotLabel
        }
        Text(
            text = sub,
            fontSize = 10.sp,
            color = if (tray.needsAssignment) NCColor.StatusWarning else NCColor.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
