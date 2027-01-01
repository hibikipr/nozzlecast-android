package com.victormanuel.nozzlecast.ui.monitor

import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.QueuedPrint
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import com.victormanuel.nozzlecast.ui.theme.localizedLabel
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Always-on fleet dashboard for a mounted tablet or docked phone: every printer as a tile, the screen kept awake,
 * refreshed every 10 seconds. Tap anywhere to bring the controls back.
 */
@Composable
fun WallModeDialog(state: AppState, appStore: AppStore, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // The dialog's own window decides whether the screen may sleep; it is restored when the dialog goes away.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        androidx.compose.runtime.DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        LaunchedEffect(Unit) {
            while (true) {
                delay(10_000)
                appStore.refresh()
            }
        }

        var lastTap by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var controlsVisible by remember { mutableStateOf(true) }
        LaunchedEffect(lastTap) {
            controlsVisible = true
            delay(6_000)
            controlsVisible = false
        }
        val scope = rememberCoroutineScope()
        val attention = state.printers.count { it.needsAttention || it.state == PrinterState.PAUSED }
        val printing = state.printers.count { it.state == PrinterState.PRINTING }
        val width = LocalConfiguration.current.screenWidthDp
        // A landscape phone has little height: fold the counts into the header and let the strip scroll with the tiles.
        val compact = LocalConfiguration.current.screenHeightDp < 480
        val columns = when {
            width >= 1000 -> 3
            width >= 620 -> 2
            else -> 1
        }
        val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
        var now by remember { mutableStateOf(Date()) }
        LaunchedEffect(Unit) { while (true) { now = Date(); delay(30_000) } }

        Box(
            Modifier.fillMaxSize()
                .background(if (attention > 0) Color(0xFF241A08) else Color(0xFF0B1220))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                    lastTap = System.currentTimeMillis()
                },
        ) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val dim = if (controlsVisible) 1f else 0.35f
                val counts: @Composable (Modifier) -> Unit = { countsModifier ->
                    Row(countsModifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            stringResource(R.string.wall_printing_count, printing),
                            color = if (printing > 0) NCColor.StatusPrinting else NCColor.TextSecondary,
                            fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                        )
                        if (attention > 0) {
                            Text(
                                stringResource(R.string.wall_attention_count, attention),
                                color = NCColor.StatusWarning, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(timeFormat.format(now), color = NCColor.TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    if (compact) counts(Modifier)
                    Box(Modifier.weight(1f))
                    Text(
                        stringResource(R.string.wall_refresh),
                        color = NCColor.TextPrimary.copy(alpha = dim), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                            .clickable { lastTap = System.currentTimeMillis(); scope.launch { appStore.refresh() } }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                    Text(
                        stringResource(R.string.wall_exit),
                        color = NCColor.TextPrimary.copy(alpha = dim), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = onDismiss).padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
                if (!compact) counts(Modifier.fillMaxWidth().padding(horizontal = 16.dp))

                val next = state.queue.firstOrNull { it.status == QueuedPrint.Status.PENDING }
                val strip: @Composable () -> Unit = {
                    if (state.queueTodoCount > 0 || next != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (state.queueTodoCount > 0) {
                                Text(stringResource(R.string.wall_need_action, state.queueTodoCount), color = NCColor.StatusWarning, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            next?.let {
                                Text(stringResource(R.string.wall_next, it.name), color = NCColor.TextPrimary, fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                ) {
                    items(state.printers, key = { it.id }) { printer ->
                        WallTile(printer, appStore) { lastTap = System.currentTimeMillis() }
                    }
                    if (compact) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, key = "wall-strip") { strip() }
                    }
                }
                if (!compact) strip()

            }
        }
    }
}

@Composable
private fun WallTile(printer: Printer, appStore: AppStore, onTouch: () -> Unit) {
    val scope = rememberCoroutineScope()
    val running = printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.07f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(printer.name, color = NCColor.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "${printer.model} · ${printer.state.localizedLabel()}",
                    color = printer.state.accentColor(), fontSize = 12.5.sp, maxLines = 1,
                )
                printer.jobFileName?.takeIf { running }?.let {
                    Text(it.removeSuffix(".3mf").removeSuffix(".gcode"), color = NCColor.TextSecondary, fontSize = 12.5.sp, maxLines = 1)
                }
            }
            if (printer.needsAttention) {
                Text("!", color = NCColor.StatusWarning, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (running) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val progress = (printer.progress ?: 0.0).toFloat().coerceIn(0f, 1f)
                val color = printer.state.accentColor()
                Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(60.dp)) {
                        val stroke = 6.dp.toPx()
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(Color.White.copy(alpha = 0.1f), 0f, 360f, false, Offset(stroke / 2, stroke / 2), arc, style = Stroke(stroke))
                        drawArc(color, -90f, 360f * progress, false, Offset(stroke / 2, stroke / 2), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Text("${(progress * 100).roundToInt()}%", color = NCColor.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    printer.etaDescription?.let { Text(it, color = NCColor.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                    val cur = printer.currentLayer
                    val total = printer.totalLayers
                    if (cur != null && total != null && total > 0) {
                        Text(stringResource(R.string.wall_layer, cur, total), color = NCColor.TextSecondary, fontSize = 12.5.sp)
                    }
                }
            }
        }
        val temps = buildList {
            add("\u2668 ${printer.nozzle.current}\u00B0")
            add("\u25A6 ${printer.bed.current}\u00B0")
            printer.chamber?.let { add("\u25CC ${it.current}\u00B0") }
        }
        Text(temps.joinToString("   "), color = NCColor.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WallButton(
                stringResource(if (printer.lightOn) R.string.wall_light_on else R.string.wall_light_off),
                Modifier.weight(1f),
                highlighted = printer.lightOn,
            ) { onTouch(); scope.launch { appStore.setChamberLight(printer.id, !printer.lightOn) } }
            if (running && appStore.canPauseOrResume(printer)) {
                WallButton(
                    stringResource(if (printer.state == PrinterState.PRINTING) R.string.wall_pause else R.string.wall_resume),
                    Modifier.weight(1f),
                    highlighted = printer.state == PrinterState.PAUSED,
                ) {
                    onTouch()
                    scope.launch {
                        if (printer.state == PrinterState.PRINTING) appStore.pausePrinter(printer.id) else appStore.resumePrinter(printer.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun WallButton(text: String, modifier: Modifier, highlighted: Boolean, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.07f)).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (highlighted) NCColor.AccentLight else NCColor.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
