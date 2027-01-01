package com.victormanuel.nozzlecast.ui.prints

import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.LibraryFile
import com.victormanuel.nozzlecast.core.model.LibraryProject
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.model.PrintVerdict
import com.victormanuel.nozzlecast.core.model.QueueJob
import com.victormanuel.nozzlecast.core.model.QueueJobLookup
import com.victormanuel.nozzlecast.core.model.QueuedPrint
import com.victormanuel.nozzlecast.core.network.QueueStartFilamentHoldException
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.CoverImage
import com.victormanuel.nozzlecast.ui.theme.formatLocalizedDuration
import com.victormanuel.nozzlecast.ui.theme.localizedLabel
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.core.network.StatsRange
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private enum class PrintsSegment(val title: String) {
    QUEUE("Queue"),
    HISTORY("History"),
    LIBRARY("Library"),
    STATS("Stats"),
}

private enum class HistoryFilter(val title: String) {
    ALL("All"),
    NEEDS_VERDICT("Needs Verdict"),
    GOOD("Good"),
    REJECTED("Rejected"),
    FAILED("Failed"),
    ;

    fun matches(record: PrintRecord): Boolean = when (this) {
        ALL -> true
        NEEDS_VERDICT -> record.isAwaitingVerdict()
        GOOD -> record.verdict == PrintVerdict.GOOD
        REJECTED -> record.verdict == PrintVerdict.REJECT
        FAILED -> record.outcome == PrintRecord.Outcome.Failed ||
            record.outcome == PrintRecord.Outcome.Cancelled
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrintsScreen(
    state: AppState,
    appStore: AppStore,
) {
    val scope = rememberCoroutineScope()
    var segment by remember { mutableStateOf(PrintsSegment.QUEUE) }
    var historyFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var statsRange by remember { mutableStateOf(StatsRange.MONTH) }
    var pendingRemoval by remember { mutableStateOf<QueuedPrint?>(null) }
    var openedQueueJobId by remember { mutableStateOf<Int?>(null) }
    var timelapseRecord by remember { mutableStateOf<PrintRecord?>(null) }
    var reprintRecord by remember { mutableStateOf<PrintRecord?>(null) }
    val libraryNav = remember { LibraryNav() }
    var reprintFile by remember { mutableStateOf<LibraryFile?>(null) }
    var openedProject by remember { mutableStateOf<LibraryProject?>(null) }
    var isLoadingMore by remember { mutableStateOf(false) }

    LaunchedEffect(state.isShowingDemoData, state.connectionStatus) {
        if (!state.isShowingDemoData) {
            appStore.loadPrints()
        }
    }

    LaunchedEffect(segment, libraryNav.mode, libraryNav.currentFolderId, state.isShowingDemoData, state.connectionStatus) {
        if (segment == PrintsSegment.LIBRARY && !state.isShowingDemoData) {
            if (libraryNav.mode == LibraryMode.FILES) appStore.loadLibrary(libraryNav.currentFolderId) else appStore.loadProjects()
        }
    }

    // Reloads when the range changes, and cancels the load still running for the old one.
    LaunchedEffect(segment, statsRange, state.isShowingDemoData, state.connectionStatus) {
        if (segment == PrintsSegment.STATS && !state.isShowingDemoData) appStore.loadStats(statsRange)
    }

    val unratedCount = remember(state.printHistory) {
        state.printHistory.count { it.isAwaitingVerdict() }
    }
    val filteredHistory = remember(state.printHistory, historyFilter) {
        state.printHistory.filter { historyFilter.matches(it) }
    }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.systemBars.only(androidx.compose.foundation.layout.WindowInsetsSides.Top + androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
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
                            text = stringResource(R.string.nav_prints),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        val queuedLabel = pluralStringResource(R.plurals.prints_queued_jobs, state.queue.size, state.queue.size)
                        val summary = if (unratedCount > 0) {
                            stringResource(R.string.prints_summary_with_unrated, queuedLabel, unratedCount)
                        } else {
                            queuedLabel
                        }
                        Text(
                            text = summary,
                            fontSize = 12.sp,
                            color = NCColor.TextSecondary,
                        )
                    }
                },
                actions = {
                    if (!state.isShowingDemoData) {
                        IconButton(
                            onClick = { scope.launch { appStore.loadPrints() } },
                            enabled = !state.isLoadingPrints,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.prints_refresh_cd),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val contentBlock: @Composable () -> Unit = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "segment-picker") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        PrintsSegment.entries.forEachIndexed { index, item ->
                            val segLabel = when (item) {
                                PrintsSegment.QUEUE -> stringResource(R.string.prints_segment_queue)
                                PrintsSegment.HISTORY -> stringResource(R.string.prints_segment_history)
                                PrintsSegment.LIBRARY -> stringResource(R.string.prints_segment_library)
                                PrintsSegment.STATS -> stringResource(R.string.prints_segment_stats)
                            }
                            SegmentedButton(
                                selected = segment == item,
                                onClick = { segment = item },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = PrintsSegment.entries.size,
                                ),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                                    activeContentColor = NCColor.TextPrimary,
                                    inactiveContainerColor = NCColor.WellAlt,
                                    inactiveContentColor = NCColor.TextSecondary,
                                ),
                            ) {
                                Text(segLabel, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (segment == PrintsSegment.STATS) {
                    printStatsItems(state, statsRange) { statsRange = it }
                } else if (segment == PrintsSegment.LIBRARY) {
                    libraryItems(
                        state = state,
                        nav = libraryNav,
                        onPrintFile = { file -> reprintFile = file },
                        onOpenProject = { project -> openedProject = project },
                        appStore = appStore,
                    )
                } else if (!state.hasLoadedPrints && state.isLoadingPrints && !state.isShowingDemoData) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = NCColor.AccentLight)
                        }
                    }
                } else if (state.printsLoadError != null && !state.hasLoadedPrints) {
                    item(key = "error") {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.prints_load_error, state.printsLoadError.orEmpty()),
                                color = NCColor.TextSecondary,
                            )
                        }
                    }
                } else {
                    when (segment) {
                        PrintsSegment.QUEUE -> {
                            if (state.queueTodoGroups.isNotEmpty()) {
                                item(key = "queue-todo") {
                                    QueueTodoCard(
                                        groups = state.queueTodoGroups,
                                        totalCount = state.queueTodoCount,
                                        onMarkPlateClear = { printerId ->
                                            scope.launch {
                                                appStore.clearPlate(printerId)
                                                appStore.loadPrints()
                                            }
                                        },
                                        onStartJob = { jobId -> scope.launch { appStore.startQueuedPrint("q-$jobId") } },
                                    )
                                }
                            }
                            if (state.queue.isEmpty()) {
                                item(key = "empty-queue") {
                                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = stringResource(R.string.prints_empty_queue),
                                            color = NCColor.TextSecondary,
                                        )
                                    }
                                }
                            } else {
                                items(state.queue, key = { it.id }) { item ->
                                    LaunchedEffect(item.id) {
                                        appStore.loadQueueThumbnail(item)
                                    }
                                    QueuedPrintCard(
                                        item = item,
                                        thumbnailBytes = state.queueThumbnails[item.id],
                                        canMoveUp = appStore.canMoveQueuedPrint(item.id, -1),
                                        canMoveDown = appStore.canMoveQueuedPrint(item.id, 1),
                                        onStart = {
                                            scope.launch {
                                                appStore.startQueuedPrint(
                                                    item.id,
                                                    skipFilamentCheck = item.waitsForShortFilament,
                                                )
                                            }
                                        },
                                        onMoveUp = { scope.launch { appStore.moveQueuedPrint(item.id, -1) } },
                                        onMoveDown = { scope.launch { appStore.moveQueuedPrint(item.id, 1) } },
                                        onRemove = { pendingRemoval = item },
                                    )
                                }
                            }
                        }

                        PrintsSegment.STATS, PrintsSegment.LIBRARY -> Unit

                        PrintsSegment.HISTORY -> {
                            item(key = "history-filters") {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(HistoryFilter.entries) { filter ->
                                        val filterLabel = when (filter) {
                                            HistoryFilter.ALL -> stringResource(R.string.prints_filter_all)
                                            HistoryFilter.NEEDS_VERDICT -> stringResource(R.string.prints_filter_needs_verdict)
                                            HistoryFilter.GOOD -> stringResource(R.string.prints_verdict_good)
                                            HistoryFilter.REJECTED -> stringResource(R.string.prints_filter_rejected)
                                            HistoryFilter.FAILED -> stringResource(R.string.prints_filter_failed)
                                        }
                                        FilterChip(
                                            selected = historyFilter == filter,
                                            onClick = { historyFilter = filter },
                                            label = { Text(filterLabel) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                                                selectedLabelColor = NCColor.TextPrimary,
                                                containerColor = NCColor.WellAlt,
                                                labelColor = NCColor.TextSecondary,
                                            ),
                                        )
                                    }
                                }
                            }

                            if (filteredHistory.isEmpty()) {
                                item(key = "empty-history") {
                                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = stringResource(R.string.prints_empty_history),
                                            color = NCColor.TextSecondary,
                                        )
                                    }
                                }
                            } else {
                                items(filteredHistory, key = { it.id }) { record ->
                                    LaunchedEffect(record.id) {
                                        appStore.loadArchiveCover(record)
                                    }
                                    PrintHistoryCard(
                                        record = record,
                                        coverBytes = state.archiveCovers[record.logId],
                                        onOpenQueueJob = { openedQueueJobId = it },
                                        onOpenTimelapse = { timelapseRecord = record },
                                        onReprint = if (record.archiveId != null && !state.isShowingDemoData && state.printers.isNotEmpty()) {
                                            { reprintRecord = record }
                                        } else {
                                            null
                                        },
                                        onSetVerdict = { verdict ->
                                            val next = if (record.verdict == verdict) null else verdict
                                            scope.launch { appStore.setVerdict(record.id, next) }
                                        },
                                    )
                                }

                                if (state.printHistory.size < state.printHistoryTotal) {
                                    item(key = "load-more") {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    isLoadingMore = true
                                                    appStore.loadMoreHistory()
                                                    isLoadingMore = false
                                                }
                                            },
                                            enabled = !isLoadingMore,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = if (isLoadingMore) {
                                                    stringResource(R.string.prints_loading_more)
                                                } else {
                                                    stringResource(
                                                        R.string.prints_load_more,
                                                        state.printHistory.size,
                                                        state.printHistoryTotal,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.isShowingDemoData) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                contentBlock()
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.isLoadingPrints,
                onRefresh = { scope.launch { appStore.loadPrints() } },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                contentBlock()
            }
        }
    }

    reprintFile?.let { file ->
        ReprintSheet(
            source = ReprintSource.LibraryFile(
                fileId = file.id,
                title = file.displayName,
                subtitle = listOfNotNull(file.formattedDuration, file.filamentUsedGrams?.takeIf { it > 0 }?.let { "${it.toInt()} g" })
                    .joinToString(" · ").ifEmpty { null },
                slicedForModel = file.slicedForModel,
            ),
            state = state,
            appStore = appStore,
            onDismiss = { reprintFile = null },
        )
    }
    openedProject?.let { project ->
        ProjectFilesSheet(
            project = project,
            appStore = appStore,
            onPrintFile = { file -> reprintFile = file },
            onDismiss = { openedProject = null },
        )
    }
    reprintRecord?.let { record ->
        ReprintSheet(
            source = ReprintSource.Archive(
                title = record.name,
                archiveId = record.archiveId!!,
                plateId = record.plateId,
                preferredPrinterId = record.printerId,
                subtitle = record.filamentType,
            ),
            state = state,
            appStore = appStore,
            onDismiss = { reprintRecord = null },
        )
    }
    timelapseRecord?.let { record ->
        TimelapsePlayerDialog(record = record, appStore = appStore, onDismiss = { timelapseRecord = null })
    }
    openedQueueJobId?.let { jobId ->
        QueueJobDialog(appStore = appStore, jobId = jobId, onDismiss = { openedQueueJobId = null })
    }

    pendingRemoval?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.prints_remove_title)) },
            text = { Text(stringResource(R.string.prints_remove_message, item.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = item
                        pendingRemoval = null
                        scope.launch { appStore.removeQueuedPrint(target.id) }
                    },
                ) {
                    Text(stringResource(R.string.action_remove), color = NCColor.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    state.filamentHold?.let { prompt ->
        val reason = prompt.hold.message.orEmpty()
        val details = prompt.hold.problems.joinToString("\n")
        val consequence = when (prompt.hold.kind) {
            QueueStartFilamentHoldException.Kind.NOT_LOADED ->
                stringResource(R.string.prints_filament_not_loaded, prompt.destination, prompt.name)
            QueueStartFilamentHoldException.Kind.TOO_SHORT ->
                stringResource(R.string.prints_filament_too_short, prompt.destination, prompt.name)
        }
        val msg = listOf(reason, details, consequence).filter { it.isNotEmpty() }.joinToString("\n\n")

        AlertDialog(
            onDismissRequest = { appStore.dismissFilamentHold() },
            title = { Text(stringResource(R.string.prints_filament_hold_title)) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = prompt.itemId
                        appStore.dismissFilamentHold()
                        scope.launch { appStore.startQueuedPrintByBambuddyId(id, skipFilamentCheck = true) }
                    },
                ) {
                    Text(stringResource(R.string.prints_print_anyway), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { appStore.dismissFilamentHold() }) {
                    Text(stringResource(R.string.prints_keep_waiting), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }
}

@Composable
private fun QueuedPrintCard(
    item: QueuedPrint,
    thumbnailBytes: ByteArray?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onStart: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                bytes = thumbnailBytes,
                fallbackLabel = item.name,
                size = 52.dp,
                cornerRadius = 10.dp,
            )
            Spacer(modifier = Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = NCColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                val meta = buildList {
                    add(item.destination)
                    item.estimatedDurationSeconds?.let { add(formatDuration(it)) }
                    item.filamentGrams?.let { add("${it.roundToInt()}g") }
                }
                Text(
                    text = meta.joinToString(" · "),
                    fontSize = 12.sp,
                    color = NCColor.TextSecondary,
                )
            }
            item.filamentColorHex?.let { hex ->
                FilamentSwatch(colorHex = hex, size = 18.dp)
            }
        }

        val statusLabel = when {
            item.status == QueuedPrint.Status.PRINTING -> stringResource(R.string.printer_state_printing)
            item.isStaged -> stringResource(R.string.prints_status_staged)
            item.waitingReason != null -> item.waitingReason
            else -> null
        }
        statusLabel?.let { label ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                color = if (item.waitsForShortFilament) NCColor.StatusWarning else NCColor.AccentLight,
            )
        }

        if (item.status == QueuedPrint.Status.PENDING) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = stringResource(R.string.prints_move_up_cd),
                            tint = if (canMoveUp) NCColor.TextPrimary else NCColor.TextTertiary,
                        )
                    }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(R.string.prints_move_down_cd),
                            tint = if (canMoveDown) NCColor.TextPrimary else NCColor.TextTertiary,
                        )
                    }
                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.prints_remove_from_queue_cd),
                            tint = NCColor.Destructive,
                        )
                    }
                }

                if (item.isStaged || item.waitsForShortFilament) {
                    Button(
                        onClick = onStart,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (item.waitsForShortFilament) NCColor.StatusWarning else NCColor.Accent,
                            contentColor = NCColor.OnAccent,
                        ),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(stringResource(if (item.waitsForShortFilament) R.string.prints_print_anyway else R.string.prints_start))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrintHistoryCard(
    record: PrintRecord,
    coverBytes: ByteArray?,
    onOpenQueueJob: (Int) -> Unit,
    onOpenTimelapse: () -> Unit,
    onReprint: (() -> Unit)?,
    onSetVerdict: (PrintVerdict) -> Unit,
) {
    val outcomeLabel = record.outcome.localizedLabel()
    val outcomeColor = when (record.outcome) {
        PrintRecord.Outcome.Completed -> NCColor.StatusPrinting
        PrintRecord.Outcome.Failed -> NCColor.StatusError
        PrintRecord.Outcome.Cancelled -> NCColor.StatusWarning
        is PrintRecord.Outcome.Other -> NCColor.TextSecondary
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverImage(
                bytes = coverBytes,
                fallbackLabel = record.name,
                size = 52.dp,
                cornerRadius = 10.dp,
            )
            Spacer(modifier = Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = record.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NCColor.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = outcomeLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = outcomeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(outcomeColor.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))
                val meta = buildList {
                    record.printerName?.let { add(it) }
                    record.finishedAt?.let {
                        val fmt = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US)
                            .withZone(ZoneId.systemDefault())
                        add(fmt.format(it))
                    }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        fontSize = 12.sp,
                        color = NCColor.TextSecondary,
                    )
                }

                val stats = buildList {
                    record.durationSeconds?.let { add(formatDuration(it)) }
                    record.filamentGrams?.let { add("${it.roundToInt()}g") }
                    record.filamentType?.let { add(it) }
                    record.cost?.let { add(String.format(Locale.US, "$%.2f", it)) }
                }
                if (stats.isNotEmpty()) {
                    Text(
                        text = stats.joinToString(" · "),
                        fontSize = 12.sp,
                        color = NCColor.TextTertiary,
                    )
                }
            }
        }

        record.queueJobId?.let { jobId ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.prints_queue_job_ref, jobId),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = NCColor.Accent,
                modifier = Modifier.clickable { onOpenQueueJob(jobId) },
            )
        }

        if (record.hasTimelapse) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.prints_watch_timelapse),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = NCColor.Accent,
                modifier = Modifier.clickable(onClick = onOpenTimelapse),
            )
        }

        if (onReprint != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.reprint_action),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = NCColor.Accent,
                modifier = Modifier.clickable(onClick = onReprint),
            )
        }

        record.failureReason?.takeIf { it.isNotBlank() }?.let { reason ->
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = reason,
                fontSize = 12.sp,
                color = NCColor.StatusError,
            )
        }

        if (record.acceptsVerdict) {
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val isGood = record.verdict == PrintVerdict.GOOD
                val isReject = record.verdict == PrintVerdict.REJECT

                OutlinedButton(
                    onClick = { onSetVerdict(PrintVerdict.GOOD) },
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isGood) NCColor.StatusPrinting.copy(alpha = 0.2f) else NCColor.WellAlt,
                        contentColor = if (isGood) NCColor.StatusPrinting else NCColor.TextSecondary,
                    ),
                ) {
                    Icon(Icons.Filled.ThumbUp, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.prints_verdict_good))
                }

                OutlinedButton(
                    onClick = { onSetVerdict(PrintVerdict.REJECT) },
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isReject) NCColor.StatusError.copy(alpha = 0.2f) else NCColor.WellAlt,
                        contentColor = if (isReject) NCColor.StatusError else NCColor.TextSecondary,
                    ),
                ) {
                    Icon(Icons.Filled.ThumbDown, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.prints_verdict_reject))
                }
            }
        }
    }
}

