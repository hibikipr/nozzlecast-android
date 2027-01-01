package com.victormanuel.nozzlecast.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.core.model.AMSUnit
import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.MaintenanceTask
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.ToolSlot
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.AmsUnitCard
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.HmsAlertPill
import com.victormanuel.nozzlecast.ui.components.PrinterArtworkOrCover
import com.victormanuel.nozzlecast.ui.components.PrinterStatusPill
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private data class SlotSelection(
    val amsIndex: Int,
    val trayIndex: Int,
)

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
    var showSkipObjects by remember { mutableStateOf(false) }
    var showAiSheet by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }
    var assignSlot by remember { mutableStateOf<SlotSelection?>(null) }
    var rereadSlot by remember { mutableStateOf<SlotSelection?>(null) }
    var dryingUnit by remember { mutableStateOf<AMSUnit?>(null) }
    var pendingMaintenance by remember { mutableStateOf<MaintenanceTask?>(null) }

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
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = printer?.name ?: stringResource(R.string.printer_fallback_name),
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
                                contentDescription = stringResource(R.string.action_refresh),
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
                    text = stringResource(R.string.detail_printer_not_found),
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
                    ActiveJobCard(printer = printer, showDevLanWarning = !appStore.canPauseOrResume(printer) && !appStore.canStop(printer))
                }
            }

            if (printer.state != PrinterState.OFFLINE) {
                item(key = "controls") {
                    ControlsCard(
                        printer = printer,
                        canPauseOrResume = appStore.canPauseOrResume(printer),
                        canStop = appStore.canStop(printer),
                        onPause = { scope.launch { appStore.pausePrinter(printer.id) } },
                        onResume = { scope.launch { appStore.resumePrinter(printer.id) } },
                        onRequestStop = { showStopConfirm = true },
                        onClearPlate = { scope.launch { appStore.clearPlate(printer.id) } },
                        onHomeAxes = { scope.launch { appStore.homeAxes(printer.id) } },
                        onToggleLight = { on -> scope.launch { appStore.setChamberLight(printer.id, on) } },
                    )
                }
            }

            if (printer.state != PrinterState.OFFLINE) {
                item(key = "speed") {
                    PrintSpeedCard(printer = printer, onSelect = { level -> scope.launch { appStore.setPrintSpeed(printer.id, level) } })
                }
            }

            if ((printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED) &&
                ((printer.printableObjectsCount ?: 0) > 1 || printer.allowSkipParts == true)
            ) {
                item(key = "skip-objects") {
                    GlassCard(modifier = Modifier.fillMaxWidth().clickable { showSkipObjects = true }) {
                        val count = printer.printableObjectsCount ?: 0
                        Text(
                            if (count > 0) stringResource(R.string.detail_skip_objects_count, count) else stringResource(R.string.detail_skip_objects),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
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

            if (printer.toolSlots.isNotEmpty()) {
                item(key = "tools") {
                    ToolSlotsCard(toolSlots = printer.toolSlots)
                }
            }

            if (printer.amsUnits.isNotEmpty()) {
                item(key = "ams-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionEyebrow(text = stringResource(R.string.detail_ams_filament))
                        Text(
                            text = stringResource(R.string.detail_ams_hint),
                            fontSize = 11.sp,
                            color = NCColor.TextTertiary,
                        )
                    }
                }
                printer.amsUnits.forEach { unit ->
                    item(key = "ams-${unit.id}") {
                        AmsUnitCard(
                            unit = unit,
                            unitTitle = printer.amsUnitName(unit.index)
                                ?: AMSUnit.fallbackName(unit.index),
                            activeTrayId = printer.activeTrayId,
                            spoolResolver = appStore::spoolById,
                            // Units that can dry report humidity (AMS 2 Pro, AMS HT, rack units); an AMS Lite
                            // doesn't. The server has the final say: its drying-plan route answers 400.
                            onDryingClick = if (appStore.canControlDrying(printer.id) &&
                                (unit.humidity != null || unit.isHT || unit.rack != null)
                            ) {
                                {
                                    if (unit.isDrying) {
                                        scope.launch { appStore.stopDrying(printer.id, unit.index) }
                                    } else {
                                        dryingUnit = unit
                                    }
                                }
                            } else {
                                null
                            },
                            onSlotClick = { tray ->
                                assignSlot = SlotSelection(unit.index, tray.trayIndex)
                            },
                            onSlotLongClick = { tray ->
                                // The slot refresh route is Bambu-only: a PrintBuddy server has no
                                // AMS behind its Klipper or Prusa printers (Bambu ones keep it).
                                if (printer.isBambuProvider) {
                                    rereadSlot = SlotSelection(unit.index, tray.trayIndex)
                                }
                            },
                        )
                    }
                }
            }

            if (printer.externalTrays.isNotEmpty()) {
                item(key = "external-trays") {
                    AmsUnitCard(
                        unit = AMSUnit(index = -1, trays = printer.externalTrays),
                        unitTitle = stringResource(R.string.detail_external_spool),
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
                                modifier = Modifier.weight(1f),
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
                                    val sub = buildList {
                                        add(
                                            stringResource(
                                                if (plug.isOn) R.string.detail_smart_plug_on else R.string.detail_smart_plug_off,
                                            ),
                                        )
                                        plug.watts?.let { add("${it.roundToInt()} W") }
                                    }.joinToString(" · ")
                                    Text(
                                        text = sub,
                                        fontSize = 12.sp,
                                        color = NCColor.TextSecondary,
                                    )
                                }
                            }
                            Switch(
                                checked = plug.isOn,
                                onCheckedChange = { checked ->
                                    scope.launch { appStore.setSmartPlug(printer.id, checked) }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = NCColor.OnAccent,
                                    checkedTrackColor = NCColor.Accent,
                                ),
                            )
                        }
                    }
                }
            }

            if (printer.totalPrintHours != null || printer.maintenanceTasks.isNotEmpty()) {
                item(key = "maintenance") {
                    MaintenanceCard(
                        printer = printer,
                        onMarkDone = { task -> pendingMaintenance = task },
                    )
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

    if (showSkipObjects && printer != null) {
        SkipObjectsSheet(printer = printer, appStore = appStore, onDismiss = { showSkipObjects = false })
    }

    if (showAiSheet && printer != null) {
        AiDetectionSheet(
            printerName = printer.name,
            isMonitoring = printer.aiMonitoringActive,
            lastError = printer.aiLastError,
            onDismiss = { showAiSheet = false },
        )
    }

    val currentAssign = assignSlot
    if (currentAssign != null && printer != null) {
        AmsAssignSheet(
            printer = printer,
            amsIndex = currentAssign.amsIndex,
            trayIndex = currentAssign.trayIndex,
            spools = state.spools,
            appStore = appStore,
            onDismiss = { assignSlot = null },
        )
    }

    if (showStopConfirm && printer != null) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            title = { Text(stringResource(R.string.detail_stop_print_title)) },
            text = { Text(stringResource(R.string.detail_stop_print_message, printer.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showStopConfirm = false
                        scope.launch { appStore.stopPrinter(printer.id) }
                    },
                ) {
                    Text(stringResource(R.string.detail_stop_print_confirm), color = NCColor.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) {
                    Text(stringResource(R.string.detail_keep_printing), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    val currentDrying = dryingUnit
    if (currentDrying != null && printer != null) {
        DryingSheet(
            appStore = appStore,
            printerId = printer.id,
            unitTitle = printer.amsUnitName(currentDrying.index) ?: AMSUnit.fallbackName(currentDrying.index),
            amsIndex = currentDrying.index,
            onDismiss = { dryingUnit = null },
        )
    }

    val currentReread = rereadSlot
    if (currentReread != null && printer != null) {
        val unitName = printer.amsUnitName(currentReread.amsIndex) ?: AMSUnit.fallbackName(currentReread.amsIndex)
        AlertDialog(
            onDismissRequest = { rereadSlot = null },
            title = { Text(stringResource(R.string.detail_reread_rfid_title)) },
            text = { Text(stringResource(R.string.detail_reread_rfid_message, printer.name, unitName, currentReread.trayIndex + 1)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val slot = currentReread
                        rereadSlot = null
                        scope.launch { appStore.rereadRfid(printer.id, slot.amsIndex, slot.trayIndex) }
                    },
                ) {
                    Text(stringResource(R.string.detail_reread_rfid_confirm), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { rereadSlot = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    val currentMaint = pendingMaintenance
    if (currentMaint != null && printer != null) {
        AlertDialog(
            onDismissRequest = { pendingMaintenance = null },
            title = { Text(stringResource(R.string.detail_mark_maintenance_title)) },
            text = { Text(stringResource(R.string.detail_mark_maintenance_message, currentMaint.name, printer.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val task = currentMaint
                        pendingMaintenance = null
                        scope.launch { appStore.performMaintenance(printer.id, task.id) }
                    },
                ) {
                    Text(stringResource(R.string.detail_mark_maintenance_confirm), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingMaintenance = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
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
            PrinterArtworkOrCover(
                printer = printer,
                coverBytes = coverBytes,
                preferCover = true,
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
                text = stringResource(if (isDemoMode) R.string.detail_live_camera_demo_unavailable else R.string.detail_live_camera),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ControlsCard(
    printer: Printer,
    canPauseOrResume: Boolean,
    canStop: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRequestStop: () -> Unit,
    onClearPlate: () -> Unit,
    onHomeAxes: () -> Unit,
    onToggleLight: (Boolean) -> Unit,
) {
    val isActiveJob = printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED
    val canHome = printer.state == PrinterState.IDLE ||
        printer.state == PrinterState.FINISHED ||
        printer.state == PrinterState.FAILED
    val firmwareEnabled = !printer.lacksDeveloperMode

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = stringResource(R.string.detail_controls))
        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (printer.state == PrinterState.PRINTING) {
                OutlinedButton(onClick = onPause, enabled = canPauseOrResume) {
                    Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.detail_pause))
                }
            } else if (printer.state == PrinterState.PAUSED) {
                Button(
                    onClick = onResume,
                    enabled = canPauseOrResume,
                    colors = ButtonDefaults.buttonColors(containerColor = NCColor.Accent),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.detail_resume))
                }
            }

            if (isActiveJob) {
                OutlinedButton(
                    onClick = onRequestStop,
                    enabled = canStop,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NCColor.Destructive),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.detail_stop))
                }
            }

            if (printer.awaitingPlateClear) {
                Button(
                    onClick = onClearPlate,
                    colors = ButtonDefaults.buttonColors(containerColor = NCColor.Accent),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.detail_plate_cleared))
                }
            }

            if (canHome) {
                OutlinedButton(onClick = onHomeAxes, enabled = firmwareEnabled) {
                    Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.detail_home_axes))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = NCColor.Divider)
        Spacer(modifier = Modifier.height(10.dp))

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
                    imageVector = Icons.Filled.Lightbulb,
                    contentDescription = null,
                    tint = if (printer.lightOn) NCColor.StatusWarning else NCColor.TextTertiary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.detail_chamber_light),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = NCColor.TextPrimary,
                )
            }
            Switch(
                checked = printer.lightOn,
                onCheckedChange = onToggleLight,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NCColor.OnAccent,
                    checkedTrackColor = NCColor.Accent,
                ),
            )
        }
    }
}

