package com.victormanuel.nozzlecast.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.core.model.AMSUnit
import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.MaintenanceTask
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.AmsUnitCard
import com.victormanuel.nozzlecast.ui.components.CoverImage
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.HmsAlertPill
import com.victormanuel.nozzlecast.ui.components.PrinterStatusPill
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterDetailScreen(
    printerId: String,
    state: AppState,
    appStore: AppStore,
    hmsLookup: HmsCodeLookup,
    onBack: () -> Unit,
    onOpenCamera: (String) -> Unit,
) {
    val printer = state.printers.firstOrNull { it.id == printerId }
    val scope = rememberCoroutineScope()
    var showHmsSheet by remember { mutableStateOf(false) }
    var showAiSheet by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = NCColor.CanvasBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NCColor.CanvasBackground,
                    titleContentColor = NCColor.TextPrimary,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = printer?.name ?: "Printer",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        printer?.let {
                            Text(
                                text = it.statusSubtitle,
                                fontSize = 12.sp,
                                color = NCColor.TextSecondary,
                            )
                        }
                    }
                },
                actions = {
                    if (!state.isShowingDemoData) {
                        IconButton(
                            onClick = { scope.launch { appStore.refresh() } },
                            enabled = !state.isRefreshing,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Refresh",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (printer == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Printer not found.",
                    color = NCColor.TextSecondary,
                )
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") {
                HeroCard(
                    printer = printer,
                    coverBytes = state.coverImages[printer.id],
                    isDemoMode = state.isShowingDemoData,
                    onOpenCamera = { onOpenCamera(printer.id) },
                )
            }

            if (printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED) {
                item(key = "active-job") {
                    ActiveJobCard(printer = printer)
                }
            }

            if (printer.hmsErrors.isNotEmpty() || printer.aiDetectionEnabled) {
                item(key = "alerts-obico") {
                    AlertsAndAiCard(
                        printer = printer,
                        onOpenHms = { showHmsSheet = true },
                        onOpenAi = { showAiSheet = true },
                    )
                }
            }

            item(key = "temps-fans") {
                TempsAndFansCard(printer = printer)
            }

            if (printer.amsUnits.isNotEmpty()) {
                item(key = "ams-header") {
                    SectionEyebrow(
                        text = "AMS & Filament",
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                }
                printer.amsUnits.forEach { unit ->
                    item(key = "ams-${unit.id}") {
                        AmsUnitCard(
                            unit = unit,
                            unitTitle = printer.amsUnitName(unit.index)
                                ?: AMSUnit.fallbackName(unit.index),
                            activeTrayId = printer.activeTrayId,
                            spoolResolver = appStore::spoolById,
                        )
                    }
                }
            }

            if (printer.externalTrays.isNotEmpty()) {
                item(key = "external-trays") {
                    AmsUnitCard(
                        unit = AMSUnit(index = -1, trays = printer.externalTrays),
                        unitTitle = "External Spool",
                        activeTrayId = printer.activeTrayId,
                        spoolResolver = appStore::spoolById,
                        isExternal = true,
                    )
                }
            }

            printer.smartPlug?.let { plug ->
                item(key = "smart-plug") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Power,
                                    contentDescription = null,
                                    tint = if (plug.isOn) NCColor.StatusPrinting else NCColor.TextTertiary,
                                )
                                Column {
                                    Text(
                                        text = plug.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = if (plug.isOn) "Smart plug on" else "Smart plug off",
                                        fontSize = 12.sp,
                                        color = NCColor.TextSecondary,
                                    )
                                }
                            }
                            plug.watts?.let { watts ->
                                Text(
                                    text = "${watts.roundToInt()} W",
                                    fontWeight = FontWeight.SemiBold,
                                    color = NCColor.TextPrimary,
                                )
                            }
                        }
                    }
                }
            }

            if (printer.totalPrintHours != null || printer.maintenanceTasks.isNotEmpty()) {
                item(key = "maintenance") {
                    MaintenanceCard(printer = printer)
                }
            }
        }
    }

    if (showHmsSheet && printer != null) {
        HmsWarningsSheet(
            printerName = printer.name,
            errors = printer.hmsErrors,
            hmsLookup = hmsLookup,
            onDismiss = { showHmsSheet = false },
        )
    }

    if (showAiSheet && printer != null) {
        AiDetectionSheet(
            printerName = printer.name,
            isMonitoring = printer.aiMonitoringActive,
            lastError = printer.aiLastError,
            onDismiss = { showAiSheet = false },
        )
    }
}