@Composable
private fun formatDuration(seconds: Long): String = formatLocalizedDuration(seconds)

/** What a queue job was and how it ended, opened from History's "Queue job #N". A deleted job gets a plain explanation. */
@Composable
private fun QueueJobDialog(appStore: AppStore, jobId: Int, onDismiss: () -> Unit) {
    var lookup by remember(jobId) { mutableStateOf<QueueJobLookup?>(null) }
    var cover by remember(jobId) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(jobId) {
        val result = appStore.lookUpQueueJob(jobId)
        lookup = result
        if (result is QueueJobLookup.Found) cover = appStore.queueJobThumbnailData(result.job)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.prints_queue_job_ref, jobId)) },
        text = {
            when (val result = lookup) {
                null -> CircularProgressIndicator()
                is QueueJobLookup.Gone -> Column {
                    Text(stringResource(R.string.queue_job_gone_title), fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(stringResource(R.string.queue_job_gone_body, jobId), color = NCColor.TextSecondary)
                }
                is QueueJobLookup.Failed -> Text(result.message, color = NCColor.StatusError)
                is QueueJobLookup.Found -> QueueJobDetails(result.job, cover)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun QueueJobDetails(job: QueueJob, cover: ByteArray?) {
    val status = job.status
    val statusLabel = when (status) {
        QueueJob.Status.Pending -> stringResource(R.string.queue_job_status_pending)
        QueueJob.Status.Printing -> stringResource(R.string.printer_state_printing)
        QueueJob.Status.Completed -> stringResource(R.string.print_outcome_completed)
        QueueJob.Status.Failed -> stringResource(R.string.print_outcome_failed)
        QueueJob.Status.Skipped -> stringResource(R.string.queue_job_status_skipped)
        QueueJob.Status.Cancelled -> stringResource(R.string.print_outcome_cancelled)
        is QueueJob.Status.Other -> status.raw.replaceFirstChar { it.uppercase() }
    }
    val dateFormat = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US).withZone(ZoneId.systemDefault())
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverImage(bytes = cover, fallbackLabel = job.name, size = 52.dp, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.size(12.dp))
            Column {
                Text(job.name, fontWeight = FontWeight.Bold, color = NCColor.TextPrimary)
                job.label?.let { Text(it, fontSize = 12.5.sp, color = NCColor.AccentLight) }
                val facts = buildList {
                    job.durationSeconds?.let { add(formatDuration(it)) }
                    job.filamentGrams?.let { add("${it.roundToInt()}g") }
                    job.filamentType?.let { add(it) }
                }
                if (facts.isNotEmpty()) Text(facts.joinToString(" · "), fontSize = 12.sp, color = NCColor.TextTertiary)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        QueueJobRow(stringResource(R.string.ai_status_label), statusLabel)
        QueueJobRow(stringResource(R.string.label_printer_printer), job.destination)
        job.createdBy?.let { QueueJobRow(stringResource(R.string.queue_job_queued_by), it) }
        job.startedAt?.let { QueueJobRow(stringResource(R.string.queue_job_started), dateFormat.format(it)) }
        job.finishedAt?.let { QueueJobRow(stringResource(R.string.queue_job_finished), dateFormat.format(it)) }
        job.errorMessage?.let {
            Spacer(modifier = Modifier.height(8.dp))
            Text(it, fontSize = 12.5.sp, color = NCColor.StatusError)
        }
    }
}

@Composable
private fun QueueJobRow(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = NCColor.TextSecondary, fontSize = 13.5.sp)
        Spacer(modifier = Modifier.size(12.dp))
        Text(value, color = NCColor.TextPrimary, fontSize = 13.5.sp)
    }
}