@Composable
private fun ActiveJobCard(printer: Printer, showDevLanWarning: Boolean) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = stringResource(R.string.detail_current_print))
        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = BambuddyMapper.printDisplayName(printer.jobFileName) ?: stringResource(R.string.detail_active_print_fallback),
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
                val currentLayer = printer.currentLayer
                val totalLayers = printer.totalLayers
                if (currentLayer != null && totalLayers != null) {
                    Text(
                        text = stringResource(R.string.detail_layer_counter, currentLayer, totalLayers),
                        fontSize = 13.sp,
                        color = NCColor.TextSecondary,
                    )
                }
                printer.etaDescription?.let { eta ->
                    Text(
                        text = stringResource(R.string.detail_time_left, eta),
                        fontSize = 13.sp,
                        color = NCColor.TextSecondary,
                    )
                }
            }
        }

        if (printer.lacksDeveloperMode && showDevLanWarning) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.detail_dev_lan_controls_warning),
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
                            text = pluralStringResource(R.plurals.detail_hms_alert_count, printer.hmsErrors.size, printer.hmsErrors.size),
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
                    Text(stringResource(R.string.detail_inspect), color = NCColor.AccentLight)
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
                            text = stringResource(R.string.detail_ai_failure_detection),
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.TextPrimary,
                        )
                        Text(
                            text = stringResource(if (printer.aiMonitoringActive) R.string.detail_ai_monitoring_active else R.string.ai_status_idle),
                            fontSize = 12.sp,
                            color = if (printer.aiMonitoringActive) NCColor.StatusPrinting else NCColor.TextSecondary,
                        )
                    }
                }
                TextButton(onClick = onOpenAi) {
                    Text(stringResource(R.string.detail_details), color = NCColor.AccentLight)
                }
            }
        }
    }
}

