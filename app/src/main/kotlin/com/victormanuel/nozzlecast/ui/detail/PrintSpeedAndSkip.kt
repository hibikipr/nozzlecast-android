package com.victormanuel.nozzlecast.ui.detail

import androidx.compose.ui.draw.alpha
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.PrintSpeedLevel
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrintableObjectsSnapshot
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch

private fun PrintSpeedLevel.titleRes(): Int = when (this) {
    PrintSpeedLevel.SILENT -> R.string.detail_speed_silent
    PrintSpeedLevel.STANDARD -> R.string.detail_speed_standard
    PrintSpeedLevel.SPORT -> R.string.detail_speed_sport
    PrintSpeedLevel.LUDICROUS -> R.string.detail_speed_ludicrous
}

/** The four speed profiles. Bambu firmware only takes them with Developer LAN mode on. */
@Composable
internal fun PrintSpeedCard(printer: Printer, onSelect: (PrintSpeedLevel) -> Unit) {
    val locked = printer.lacksDeveloperMode
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionEyebrow(text = stringResource(R.string.detail_speed))
            printer.speedLevel?.let { Text("· ${it.percent}%", fontSize = 12.sp, color = NCColor.TextTertiary) }
            Box(modifier = Modifier.weight(1f))
            if (locked) Text(stringResource(R.string.detail_speed_dev_lan_off), fontSize = 11.sp, color = NCColor.StatusWarning)
        }
        Row(modifier = Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PrintSpeedLevel.entries.forEach { level ->
                val selected = printer.speedLevel == level
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (selected) NCColor.Accent else NCColor.WellAlt)
                        .clickable(enabled = !locked) { onSelect(level) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(level.titleRes()),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) NCColor.OnAccent else if (locked) NCColor.TextTertiary else NCColor.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Lists the plate's objects so failed ones can be excluded mid-print: a top-down plate picture with numbered pins
 * (tap to mark) above the same objects as a checklist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SkipObjectsSheet(printer: Printer, appStore: AppStore, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<PrintableObjectsSnapshot?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var reloads by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var confirming by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val locked = printer.lacksDeveloperMode
    var plate by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(printer.id) {
        plate = runCatching {
            appStore.fetchPlateImage(printer.id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }.getOrNull()
    }

    LaunchedEffect(printer.id, reloads) {
        loadFailed = false
        try {
            snapshot = appStore.fetchPrintableObjects(printer.id, reload = reloads > 0)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            loadFailed = true
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.detail_skip_objects), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (locked) Text(stringResource(R.string.skip_objects_dev_lan), fontSize = 13.sp, color = NCColor.StatusWarning)
            feedback?.let { Text(it, fontSize = 13.sp, color = NCColor.StatusPrinting) }
            val loaded = snapshot
            when {
                loadFailed -> {
                    Text(stringResource(R.string.skip_objects_load_failed), fontSize = 14.sp, color = NCColor.TextSecondary)
                    TextButton(onClick = { reloads += 1 }) { Text(stringResource(R.string.action_retry), color = NCColor.AccentLight) }
                }
                loaded == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = NCColor.AccentLight)
                }
                loaded.objects.isEmpty() -> Text(stringResource(R.string.skip_objects_none), fontSize = 14.sp, color = NCColor.TextSecondary)
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow(text = stringResource(R.string.skip_objects_list_header, loaded.total))
                        if (loaded.skippedCount > 0) {
                            Text(stringResource(R.string.skip_objects_skipped_count, loaded.skippedCount), fontSize = 12.sp, color = NCColor.TextTertiary)
                        }
                    }
                    if (loaded.objects.any { it.x != null && it.y != null }) {
                        Text(stringResource(R.string.skip_objects_plate_hint), fontSize = 12.5.sp, color = NCColor.TextSecondary)
                        PlateMap(
                            snapshot = loaded,
                            plate = plate,
                            selected = selected,
                            enabled = !locked && !submitting,
                            onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                        )
                    }
                    loaded.objects.forEachIndexed { index, obj ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !obj.skipped && !locked && !submitting) {
                                    selected = if (obj.id in selected) selected - obj.id else selected + obj.id
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = obj.skipped || obj.id in selected,
                                onCheckedChange = null,
                                enabled = !obj.skipped && !locked && !submitting,
                            )
                            Text(
                                "${index + 1}  ${obj.name}",
                                modifier = Modifier.padding(start = 10.dp),
                                fontSize = 15.sp,
                                color = if (obj.skipped) NCColor.TextTertiary else NCColor.TextPrimary,
                                textDecoration = if (obj.skipped) TextDecoration.LineThrough else null,
                            )
                        }
                    }
                    // Always laid out, so the sheet doesn't grow (and move the pins) when the first object is picked.
                    if (!locked) {
                        TextButton(
                            onClick = { confirming = true },
                            enabled = !submitting && selected.isNotEmpty(),
                            modifier = Modifier.alpha(if (selected.isEmpty()) 0f else 1f),
                        ) {
                            Text(stringResource(R.string.skip_objects_submit, selected.size), color = NCColor.StatusError, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.skip_objects_confirm_title)) },
            text = { Text(stringResource(R.string.skip_objects_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    submitting = true
                    scope.launch {
                        try {
                            feedback = appStore.skipObjects(printer.id, selected.sorted())
                            selected = emptySet()
                            reloads += 1
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            feedback = e.message
                        }
                        submitting = false
                    }
                }) { Text(stringResource(R.string.skip_objects_action), color = NCColor.StatusError) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** The plate picture with one numbered pin per object; pins of skipped objects are grey, picked ones red. */
@Composable
private fun PlateMap(
    snapshot: PrintableObjectsSnapshot,
    plate: ImageBitmap?,
    selected: Set<Int>,
    enabled: Boolean,
    onToggle: (Int) -> Unit,
) {
    val pin = 30.dp
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.35f)),
    ) {
        if (plate != null) {
            Image(
                bitmap = plate,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alpha = 0.88f,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val step = size.width / 8
                for (i in 1 until 8) {
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(i * step, 0f), Offset(i * step, size.height), 1f)
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, i * step), Offset(size.width, i * step), 1f)
                }
            }
        }
        snapshot.objects.forEachIndexed { index, obj ->
            val pos = snapshot.normalizedPosition(obj) ?: return@forEachIndexed
            val picked = obj.id in selected
            val color = when {
                obj.skipped -> Color.Gray.copy(alpha = 0.45f)
                picked -> NCColor.StatusError
                else -> NCColor.StatusPrinting
            }
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * pos.first.toFloat() - pin / 2, y = maxHeight * pos.second.toFloat() - pin / 2)
                    .size(pin)
                    .clip(CircleShape)
                    .background(color)
                    .border(if (picked) 2.5.dp else 1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                    .clickable(enabled = enabled && !obj.skipped) { onToggle(obj.id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (picked) "✕" else "${index + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
