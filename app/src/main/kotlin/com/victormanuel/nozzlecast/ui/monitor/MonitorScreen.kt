package com.victormanuel.nozzlecast.ui.monitor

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.Printer
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.network.BambuddyEventStream
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.core.store.ConnectionStatus
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.HmsAlertPill
import com.victormanuel.nozzlecast.ui.components.PrinterArtworkOrCover
import com.victormanuel.nozzlecast.ui.components.PrinterStatusPill
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    state: AppState,
    appStore: AppStore,
    onPrinterClick: (String) -> Unit,
    onConnectClick: () -> Unit,
    onNotificationsClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = NCColor.CanvasBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NCColor.CanvasBackground,
                    titleContentColor = NCColor.TextPrimary,
                ),
                title = {
                    Column {
                        Text(
                            text = "NozzleCast",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        val subtitle = when (val status = state.connectionStatus) {
                            ConnectionStatus.NotConfigured -> stringResource(R.string.monitor_demo_mode)
                            ConnectionStatus.Connecting -> stringResource(R.string.settings_connecting)
                            is ConnectionStatus.Connected -> {
                                val streamSuffix = when (state.liveStreamState) {
                                    BambuddyEventStream.State.Connected -> stringResource(R.string.monitor_live_suffix)
                                    BambuddyEventStream.State.Connecting -> stringResource(R.string.monitor_connecting_suffix)
                                    else -> ""
                                }
                                stringResource(R.string.monitor_connected_as, status.username, streamSuffix)
                            }
                            is ConnectionStatus.Error -> status.message
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = if (state.connectionStatus is ConnectionStatus.Error) {
                                NCColor.StatusError
                            } else {
                                NCColor.TextSecondary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onNotificationsClick) {
                        BadgedBox(
                            badge = {
                                if (state.unreadAlertCount > 0) {
                                    Badge(
                                        containerColor = NCColor.StatusError,
                                        contentColor = NCColor.TextPrimary,
                                    ) {
                                        Text(
                                            text = if (state.unreadAlertCount > 99) "99+" else state.unreadAlertCount.toString(),
                                            fontSize = 10.sp,
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Notifications,
                                contentDescription = stringResource(R.string.monitor_notifications_cd),
                                tint = NCColor.TextPrimary,
                            )
                        }
                    }
                    if (!state.isShowingDemoData) {
                        IconButton(
                            onClick = { scope.launch { appStore.refresh() } },
                            enabled = !state.isRefreshing,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.monitor_refresh_printers_cd),
                                tint = NCColor.TextPrimary,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val listContent: @Composable () -> Unit = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.isShowingDemoData) {
                    item(key = "demo-banner") {
                        DemoBanner(onConnectClick = onConnectClick)
                    }
                }

                if (state.printers.isEmpty() && !state.isRefreshing) {
                    item(key = "empty") {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.monitor_no_printers),
                                color = NCColor.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                items(state.printers, key = { it.id }) { printer ->
                    PrinterFleetCard(
                        printer = printer,
                        coverBytes = state.coverImages[printer.id],
                        spoolResolver = appStore::spoolById,
                        onClick = { onPrinterClick(printer.id) },
                    )
                }
            }
        }

        if (state.isShowingDemoData) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                listContent()
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = { scope.launch { appStore.refresh() } },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                listContent()
            }
        }
    }
}

@Composable
private fun DemoBanner(onConnectClick: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.monitor_demo_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = NCColor.TextPrimary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.monitor_demo_subtitle),
                    fontSize = 12.5.sp,
                    color = NCColor.TextSecondary,
                )
            }
            Spacer(modifier = Modifier.size(12.dp))
            Button(
                onClick = onConnectClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NCColor.Accent,
                    contentColor = NCColor.OnAccent,
                ),
            ) {
                Text(stringResource(R.string.action_connect), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PrinterFleetCard(
    printer: Printer,
    coverBytes: ByteArray?,
    spoolResolver: (String?) -> Spool?,
    onClick: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrinterArtworkOrCover(
                printer = printer,
                coverBytes = coverBytes,
                preferCover = printer.state == PrinterState.PRINTING,
                size = 64.dp,
                cornerRadius = 14.dp,
            )
            Spacer(modifier = Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = printer.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = NCColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = printer.model,
                    fontSize = 12.5.sp,
                    color = NCColor.TextSecondary,
                    maxLines = 1,
                )
            }
            Spacer(modifier = Modifier.size(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (printer.hmsErrors.isNotEmpty()) {
                    HmsAlertPill(errors = printer.hmsErrors)
                }
                PrinterStatusPill(state = printer.state)
            }
        }

        if (printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED) {
            Spacer(modifier = Modifier.height(12.dp))
            val jobTitle = BambuddyMapper.printDisplayName(printer.jobFileName)
                ?: stringResource(R.string.detail_active_print_fallback)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = jobTitle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NCColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                printer.progress?.let { p ->
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "${(p * 100).roundToInt()}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = NCColor.AccentLight,
                    )
                }
            }
            printer.progress?.let { p ->
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { p.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = if (printer.state == PrinterState.PAUSED) NCColor.StatusWarning else NCColor.Accent,
                    trackColor = NCColor.Well,
                )
            }
            val details = buildList {
                printer.stageDetail?.let { add(it) }
                if (printer.currentLayer != null && printer.totalLayers != null) {
                    add("Layer ${printer.currentLayer}/${printer.totalLayers}")
                }
                printer.etaDescription?.let { add("$it left") }
            }
            if (details.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = details.joinToString(" · "),
                    fontSize = 12.sp,
                    color = NCColor.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val temps = buildString {
                append("N ")
                append("${printer.nozzle.current}°")
                printer.rightNozzle?.let { right ->
                    append(" / ${right.current}°")
                }
                append(" · B ${printer.bed.current}°")
                printer.chamber?.let { ch ->
                    append(" · C ${ch.current}°")
                }
            }
            Text(
                text = temps,
                fontSize = 12.sp,
                color = NCColor.TextSecondary,
            )

            val trays = printer.allTrays
            if (trays.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    trays.take(9).forEach { tray ->
                        val spool = spoolResolver(tray.spoolId)
                        val isFeeding = printer.activeTrayId != null &&
                            tray.globalId() == printer.activeTrayId
                        FilamentSwatch(
                            colorHex = spool?.colorHex ?: tray.rawColorHex,
                            colorAlpha = spool?.colorAlpha ?: 1.0,
                            extraColorHexes = spool?.extraColorHexes ?: emptyList(),
                            isMulticolorWheel = spool?.subtype.equals("Multicolor", ignoreCase = true),
                            isEmpty = !tray.isLoaded && spool == null,
                            isActive = isFeeding,
                            size = 14.dp,
                        )
                    }
                    if (trays.size > 9) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NCColor.WellAlt)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "+${trays.size - 9}",
                                fontSize = 10.sp,
                                color = NCColor.TextTertiary,
                            )
                        }
                    }
                }
            }
        }
    }
}