@Composable
private fun HeroCard(
    printer: Printer,
    coverBytes: ByteArray?,
    isDemoMode: Boolean,
    onOpenCamera: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                bytes = coverBytes,
                fallbackLabel = printer.name,
                size = 84.dp,
                cornerRadius = 14.dp,
            )
            Spacer(modifier = Modifier.size(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrinterStatusPill(state = printer.state)
                    if (printer.hmsErrors.isNotEmpty()) {
                        HmsAlertPill(errors = printer.hmsErrors)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                val meta = buildList {
                    printer.firmwareVersion?.let { add("FW $it") }
                    printer.wifiSignalDBm?.let { add("$it dBm") }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        fontSize = 12.sp,
                        color = NCColor.TextSecondary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onOpenCamera,
            enabled = !isDemoMode && printer.state != PrinterState.OFFLINE,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NCColor.Accent,
                contentColor = NCColor.OnAccent,
                disabledContainerColor = NCColor.WellAlt,
                disabledContentColor = NCColor.TextTertiary,
            ),
        ) {
            Icon(
                imageVector = Icons.Filled.Videocam,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = if (isDemoMode) "Live Camera (Demo Unavailable)" else "Live Camera",
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ActiveJobCard(printer: Printer) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = "Current Print")
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = BambuddyMapper.printDisplayName(printer.jobFileName) ?: "Active print",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = NCColor.TextPrimary,
        )

        printer.stageDetail?.let { stage ->
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stage,
                fontSize = 13.sp,
                color = NCColor.AccentLight,
            )
        }

        printer.progress?.let { p ->
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { p.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = if (printer.state == PrinterState.PAUSED) NCColor.StatusWarning else NCColor.Accent,
                trackColor = NCColor.Well,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${(p * 100).roundToInt()}%",
                    fontWeight = FontWeight.Bold,
                    color = NCColor.TextPrimary,
                )
                if (printer.currentLayer != null && printer.totalLayers != null) {
                    Text(
                        text = "Layer ${printer.currentLayer} / ${printer.totalLayers}",
                        fontSize = 13.sp,
                        color = NCColor.TextSecondary,
                    )
                }
                printer.etaDescription?.let { eta ->
                    Text(
                        text = "$eta left",
                        fontSize = 13.sp,
                        color = NCColor.TextSecondary,
                    )
                }
            }
        }

        if (printer.lacksDeveloperMode) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Developer LAN mode is off — printer control commands are refused by firmware.",
                fontSize = 12.sp,
                color = NCColor.StatusWarning,
            )
        }
    }
}

@Composable
private fun AlertsAndAiCard(
    printer: Printer,
    onOpenHms: () -> Unit,
    onOpenAi: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        if (printer.hmsErrors.isNotEmpty()) {
            val worstColor = printer.alertLevel?.accentColor() ?: NCColor.StatusWarning
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = worstColor,
                    )
                    Column {
                        Text(
                            text = "${printer.hmsErrors.size} HMS alert${if (printer.hmsErrors.size == 1) "" else "s"}",
                            fontWeight = FontWeight.SemiBold,
                            color = worstColor,
                        )
                        Text(
                            text = printer.hmsErrors.first().description ?: printer.hmsErrors.first().displayCode,
                            fontSize = 12.sp,
                            color = NCColor.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(onClick = onOpenHms) {
                    Text("Inspect", color = NCColor.AccentLight)
                }
            }
        }

        if (printer.hmsErrors.isNotEmpty() && printer.aiDetectionEnabled) {
            HorizontalDivider(
                color = NCColor.Divider,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }

        if (printer.aiDetectionEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Visibility,
                        contentDescription = null,
                        tint = if (printer.aiMonitoringActive) NCColor.StatusPrinting else NCColor.TextSecondary,
                    )
                    Column {
                        Text(
                            text = "AI Failure Detection",
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.TextPrimary,
                        )
                        Text(
                            text = if (printer.aiMonitoringActive) "Monitoring active print" else "Idle",
                            fontSize = 12.sp,
                            color = if (printer.aiMonitoringActive) NCColor.StatusPrinting else NCColor.TextSecondary,
                        )
                    }
                }
                TextButton(onClick = onOpenAi) {
                    Text("Details", color = NCColor.AccentLight)
                }
            }
        }
    }
}

