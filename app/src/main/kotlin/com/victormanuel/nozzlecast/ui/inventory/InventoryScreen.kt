package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.StringRes
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.FilamentMaterial
import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.localizedLocationCaption
import kotlinx.coroutines.launch

private enum class InventoryFilter(@StringRes val titleRes: Int?, val rawTitle: String = "") {
    ALL(R.string.inventory_filter_all),
    IN_AMS(R.string.inventory_filter_in_ams),
    IN_STORAGE(R.string.inventory_filter_in_storage),
    LOW_STOCK(R.string.inventory_filter_low_stock),
    PLA(null, "PLA"),
    PETG(null, "PETG"),
    ABS(null, "ABS"),
    TPU(null, "TPU"),
    ARCHIVED(R.string.inventory_filter_archived),
    ;

    @Composable
    fun localizedTitle(): String = titleRes?.let { stringResource(it) } ?: rawTitle
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    state: AppState,
    appStore: AppStore,
    onOpenScan: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(InventoryFilter.ALL) }
    var searchText by remember { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }
    var editingSpool by remember { mutableStateOf<Spool?>(null) }
    var spoolPendingDeletion by remember { mutableStateOf<Spool?>(null) }
    var showShoppingList by remember { mutableStateOf(false) }

    val filtered = remember(state.spools, state.archivedSpools, filter, searchText) {
        val source = if (filter == InventoryFilter.ARCHIVED) state.archivedSpools else state.spools
        val query = searchText.trim()
        source.filter { spool ->
            val matchesFilter = when (filter) {
                InventoryFilter.ALL, InventoryFilter.ARCHIVED -> true
                InventoryFilter.IN_AMS -> spool.location is SpoolLocation.Ams
                InventoryFilter.IN_STORAGE -> spool.location is SpoolLocation.Storage
                InventoryFilter.LOW_STOCK -> spool.isLowStock
                InventoryFilter.PLA -> MaterialFamily.same(spool.material, FilamentMaterial.PLA.rawValue)
                InventoryFilter.PETG -> MaterialFamily.same(spool.material, FilamentMaterial.PETG.rawValue)
                InventoryFilter.ABS -> MaterialFamily.same(spool.material, FilamentMaterial.ABS.rawValue)
                InventoryFilter.TPU -> MaterialFamily.same(spool.material, FilamentMaterial.TPU.rawValue)
            }
            val matchesSearch = query.isEmpty() ||
                spool.colorName.contains(query, ignoreCase = true) ||
                spool.brand.contains(query, ignoreCase = true) ||
                spool.material.contains(query, ignoreCase = true) ||
                (spool.materialNumber?.contains(query, ignoreCase = true) == true)
            matchesFilter && matchesSearch
        }
    }

    val headerSummary = run {
        val grams = filtered.sumOf { (it.netWeightGrams * it.remainingPercent / 100.0).toInt() }
        val lowCount = state.spools.count { it.isLowStock }
        val narrowed = searchText.trim().isNotEmpty()
        when {
            filter == InventoryFilter.ARCHIVED -> {
                val total = state.archivedSpools.size
                if (narrowed) {
                    stringResource(R.string.inventory_summary_archived_filtered, filtered.size, total)
                } else {
                    stringResource(R.string.inventory_summary_archived, total)
                }
            }

            filter != InventoryFilter.ALL || narrowed ->
                stringResource(R.string.inventory_summary_filtered, filtered.size, state.spools.size, grams)

            lowCount > 0 ->
                stringResource(R.string.inventory_summary_with_low, state.spools.size, grams, lowCount)

            else ->
                stringResource(R.string.inventory_summary_all, state.spools.size, grams)
        }
    }

    Scaffold(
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
                            text = stringResource(R.string.inventory_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = headerSummary,
                            fontSize = 12.sp,
                            color = NCColor.TextSecondary,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenScan) {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = stringResource(R.string.inventory_scan_spool_cd),
                        )
                    }
                    IconButton(onClick = { showShoppingList = true }) {
                        Icon(
                            imageVector = Icons.Filled.ShoppingCart,
                            contentDescription = stringResource(R.string.inventory_shopping_list_cd),
                        )
                    }
                    IconButton(onClick = { showAddSheet = true }) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.inventory_add_spool_cd),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        val context = LocalContext.current
        val listBlock: @Composable () -> Unit = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "search-bar") {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        placeholder = { Text(stringResource(R.string.inventory_search_placeholder)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item(key = "filters") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(InventoryFilter.entries) { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = { Text(f.localizedTitle()) },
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

                if (filtered.isEmpty()) {
                    item(key = "empty-spools") {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.inventory_empty),
                                color = NCColor.TextSecondary,
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { spool ->
                        val caption = spool.localizedLocationCaption(
                            context = context,
                            printerName = { id -> appStore.printerById(id)?.name },
                            amsUnitName = { id, unitIdx -> appStore.printerById(id)?.amsUnitName(unitIdx) },
                        )
                        SpoolCard(
                            spool = spool,
                            locationCaption = caption,
                            onEdit = { editingSpool = spool },
                            onAddToShoppingList = { scope.launch { appStore.addToShoppingList(spool) } },
                            onArchiveToggle = {
                                scope.launch {
                                    if (spool.isArchived) {
                                        appStore.restoreSpool(spool.id)
                                    } else {
                                        appStore.archiveSpool(spool.id)
                                    }
                                }
                            },
                            onDelete = { spoolPendingDeletion = spool },
                        )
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
                listBlock()
            }
        } else {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = { scope.launch { appStore.refresh() } },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                listBlock()
            }
        }
    }

    if (showAddSheet) {
        EditSpoolSheet(
            existingSpool = null,
            appStore = appStore,
            onDismiss = { showAddSheet = false },
        )
    }

    editingSpool?.let { target ->
        EditSpoolSheet(
            existingSpool = target,
            appStore = appStore,
            onDismiss = { editingSpool = null },
        )
    }

    if (showShoppingList) {
        ShoppingListSheet(
            state = state,
            appStore = appStore,
            onDismiss = { showShoppingList = false },
        )
    }

    spoolPendingDeletion?.let { target ->
        AlertDialog(
            onDismissRequest = { spoolPendingDeletion = null },
            title = { Text(stringResource(R.string.inventory_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.inventory_delete_message,
                        target.brand,
                        target.materialWithSubtype,
                        target.colorName,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        spoolPendingDeletion = null
                        scope.launch { appStore.deleteSpool(target.id) }
                    },
                ) {
                    Text(stringResource(R.string.action_delete), color = NCColor.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { spoolPendingDeletion = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpoolCard(
    spool: Spool,
    locationCaption: String,
    onEdit: () -> Unit,
    onAddToShoppingList: () -> Unit,
    onArchiveToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (!spool.isArchived) onEdit else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilamentSwatch(
                colorHex = spool.colorHex,
                colorAlpha = spool.colorAlpha,
                extraColorHexes = spool.extraColorHexes,
                isMulticolorWheel = spool.subtype.equals("Multicolor", ignoreCase = true),
                size = 34.dp,
            )
            Spacer(modifier = Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${spool.materialWithSubtype} · ${spool.colorName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NCColor.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (spool.isLowStock) {
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = stringResource(R.string.inventory_low_badge),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.StatusWarning,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NCColor.StatusWarning.copy(alpha = 0.16f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "${spool.brand} · $locationCaption",
                    fontSize = 12.sp,
                    color = NCColor.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!spool.isArchived) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LinearProgressIndicator(
                    progress = { (spool.remainingPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = if (spool.isLowStock) NCColor.StatusWarning else NCColor.Accent,
                    trackColor = NCColor.Well,
                )
                Spacer(modifier = Modifier.size(10.dp))
                Text(
                    text = stringResource(R.string.inventory_spool_weight, spool.remainingGrams, spool.remainingPercent),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (spool.isLowStock) NCColor.StatusWarning else NCColor.TextSecondary,
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!spool.isArchived) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.inventory_edit_spool_cd),
                        tint = NCColor.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onAddToShoppingList) {
                    Icon(
                        imageVector = Icons.Filled.AddShoppingCart,
                        contentDescription = stringResource(R.string.inventory_add_to_shopping_cd),
                        tint = NCColor.AccentLight,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(onClick = onArchiveToggle) {
                Icon(
                    imageVector = if (spool.isArchived) Icons.Filled.Unarchive else Icons.Filled.Archive,
                    contentDescription = stringResource(if (spool.isArchived) R.string.inventory_restore_spool_cd else R.string.inventory_archive_spool_cd),
                    tint = NCColor.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.inventory_delete_spool_cd),
                    tint = NCColor.Destructive,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
