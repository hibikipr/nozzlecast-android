package com.victormanuel.nozzlecast.ui.monitor

import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.model.PrintVerdict
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterCardLayout
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.network.BambuddyEventStream
import com.victormanuel.nozzlecast.core.network.MjpegStreamClient
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.core.store.ConnectionStatus
import com.victormanuel.nozzlecast.ui.components.AnimatedPrinterImage
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.HmsAlertPill
import com.victormanuel.nozzlecast.ui.components.LiveBadge
import com.victormanuel.nozzlecast.ui.components.PrinterArtBackdrop
import com.victormanuel.nozzlecast.ui.components.PrinterArtworkResources
import com.victormanuel.nozzlecast.ui.components.PrinterCardMedia
import com.victormanuel.nozzlecast.ui.components.icon
import com.victormanuel.nozzlecast.ui.components.labelRes
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import com.victormanuel.nozzlecast.ui.theme.localizedLabel
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

private val HERO_HEIGHT = 160.dp
private val TWIN_TILE_HEIGHT = 116.dp
private val CLASSIC_THUMB_SIZE = 80.dp
private val PIP_BIG_SIZE = 88.dp
private val PIP_INSET_SIZE = 42.dp
private val PIP_OVERHANG = 10.dp
private val SHORT_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    state: AppState,
    appStore: AppStore,
    onPrinterClick: (String) -> Unit,
    onConnectClick: () -> Unit,
    onNotificationsClick: () -> Unit = {},
    cardLayout: PrinterCardLayout = PrinterCardLayout.DEFAULT,
    onCardLayoutChange: (PrinterCardLayout) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showLayoutMenu by remember { mutableStateOf(false) }
    var showWallMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val heroMjpegClient = remember { MjpegStreamClient() }

    val latestPrintByPrinterId = remember(state.printHistory) {
        val map = LinkedHashMap<String, PrintRecord>(state.printHistory.size)
        for (record in state.printHistory) {
            val pid = record.printerId ?: continue
            if (!map.containsKey(pid)) {
                map[pid] = record
            }
        }
        map
    }

    if (showWallMode) WallModeDialog(state = state, appStore = appStore, onDismiss = { showWallMode = false })

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.systemBars.only(androidx.compose.foundation.layout.WindowInsetsSides.Top + androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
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
                    Box {
                        IconButton(onClick = { showLayoutMenu = true }) {
                            Icon(
                                imageVector = cardLayout.icon(),
                                contentDescription = stringResource(R.string.monitor_card_layout_cd),
                                tint = NCColor.TextPrimary,
                            )
                        }
                        DropdownMenu(
                            expanded = showLayoutMenu,
                            onDismissRequest = { showLayoutMenu = false },
                            containerColor = NCColor.SheetBackground,
                        ) {
                            PrinterCardLayout.entries.forEach { option ->
                                val selected = option == cardLayout
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = option.icon(),
                                            contentDescription = null,
                                            tint = if (selected) NCColor.AccentLight else NCColor.TextSecondary,
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = stringResource(option.labelRes()),
                                            color = if (selected) NCColor.AccentLight else NCColor.TextPrimary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    trailingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = NCColor.AccentLight,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onCardLayoutChange(option)
                                        showLayoutMenu = false
                                    },
                                )
                            }
                        }
                    }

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

                    if (state.printers.isNotEmpty()) {
                        IconButton(onClick = { showWallMode = true }) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = stringResource(R.string.wall_mode_cd),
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
                verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    val lastPrint = latestPrintByPrinterId[printer.id]
                    val coverBytes = state.coverImages[printer.id]
                    val fallbackCoverBytes = lastPrint?.let { state.archiveCovers[it.logId] }

                    LaunchedEffect(printer.id, lastPrint?.logId, coverBytes == null, state.isShowingDemoData) {
                        if (!state.isShowingDemoData &&
                            coverBytes == null &&
                            lastPrint != null &&
                            printer.state != PrinterState.PRINTING &&
                            printer.state != PrinterState.PAUSED
                        ) {
                            appStore.loadArchiveCover(lastPrint)
                        }
                    }

                    PrinterFleetCard(
                        printer = printer,
                        layout = cardLayout,
                        coverBytes = coverBytes,
                        fallbackCoverBytes = fallbackCoverBytes,
                        lastPrint = lastPrint,
                        isDemoMode = state.isShowingDemoData,
                        appStore = appStore,
                        heroMjpegClient = heroMjpegClient,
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
    layout: PrinterCardLayout,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    lastPrint: PrintRecord?,
    isDemoMode: Boolean,
    appStore: AppStore,
    heroMjpegClient: MjpegStreamClient,
    spoolResolver: (String?) -> Spool?,
    onClick: () -> Unit,
) {
    var isCameraLive by remember(printer.id) { mutableStateOf(false) }
    var isMediaSwapped by remember(printer.id) { mutableStateOf(false) }

    val hasJob = printer.state == PrinterState.PRINTING || printer.state == PrinterState.PAUSED
    val showsLiveFrame = printer.state == PrinterState.PRINTING && isCameraLive
    val progressTint = if (printer.state == PrinterState.PAUSED) NCColor.StatusWarning else NCColor.Accent

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = 14.dp,
        onClick = onClick,
    ) {
        when (layout) {
            PrinterCardLayout.HERO -> {
                HeroCardMedia(
                    printer = printer,
                    coverBytes = coverBytes,
                    fallbackCoverBytes = fallbackCoverBytes,
                    hasJob = hasJob,
                    showsLiveFrame = showsLiveFrame,
                    progressTint = progressTint,
                    isDemoMode = isDemoMode,
                    appStore = appStore,
                    mjpegClient = heroMjpegClient,
                    onLiveFrameChanged = { isCameraLive = it },
                )
                Spacer(modifier = Modifier.height(12.dp))
                PrinterCardDetails(
                    printer = printer,
                    hasJob = hasJob,
                    showsProgressBar = false,
                    progressTint = progressTint,
                    lastPrint = lastPrint,
                    spoolResolver = spoolResolver,
                )
            }

            PrinterCardLayout.TWIN_TILES -> {
                TwinTilesMedia(
                    printer = printer,
                    coverBytes = coverBytes,
                    fallbackCoverBytes = fallbackCoverBytes,
                    showsLiveFrame = showsLiveFrame,
                    isDemoMode = isDemoMode,
                    appStore = appStore,
                    onLiveFrameChanged = { isCameraLive = it },
                )
                Spacer(modifier = Modifier.height(12.dp))
                PrinterCardDetails(
                    printer = printer,
                    hasJob = hasJob,
                    showsProgressBar = true,
                    progressTint = progressTint,
                    lastPrint = lastPrint,
                    spoolResolver = spoolResolver,
                )
            }

            PrinterCardLayout.CLASSIC -> {
                RowCardContainer(tileHeight = CLASSIC_THUMB_SIZE) {
                    ClassicThumbnail(
                        printer = printer,
                        coverBytes = coverBytes,
                        fallbackCoverBytes = fallbackCoverBytes,
                        showsLiveFrame = showsLiveFrame,
                        isDemoMode = isDemoMode,
                        appStore = appStore,
                        onLiveFrameChanged = { isCameraLive = it },
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    PrinterCardDetails(
                        printer = printer,
                        hasJob = hasJob,
                        showsProgressBar = true,
                        progressTint = progressTint,
                        lastPrint = lastPrint,
                        spoolResolver = spoolResolver,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            PrinterCardLayout.PICTURE_IN_PICTURE -> {
                RowCardContainer(tileHeight = PIP_BIG_SIZE + PIP_OVERHANG) {
                    PictureInPictureMedia(
                        printer = printer,
                        coverBytes = coverBytes,
                        fallbackCoverBytes = fallbackCoverBytes,
                        showsLiveFrame = showsLiveFrame,
                        isSwapped = isMediaSwapped,
                        isDemoMode = isDemoMode,
                        appStore = appStore,
                        onLiveFrameChanged = { isCameraLive = it },
                        onSwap = { isMediaSwapped = !isMediaSwapped },
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    PrinterCardDetails(
                        printer = printer,
                        hasJob = hasJob,
                        showsProgressBar = true,
                        progressTint = progressTint,
                        lastPrint = lastPrint,
                        spoolResolver = spoolResolver,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RowCardContainer(
    tileHeight: Dp,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        content()
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.height(tileHeight),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun HeroCardMedia(
    printer: Printer,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    hasJob: Boolean,
    showsLiveFrame: Boolean,
    progressTint: Color,
    isDemoMode: Boolean,
    appStore: AppStore,
    mjpegClient: MjpegStreamClient,
    onLiveFrameChanged: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HERO_HEIGHT)
            .clip(shape)
            .background(NCColor.PrinterWell)
            .border(1.dp, NCColor.PrinterWellBorder, shape),
    ) {
        PrinterCardMedia(
            printer = printer,
            coverBytes = coverBytes,
            fallbackCoverBytes = fallbackCoverBytes,
            maxPixelSize = 1000,
            isActive = true,
            isDemoMode = isDemoMode,
            appStore = appStore,
            allowPrinterArtFallback = false,
            streamLiveVideo = true,
            liveVideoFps = 10,
            mjpegClient = mjpegClient,
            onLiveFrameChanged = onLiveFrameChanged,
            modifier = Modifier.fillMaxSize(),
        )

        if (showsLiveFrame) {
            LiveBadge(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )
        }

        if (printer.state == PrinterState.PRINTING) {
            printer.etaDescription?.let { eta ->
                Text(
                    text = stringResource(R.string.monitor_eta_left, eta),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        val chipShape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = 8.dp,
                    top = 8.dp,
                    end = 8.dp,
                    bottom = if (hasJob) 11.dp else 8.dp,
                )
                .width(86.dp)
                .height(64.dp)
                .clip(chipShape)
                .background(PrinterArtBackdrop.colorFor(printer.imageAssetName).copy(alpha = 0.9f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), chipShape)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            PrinterArtContent(
                printer = printer,
                modifier = Modifier.fillMaxSize(),
                fallbackIconSize = 26.dp,
            )
        }

        if (hasJob) {
            LinearProgressIndicator(
                progress = { (printer.progress ?: 0.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp),
                color = progressTint,
                trackColor = Color.White.copy(alpha = 0.18f),
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun TwinTilesMedia(
    printer: Printer,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    showsLiveFrame: Boolean,
    isDemoMode: Boolean,
    appStore: AppStore,
    onLiveFrameChanged: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(TWIN_TILE_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .background(PrinterArtBackdrop.colorFor(printer.imageAssetName))
                .border(1.dp, NCColor.PrinterWellBorder, shape)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            PrinterArtContent(
                printer = printer,
                modifier = Modifier.fillMaxSize(),
                fallbackIconSize = 32.dp,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .background(NCColor.PrinterWell)
                .border(1.dp, NCColor.PrinterWellBorder, shape),
        ) {
            PrinterCardMedia(
                printer = printer,
                coverBytes = coverBytes,
                fallbackCoverBytes = fallbackCoverBytes,
                maxPixelSize = 500,
                isActive = true,
                isDemoMode = isDemoMode,
                appStore = appStore,
                allowPrinterArtFallback = false,
                onLiveFrameChanged = onLiveFrameChanged,
                modifier = Modifier.fillMaxSize(),
            )
            if (showsLiveFrame) {
                LiveBadge(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
        }
    }
}

@Composable
private fun ClassicThumbnail(
    printer: Printer,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    showsLiveFrame: Boolean,
    isDemoMode: Boolean,
    appStore: AppStore,
    onLiveFrameChanged: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .size(CLASSIC_THUMB_SIZE)
            .clip(shape)
            .background(PrinterArtBackdrop.colorFor(printer.imageAssetName))
            .border(1.dp, NCColor.PrinterWellBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        LaunchedEffect(printer.state) {
            if (printer.state != PrinterState.PRINTING) {
                onLiveFrameChanged(false)
            }
        }
        if (printer.state == PrinterState.PRINTING) {
            PrinterCardMedia(
                printer = printer,
                coverBytes = coverBytes,
                fallbackCoverBytes = fallbackCoverBytes,
                maxPixelSize = 280,
                isActive = true,
                isDemoMode = isDemoMode,
                appStore = appStore,
                allowPrinterArtFallback = true,
                onLiveFrameChanged = onLiveFrameChanged,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            PrinterArtContent(
                printer = printer,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                fallbackIconSize = 30.dp,
            )
        }

        if (showsLiveFrame) {
            LiveBadge(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp),
            )
        }
    }
}

@Composable
private fun PictureInPictureMedia(
    printer: Printer,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    showsLiveFrame: Boolean,
    isSwapped: Boolean,
    isDemoMode: Boolean,
    appStore: AppStore,
    onLiveFrameChanged: (Boolean) -> Unit,
    onSwap: () -> Unit,
) {
    val swapCd = stringResource(R.string.card_layout_pip_swap_cd)
    val totalSize = PIP_BIG_SIZE + PIP_OVERHANG
    val insetOffset = totalSize - PIP_INSET_SIZE
    val ringOffset = insetOffset - 3.dp

    Box(
        modifier = Modifier
            .size(totalSize)
            .clickable(onClick = onSwap)
            .semantics { contentDescription = swapCd },
    ) {
        // Printer art layer (keeps composition identity across swaps)
        val artBig = !isSwapped
        val artRadius = if (artBig) 16.dp else 11.dp
        val artShape = RoundedCornerShape(artRadius)
        val artWrapperModifier = if (artBig) {
            Modifier
                .zIndex(0f)
                .size(PIP_BIG_SIZE)
        } else {
            Modifier
                .zIndex(1f)
                .offset(x = ringOffset, y = ringOffset)
                .size(PIP_INSET_SIZE + 6.dp)
                .background(NCColor.CanvasBackground, RoundedCornerShape(artRadius + 3.dp))
                .padding(3.dp)
        }
        Box(
            modifier = artWrapperModifier
                .clip(artShape)
                .background(PrinterArtBackdrop.colorFor(printer.imageAssetName))
                .border(
                    width = 1.dp,
                    color = if (artBig) NCColor.PrinterWellBorder else Color.White.copy(alpha = 0.22f),
                    shape = artShape,
                )
                .padding(if (artBig) 10.dp else 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            PrinterArtContent(
                printer = printer,
                modifier = Modifier.fillMaxSize(),
                fallbackIconSize = if (artBig) 30.dp else 18.dp,
            )
        }

        // Camera / cover layer (keeps poller alive without restarting on swap)
        val mediaBig = isSwapped
        val mediaRadius = if (mediaBig) 16.dp else 11.dp
        val mediaShape = RoundedCornerShape(mediaRadius)
        val mediaWrapperModifier = if (mediaBig) {
            Modifier
                .zIndex(0f)
                .size(PIP_BIG_SIZE)
        } else {
            Modifier
                .zIndex(1f)
                .offset(x = ringOffset, y = ringOffset)
                .size(PIP_INSET_SIZE + 6.dp)
                .background(NCColor.CanvasBackground, RoundedCornerShape(mediaRadius + 3.dp))
                .padding(3.dp)
        }
        Box(
            modifier = mediaWrapperModifier
                .clip(mediaShape)
                .background(NCColor.PrinterWell)
                .border(
                    width = 1.dp,
                    color = if (mediaBig) NCColor.PrinterWellBorder else Color.White.copy(alpha = 0.22f),
                    shape = mediaShape,
                ),
        ) {
            PrinterCardMedia(
                printer = printer,
                coverBytes = coverBytes,
                fallbackCoverBytes = fallbackCoverBytes,
                maxPixelSize = 320,
                isActive = true,
                isDemoMode = isDemoMode,
                appStore = appStore,
                allowPrinterArtFallback = false,
                onLiveFrameChanged = onLiveFrameChanged,
                modifier = Modifier.fillMaxSize(),
            )
            if (showsLiveFrame) {
                if (mediaBig) {
                    LiveBadge(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(NCColor.StatusPrinting),
                    )
                }
            }
        }
    }
}

@Composable
private fun PrinterArtContent(
    printer: Printer,
    modifier: Modifier = Modifier,
    fallbackIconSize: Dp = 28.dp,
) {
    val assetName = printer.imageAssetName
    val hasArt = assetName != null && PrinterArtworkResources.drawableRes(assetName) != null
    if (hasArt) {
        AnimatedPrinterImage(
            assetName = assetName!!,
            state = printer.state,
            isActive = true,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.Print,
                contentDescription = printer.name,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(fallbackIconSize),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrinterCardDetails(
    printer: Printer,
    hasJob: Boolean,
    showsProgressBar: Boolean,
    progressTint: Color,
    lastPrint: PrintRecord?,
    spoolResolver: (String?) -> Spool?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = printer.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = NCColor.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasJob) {
                val temps = buildString {
                    append("${printer.nozzle.current}°")
                    printer.rightNozzle?.let { right -> append("/${right.current}°") }
                    append(" · ${printer.bed.current}°")
                }
                Text(
                    text = temps,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NCColor.TextTertiary,
                    maxLines = 1,
                )
            }
            if (printer.hmsErrors.isNotEmpty()) {
                HmsAlertPill(errors = printer.hmsErrors)
            }
        }

        // Status line: ● Printing · Heatbed preheating
        val stateLabel = printer.state.localizedLabel()
        val statusText = printer.stageDetail?.takeIf { it.isNotBlank() }?.let { detail ->
            "$stateLabel · $detail"
        } ?: stateLabel
        val statusColor = if (printer.state == PrinterState.IDLE || printer.state == PrinterState.OFFLINE) {
            NCColor.TextSecondary
        } else {
            printer.state.accentColor()
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(printer.state.accentColor()),
            )
            Text(
                text = statusText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (hasJob) {
            val jobTitle = BambuddyMapper.printDisplayName(printer.jobFileName)
                ?: stringResource(R.string.detail_active_print_fallback)
            Text(
                text = jobTitle,
                fontSize = 12.5.sp,
                color = NCColor.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (showsProgressBar) {
                LinearProgressIndicator(
                    progress = { (printer.progress ?: 0.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = progressTint,
                    trackColor = NCColor.Well,
                    drawStopIndicator = {},
                )
            }

            val pct = ((printer.progress ?: 0.0) * 100).roundToInt().coerceIn(0, 100)
            val leftSummary = buildString {
                append("$pct%")
                val current = printer.currentLayer
                val total = printer.totalLayers
                if (current != null && total != null && total > 0) {
                    append(" · $current/$total")
                }
            }
            val finishClock = remember(printer.estimatedFinish) {
                printer.estimatedFinish?.let {
                    SHORT_TIME_FORMATTER.withZone(ZoneId.systemDefault()).format(it)
                }
            }
            val rightSummary = printer.etaDescription?.let { eta ->
                if (finishClock != null) "$eta · $finishClock" else eta
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = leftSummary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = NCColor.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (rightSummary != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = rightSummary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = NCColor.TextTertiary,
                        maxLines = 1,
                    )
                }
            }
        } else if (printer.state != PrinterState.OFFLINE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = if (printer.awaitingPlateClear) Icons.Filled.CropFree else Icons.Filled.CheckBox,
                    contentDescription = null,
                    tint = if (printer.awaitingPlateClear) NCColor.StatusWarning else NCColor.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(
                        if (printer.awaitingPlateClear) {
                            R.string.monitor_plate_not_clear
                        } else {
                            R.string.monitor_plate_clear
                        },
                    ),
                    fontSize = 12.5.sp,
                    color = if (printer.awaitingPlateClear) NCColor.StatusWarning else NCColor.TextSecondary,
                    maxLines = 1,
                )
            }

            if (lastPrint != null) {
                val statusWord = when {
                    lastPrint.outcome is PrintRecord.Outcome.Failed ->
                        stringResource(R.string.print_outcome_failed)
                    lastPrint.outcome is PrintRecord.Outcome.Cancelled ->
                        stringResource(R.string.print_outcome_cancelled)
                    lastPrint.verdict == PrintVerdict.GOOD ->
                        stringResource(R.string.prints_verdict_good)
                    lastPrint.verdict == PrintVerdict.REJECT ->
                        stringResource(R.string.prints_verdict_reject)
                    else -> null
                }
                val relTime = lastPrint.finishedAt?.let { finished ->
                    DateUtils.getRelativeTimeSpanString(
                        finished.toEpochMilli(),
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                        DateUtils.FORMAT_ABBREV_RELATIVE,
                    ).toString()
                }
                val suffix = listOfNotNull(statusWord, relTime).joinToString(" · ")
                val lastPrintPrefix = stringResource(R.string.monitor_last_print, lastPrint.name)
                Text(
                    text = if (suffix.isEmpty()) lastPrintPrefix else "$lastPrintPrefix · $suffix",
                    fontSize = 12.sp,
                    color = NCColor.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val trays = printer.allTrays
        if (trays.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                trays.forEach { tray ->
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
                        size = 13.dp,
                    )
                }
            }
        }
    }
}