@Composable
private fun TempsAndFansCard(printer: Printer) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = stringResource(R.string.detail_temperatures_fans))
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricWell(
                label = stringResource(if (printer.rightNozzle != null) R.string.detail_left_nozzle else R.string.detail_nozzle),
                value = "${printer.nozzle.current}°C",
                target = printer.nozzle.target?.let { "/ $it°" },
                modifier = Modifier.weight(1f),
            )
            printer.rightNozzle?.let { right ->
                MetricWell(
                    label = stringResource(R.string.detail_right_nozzle),
                    value = "${right.current}°C",
                    target = right.target?.let { "/ $it°" },
                    modifier = Modifier.weight(1f),
                )
            }
            MetricWell(
                label = stringResource(R.string.detail_bed),
                value = "${printer.bed.current}°C",
                target = printer.bed.target?.let { "/ $it°" },
                modifier = Modifier.weight(1f),
            )
            printer.chamber?.let { chamber ->
                MetricWell(
                    label = stringResource(R.string.detail_chamber),
                    value = "${chamber.current}°C",
                    target = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val fanItems = buildList {
            printer.fanSpeeds.partCooling?.let { add(stringResource(R.string.detail_fan_part, it)) }
            printer.fanSpeeds.auxiliary?.let { add(stringResource(R.string.detail_fan_aux, it)) }
            printer.fanSpeeds.chamber?.let { add(stringResource(R.string.detail_fan_chamber, it)) }
            add(stringResource(if (printer.lightOn) R.string.detail_light_on else R.string.detail_light_off))
            if (printer.doorOpen) add(stringResource(R.string.detail_door_open))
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

/** The tools of a multi-tool Klipper printer: which is active, its nozzle, and what its sensors say. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolSlotsCard(toolSlots: List<ToolSlot>) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        SectionEyebrow(text = stringResource(R.string.detail_tools))
        Spacer(modifier = Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            toolSlots.forEach { slot ->
                val detail = buildList {
                    if (slot.nozzleDiameter.isNotEmpty()) add("${slot.nozzleDiameter} mm")
                    if (slot.isActive) add(stringResource(R.string.detail_tool_active))
                    if (slot.isDocked == true) add(stringResource(R.string.detail_tool_docked))
                    slot.filamentPresent?.let {
                        add(stringResource(if (it) R.string.detail_tool_filament_loaded else R.string.detail_tool_no_filament))
                    }
                }.joinToString(" · ")
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(NCColor.WellAlt)
                        .border(
                            width = if (slot.isActive) 1.5.dp else 0.dp,
                            color = if (slot.isActive) NCColor.Accent else Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "T${slot.id}",
                        fontWeight = FontWeight.SemiBold,
                        color = NCColor.TextPrimary,
                    )
                    if (detail.isNotEmpty()) {
                        Text(text = detail, fontSize = 11.sp, color = NCColor.TextTertiary)
                    }
                }
            }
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
private fun MaintenanceCard(
    printer: Printer,
    onMarkDone: (MaintenanceTask) -> Unit,
) {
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
                SectionEyebrow(text = stringResource(R.string.detail_maintenance))
            }
            printer.totalPrintHours?.let { hours ->
                Text(
                    text = stringResource(R.string.detail_print_hours, hours),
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
                            val statusText = if (task.isDue) {
                                stringResource(R.string.detail_maint_due)
                            } else {
                                when (task.interval) {
                                    is MaintenanceTask.Interval.Days ->
                                        stringResource(R.string.detail_maint_days_left, task.remaining.roundToInt())
                                    is MaintenanceTask.Interval.PrintHours ->
                                        stringResource(R.string.detail_maint_hours_left, task.remaining.roundToInt())
                                }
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
                            Spacer(modifier = Modifier.size(6.dp))
                            TextButton(
                                onClick = { onMarkDone(task) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_done),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NCColor.AccentLight,
                                )
                            }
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
                                    text = stringResource(R.string.detail_maintenance_guide),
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