@Composable
private fun TempsAndFansCard(printer: Printer) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = "Temperatures & Fans")
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricWell(
                label = if (printer.rightNozzle != null) "Left Nozzle" else "Nozzle",
                value = "${printer.nozzle.current}°C",
                target = printer.nozzle.target?.let { "/ $it°" },
                modifier = Modifier.weight(1f),
            )
            printer.rightNozzle?.let { right ->
                MetricWell(
                    label = "Right Nozzle",
                    value = "${right.current}°C",
                    target = right.target?.let { "/ $it°" },
                    modifier = Modifier.weight(1f),
                )
            }
            MetricWell(
                label = "Bed",
                value = "${printer.bed.current}°C",
                target = printer.bed.target?.let { "/ $it°" },
                modifier = Modifier.weight(1f),
            )
            printer.chamber?.let { chamber ->
                MetricWell(
                    label = "Chamber",
                    value = "${chamber.current}°C",
                    target = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val fanItems = buildList {
            printer.fanSpeeds.partCooling?.let { add("Part $it%") }
            printer.fanSpeeds.auxiliary?.let { add("Aux $it%") }
            printer.fanSpeeds.chamber?.let { add("Chamber $it%") }
            add(if (printer.lightOn) "Light On" else "Light Off")
            if (printer.doorOpen) add("Door Open")
        }
        if (fanItems.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = fanItems.joinToString(" · "),
                fontSize = 12.5.sp,
                color = NCColor.TextSecondary,
            )
        }
    }
}

@Composable
private fun MetricWell(
    label: String,
    value: String,
    target: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NCColor.WellAlt)
            .padding(10.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = NCColor.TextTertiary,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = NCColor.TextPrimary,
        )
        if (target != null) {
            Text(
                text = target,
                fontSize = 11.sp,
                color = NCColor.TextSecondary,
            )
        }
    }
}

@Composable
private fun MaintenanceCard(printer: Printer) {
    val context = LocalContext.current
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    tint = NCColor.TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                SectionEyebrow(text = "Maintenance")
            }
            printer.totalPrintHours?.let { hours ->
                Text(
                    text = String.format(Locale.US, "%.0f print hrs", hours),
                    fontSize = 12.sp,
                    color = NCColor.TextSecondary,
                )
            }
        }

        if (printer.maintenanceTasks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                printer.maintenanceTasks.forEach { task ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = task.name,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = NCColor.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            val unit = when (task.interval) {
                                is MaintenanceTask.Interval.Days -> "d"
                                is MaintenanceTask.Interval.PrintHours -> "h"
                            }
                            val statusText = if (task.isDue) {
                                "Due"
                            } else {
                                "${task.remaining.roundToInt()}$unit left"
                            }
                            Text(
                                text = statusText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    task.isDue -> NCColor.StatusError
                                    task.isWarning -> NCColor.StatusWarning
                                    else -> NCColor.TextSecondary
                                },
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { task.progress.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = when {
                                task.isDue -> NCColor.StatusError
                                task.isWarning -> NCColor.StatusWarning
                                else -> NCColor.Accent
                            },
                            trackColor = NCColor.Well,
                        )
                        task.wikiUrl?.let { url ->
                            TextButton(
                                onClick = {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                },
                                contentPadding = PaddingValues(0.dp),
                            ) {
                                Text(
                                    text = "Maintenance guide",
                                    fontSize = 11.5.sp,
                                    color = NCColor.AccentLight,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
