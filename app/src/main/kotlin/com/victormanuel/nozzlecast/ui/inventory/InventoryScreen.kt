package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.ShoppingCartCheckout
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.FilamentMaterial
import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.StorageLocation
import com.victormanuel.nozzlecast.core.model.StorageLocationHierarchy
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.model.matchesSearch
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatchBackground
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.localizedLocationCaption
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ARCHIVED_CONTENT_OPACITY = 0.55f

private enum class InventoryLayout {
    GRID,
    LIST,
}

private enum class InventoryFilter(
    val titleRes: Int? = null,
    val rawTitle: String? = null,
) {
    ALL(titleRes = R.string.inventory_filter_all),
    IN_AMS(titleRes = R.string.inventory_filter_in_ams),
    IN_STORAGE(titleRes = R.string.inventory_filter_in_storage),
    LOW_STOCK(titleRes = R.string.inventory_filter_low_stock),
    PLA(rawTitle = FilamentMaterial.PLA.rawValue),
    PETG(rawTitle = FilamentMaterial.PETG.rawValue),
    ABS(rawTitle = FilamentMaterial.ABS.rawValue),
    TPU(rawTitle = FilamentMaterial.TPU.rawValue),
    ARCHIVED(titleRes = R.string.inventory_filter_archived),
    ;

    @Composable
    fun label(): String = rawTitle ?: stringResource(titleRes!!)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    state: AppState,
    appStore: AppStore,
    onOpenScan: () -> Unit,
    modifier: Modifier = Modifier,
    focusSpoolId: String? = null,
    onFocusSpoolHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var layout by rememberSaveable { mutableStateOf(InventoryLayout.GRID) }
    var filter by rememberSaveable { mutableStateOf(InventoryFilter.ALL) }
    var search by rememberSaveable { mutableStateOf("") }
    var locationId by rememberSaveable { mutableStateOf<Int?>(null) }
    var editingSpool by remember { mutableStateOf<Spool?>(null) }
    var cardSpoolId by remember { mutableStateOf<String?>(null) }
    var showShoppingList by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Spool?>(null) }
    var archivedToastSpool by remember { mutableStateOf<Spool?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }

    // Arriving from a scan match: show the matched spool and open it.
    LaunchedEffect(focusSpoolId) {
        val id = focusSpoolId ?: return@LaunchedEffect
        val spool = state.spools.firstOrNull { it.id == id }
            ?: state.archivedSpools.firstOrNull { it.id == id }
        if (spool != null) {
            filter = if (spool.isArchived) InventoryFilter.ARCHIVED else InventoryFilter.ALL
            search = ""
            // Archived spools are restore/delete only, so focusing one must not open the editor.
            if (!spool.isArchived) editingSpool = spool
        }
        onFocusSpoolHandled()
    }

    LaunchedEffect(archivedToastSpool?.id) {
        val current = archivedToastSpool ?: return@LaunchedEffect
        delay(8_000L)
        if (archivedToastSpool?.id == current.id) {
            archivedToastSpool = null
        }
    }

    val printerNameLookup: (String) -> String? = remember(appStore) {
        { printerId -> appStore.printerById(printerId)?.name }
    }
    val amsUnitNameLookup: (String, Int) -> String? = remember(appStore) {
        { printerId, amsIndex ->
            appStore.printerById(printerId)?.amsUnitName(amsIndex)
        }
    }

    val sourceSpools = remember(state.spools, state.archivedSpools, filter) {
        when (filter) {
            InventoryFilter.ALL -> state.spools
            InventoryFilter.IN_AMS -> state.spools.filter { it.location is SpoolLocation.Ams }
            InventoryFilter.IN_STORAGE -> state.spools.filter { it.location !is SpoolLocation.Ams }
            InventoryFilter.LOW_STOCK -> state.spools.filter { it.isLowStock }
            InventoryFilter.PLA -> state.spools.filter {
                MaterialFamily.same(it.material, FilamentMaterial.PLA.rawValue)
            }
            InventoryFilter.PETG -> state.spools.filter {
                MaterialFamily.same(it.material, FilamentMaterial.PETG.rawValue)
            }
            InventoryFilter.ABS -> state.spools.filter {
                MaterialFamily.same(it.material, FilamentMaterial.ABS.rawValue)
            }
            InventoryFilter.TPU -> state.spools.filter {
                MaterialFamily.same(it.material, FilamentMaterial.TPU.rawValue)
            }
            InventoryFilter.ARCHIVED -> state.archivedSpools.sortedWith(
                compareByDescending<Spool> { it.archivedAt?.epochSecond ?: Long.MIN_VALUE }
                    .thenBy { it.colorName.lowercase() },
            )
        }
    }

    val captionsById = remember(sourceSpools, context, state.printers) {
        sourceSpools.associate { spool ->
            spool.id to spool.localizedLocationCaption(
                context = context,
                printerName = printerNameLookup,
                amsUnitName = amsUnitNameLookup,
            )
        }
    }

    val activeLocationId = locationId?.takeIf { id -> filter != InventoryFilter.ARCHIVED && state.storageLocations.any { it.id == id } }
    val visibleSpools = remember(sourceSpools, search, captionsById, activeLocationId, state.storageLocations) {
        val query = search.trim()
        val byLocation = if (activeLocationId == null) {
            sourceSpools
        } else {
            sourceSpools.filter { StorageLocationHierarchy.spoolIsIn(it, activeLocationId, state.storageLocations) }
        }
        if (query.isEmpty()) {
            byLocation
        } else {
            byLocation.filter { spool ->
                spool.matchesSearch(query) || captionsById[spool.id]?.contains(query, ignoreCase = true) == true
            }
        }
    }

    val openShoppingCount = remember(state.shoppingList) {
        state.shoppingList.count { it.status != ShoppingListItem.Status.RECEIVED }
    }

    val summaryText = headerSummaryText(
        state = state,
        filter = filter,
        hasSearch = search.isNotBlank() || activeLocationId != null,
        visibleSpools = visibleSpools,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NCColor.CanvasBackground)
            .statusBarsPadding(),
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    try {
                        appStore.refresh()
                    } finally {
                        isRefreshing = false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyVerticalGrid(
                columns = if (layout == InventoryLayout.GRID) {
                    GridCells.Adaptive(minSize = 156.dp)
                } else {
                    GridCells.Fixed(1)
                },
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 96.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(
                    if (layout == InventoryLayout.GRID) 12.dp else 8.dp,
                ),
            ) {
                item(
                    key = "header",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    InventoryHeader(
                        summaryText = summaryText,
                        openShoppingCount = openShoppingCount,
                        onOpenShoppingList = { showShoppingList = true },
                    )
                }

                item(
                    key = "search",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    InventorySearchField(
                        value = search,
                        onValueChange = { search = it },
                    )
                }

                item(
                    key = "filters",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    InventoryFilterBar(
                        selectedFilter = filter,
                        onSelectFilter = { filter = it },
                        locations = if (filter == InventoryFilter.ARCHIVED) emptyList() else state.storageLocations,
                        selectedLocationId = activeLocationId,
                        onSelectLocation = { locationId = it },
                        layout = layout,
                        onToggleLayout = {
                            layout = if (layout == InventoryLayout.GRID) {
                                InventoryLayout.LIST
                            } else {
                                InventoryLayout.GRID
                            }
                        },
                    )
                }

                if (visibleSpools.isEmpty()) {
                    item(
                        key = "empty",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        InventoryEmptyState(
                            filter = filter,
                            searchQuery = search.trim(),
                        )
                    }
                } else {
                    items(
                        items = visibleSpools,
                        key = { it.id },
                    ) { spool ->
                        val locationCaption = captionsById[spool.id].orEmpty()
                        val onShoppingList = remember(state.shoppingList, spool.id, spool.colorName, spool.material) {
                            appStore.shoppingListItemFor(spool) != null
                        }
                        if (layout == InventoryLayout.GRID) {
                            SpoolGridCard(
                                spool = spool,
                                locationCaption = locationCaption,
                                isOnShoppingList = onShoppingList,
                                onEdit = { editingSpool = spool },
                                onOpenCard = { cardSpoolId = spool.id },
                                onAddToShoppingList = {
                                    scope.launch { appStore.addToShoppingList(spool) }
                                },
                                onArchive = {
                                    scope.launch {
                                        appStore.archiveSpool(spool.id)
                                        archivedToastSpool = spool
                                    }
                                },
                                onRestore = {
                                    scope.launch { appStore.restoreSpool(spool.id) }
                                },
                                onDeleteRequest = { pendingDelete = spool },
                            )
                        } else {
                            SpoolListRow(
                                spool = spool,
                                locationCaption = locationCaption,
                                isOnShoppingList = onShoppingList,
                                onEdit = { editingSpool = spool },
                                onOpenCard = { cardSpoolId = spool.id },
                                onAddToShoppingList = {
                                    scope.launch { appStore.addToShoppingList(spool) }
                                },
                                onArchive = {
                                    scope.launch {
                                        appStore.archiveSpool(spool.id)
                                        archivedToastSpool = spool
                                    }
                                },
                                onRestore = {
                                    scope.launch { appStore.restoreSpool(spool.id) }
                                },
                                onDeleteRequest = { pendingDelete = spool },
                            )
                        }
                    }

                    if (filter == InventoryFilter.ARCHIVED) {
                        item(
                            key = "archived_footer",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            Text(
                                text = stringResource(R.string.inventory_archived_footer),
                                fontSize = 12.sp,
                                color = NCColor.TextTertiary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        ArchivedSpoolUndoBar(
            spool = archivedToastSpool,
            onUndo = { target ->
                archivedToastSpool = null
                scope.launch { appStore.restoreSpool(target.id) }
            },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 88.dp, bottom = 18.dp)
                .zIndex(2f),
        )

        FloatingActionButton(
            onClick = onOpenScan,
            shape = CircleShape,
            containerColor = NCColor.Accent,
            contentColor = NCColor.OnAccent,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 6.dp,
                pressedElevation = 10.dp,
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .size(56.dp)
                .zIndex(2f),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.inventory_add_spool_cd),
                modifier = Modifier.size(28.dp),
            )
        }
    }

    cardSpoolId?.let { id ->
        SpoolCardSheet(spoolId = id, state = state, appStore = appStore, onDismiss = { cardSpoolId = null })
    }

    editingSpool?.let { spool ->
        EditSpoolSheet(
            existingSpool = spool,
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

    pendingDelete?.let { spool ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = NCColor.SheetBackground,
            title = {
                Text(
                    text = stringResource(R.string.inventory_delete_title),
                    color = NCColor.TextPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.inventory_delete_message,
                        spool.colorName,
                        spool.materialWithSubtype,
                        spool.brand ?: "Unknown",
                    ),
                    color = NCColor.TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        scope.launch { appStore.deleteSpool(spool.id) }
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = NCColor.Destructive,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = NCColor.TextSecondary,
                    )
                }
            },
        )
    }
}

@Composable
private fun headerSummaryText(
    state: AppState,
    filter: InventoryFilter,
    hasSearch: Boolean,
    visibleSpools: List<Spool>,
): String {
    if (filter == InventoryFilter.ARCHIVED) {
        return if (hasSearch) {
            stringResource(
                R.string.inventory_summary_archived_filtered,
                visibleSpools.size,
                state.archivedSpools.size,
            )
        } else {
            stringResource(R.string.inventory_summary_archived, state.archivedSpools.size)
        }
    }

    val totalWeightGrams = remember(visibleSpools) {
        visibleSpools.sumOf { spool ->
            ((spool.remainingPercent / 100.0) * spool.netWeightGrams).roundToInt()
        }
    }
    val lowCount = remember(state.spools) { state.spools.count { it.isLowStock } }

    return when {
        filter != InventoryFilter.ALL || hasSearch -> stringResource(
            R.string.inventory_summary_filtered,
            visibleSpools.size,
            state.spools.size,
            totalWeightGrams,
        )
        lowCount > 0 -> stringResource(
            R.string.inventory_summary_with_low,
            state.spools.size,
            totalWeightGrams,
            lowCount,
        )
        else -> stringResource(
            R.string.inventory_summary_all,
            state.spools.size,
            totalWeightGrams,
        )
    }
}

@Composable
private fun InventoryHeader(
    summaryText: String,
    openShoppingCount: Int,
    onOpenShoppingList: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.inventory_title),
                fontSize = 32.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                color = NCColor.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = summaryText,
                fontSize = 13.sp,
                color = NCColor.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val shoppingCd = stringResource(R.string.inventory_shopping_list_cd)
        Box(modifier = Modifier.padding(top = 2.dp, end = 2.dp)) {
            Surface(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenShoppingList)
                    .semantics { contentDescription = shoppingCd },
                shape = CircleShape,
                color = NCColor.CardFill,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ShoppingCart,
                        contentDescription = null,
                        tint = NCColor.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (openShoppingCount > 0) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-4).dp)
                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp),
                    shape = CircleShape,
                    color = NCColor.Accent,
                ) {
                    Text(
                        text = if (openShoppingCount > 99) "99+" else openShoppingCount.toString(),
                        color = NCColor.OnAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InventorySearchField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.06f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(18.dp),
            )

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(R.string.inventory_search_placeholder),
                        fontSize = 15.sp,
                        color = NCColor.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(NCColor.AccentLight),
                    textStyle = TextStyle(
                        color = NCColor.TextPrimary,
                        fontSize = 15.sp,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = stringResource(R.string.inventory_clear_search_cd),
                        tint = NCColor.TextTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InventoryFilterBar(
    selectedFilter: InventoryFilter,
    onSelectFilter: (InventoryFilter) -> Unit,
    locations: List<StorageLocation>,
    selectedLocationId: Int?,
    onSelectLocation: (Int?) -> Unit,
    layout: InventoryLayout,
    onToggleLayout: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (locations.isNotEmpty()) {
                item(key = "location-filter") {
                    LocationFilterChip(locations, selectedLocationId, onSelectLocation)
                }
            }
            items(InventoryFilter.entries) { candidate ->
                val selected = candidate == selectedFilter
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectFilter(candidate) },
                    shape = RoundedCornerShape(50),
                    color = if (selected) NCColor.Accent else Color.White.copy(alpha = 0.06f),
                ) {
                    Text(
                        text = candidate.label(),
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) NCColor.OnAccent else NCColor.TextSecondary,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    )
                }
            }
        }

        val toggleCd = stringResource(
            if (layout == InventoryLayout.GRID) {
                R.string.inventory_switch_to_list_cd
            } else {
                R.string.inventory_switch_to_grid_cd
            },
        )
        Surface(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleLayout)
                .semantics { contentDescription = toggleCd },
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.07f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (layout == InventoryLayout.GRID) {
                        Icons.AutoMirrored.Rounded.ViewList
                    } else {
                        Icons.Rounded.GridView
                    },
                    contentDescription = null,
                    tint = NCColor.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun InventoryEmptyState(
    filter: InventoryFilter,
    searchQuery: String,
) {
    val message = when {
        searchQuery.isNotBlank() -> stringResource(R.string.inventory_empty_search, searchQuery)
        filter == InventoryFilter.ARCHIVED -> stringResource(R.string.inventory_empty_archived)
        else -> stringResource(R.string.inventory_empty)
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Inventory2,
                contentDescription = null,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = NCColor.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SpoolGridCard(
    spool: Spool,
    locationCaption: String,
    isOnShoppingList: Boolean,
    onEdit: () -> Unit,
    onOpenCard: () -> Unit,
    onAddToShoppingList: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var menuExpanded by remember { mutableStateOf(false) }
    val dimming = if (spool.isArchived) ARCHIVED_CONTENT_OPACITY else 1f
    val brandText = spool.brand?.takeUnless { it.isBlank() || it == "Unknown" }.orEmpty()

    Box(modifier = Modifier.fillMaxWidth()) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            contentPadding = 10.dp,
            onClick = if (spool.isArchived) null else onEdit,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menuExpanded = true
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
            ) {
                FilamentSwatchBackground(
                    spool = spool,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .alpha(dimming),
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(8.dp)
                        .alpha(dimming),
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, Color.Black.copy(alpha = 0.12f)),
                ) {
                    Text(
                        text = spool.colorName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.Black.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                if (spool.isArchived) {
                    ArchivedBadge(
                        size = 20.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .alpha(dimming),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = spool.materialWithSubtype,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NCColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = brandText,
                    fontSize = 11.sp,
                    color = NCColor.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SpoolProgressBar(
                        spool = spool,
                        modifier = Modifier.weight(1f),
                    )
                    RemainingLabel(
                        spool = spool,
                        fontSize = 10.sp,
                    )
                }

                Text(
                    text = locationCaption,
                    fontSize = 11.sp,
                    color = NCColor.TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        SpoolContextMenu(
            expanded = menuExpanded,
            spool = spool,
            isOnShoppingList = isOnShoppingList,
            onDismiss = { menuExpanded = false },
            onEdit = {
                menuExpanded = false
                onEdit()
            },
            onOpenCard = {
                menuExpanded = false
                onOpenCard()
            },
            onAddToShoppingList = {
                menuExpanded = false
                onAddToShoppingList()
            },
            onArchive = {
                menuExpanded = false
                onArchive()
            },
            onRestore = {
                menuExpanded = false
                onRestore()
            },
            onDeleteRequest = {
                menuExpanded = false
                onDeleteRequest()
            },
        )
    }
}

@Composable
private fun SpoolListRow(
    spool: Spool,
    locationCaption: String,
    isOnShoppingList: Boolean,
    onEdit: () -> Unit,
    onOpenCard: () -> Unit,
    onAddToShoppingList: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var menuExpanded by remember { mutableStateOf(false) }
    val dimming = if (spool.isArchived) ARCHIVED_CONTENT_OPACITY else 1f
    val brandText = spool.brand?.takeUnless { it.isBlank() || it == "Unknown" }

    Box(modifier = Modifier.fillMaxWidth()) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
            contentPadding = 10.dp,
            onClick = if (spool.isArchived) null else onEdit,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menuExpanded = true
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.size(44.dp)) {
                    FilamentSwatchBackground(
                        spool = spool,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .alpha(dimming),
                    )
                    if (spool.isArchived) {
                        ArchivedBadge(
                            size = 16.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 4.dp, y = 4.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(dimming),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = spool.materialWithSubtype,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NCColor.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val subtitle = buildList {
                        add(spool.colorName)
                        if (brandText != null) add(brandText)
                        if (locationCaption.isNotEmpty()) add(locationCaption)
                    }.joinToString(" · ")
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = NCColor.TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SpoolProgressBar(
                            spool = spool,
                            modifier = Modifier.weight(1f),
                        )
                        RemainingLabel(
                            spool = spool,
                            fontSize = 10.5.sp,
                        )
                    }
                }
            }
        }

        SpoolContextMenu(
            expanded = menuExpanded,
            spool = spool,
            isOnShoppingList = isOnShoppingList,
            onDismiss = { menuExpanded = false },
            onEdit = {
                menuExpanded = false
                onEdit()
            },
            onOpenCard = {
                menuExpanded = false
                onOpenCard()
            },
            onAddToShoppingList = {
                menuExpanded = false
                onAddToShoppingList()
            },
            onArchive = {
                menuExpanded = false
                onArchive()
            },
            onRestore = {
                menuExpanded = false
                onRestore()
            },
            onDeleteRequest = {
                menuExpanded = false
                onDeleteRequest()
            },
        )
    }
}

@Composable
private fun SpoolProgressBar(
    spool: Spool,
    modifier: Modifier = Modifier,
) {
    val fraction = (spool.remainingPercent / 100.0).coerceIn(0.0, 1.0).toFloat()
    val tint = remember(spool.colorHex, spool.isLowStock) {
        val parsed = parseHexColor(spool.colorHex)
        val luminance = 0.299f * parsed.red + 0.587f * parsed.green + 0.114f * parsed.blue
        when {
            luminance < 0.15f -> Color(0xFF9EA3AE)
            else -> parsed
        }
    }

    Box(
        modifier = modifier
            .height(3.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.12f)),
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(50))
                    .background(tint),
            )
        }
    }
}

@Composable
private fun RemainingLabel(
    spool: Spool,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (spool.isLowStock) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = stringResource(R.string.inventory_low_badge),
                tint = NCColor.StatusWarning,
                modifier = Modifier.size(9.dp),
            )
        }
        Text(
            text = "${spool.remainingPercent}%",
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = if (spool.isLowStock) NCColor.StatusWarning else NCColor.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun ArchivedBadge(
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.70f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Archive,
                contentDescription = stringResource(R.string.inventory_filter_archived),
                tint = Color.White,
                modifier = Modifier.size(size * 0.5f),
            )
        }
    }
}

@Composable
private fun SpoolContextMenu(
    expanded: Boolean,
    spool: Spool,
    isOnShoppingList: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onOpenCard: () -> Unit,
    onAddToShoppingList: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDeleteRequest: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = NCColor.SheetBackground,
    ) {
        if (!spool.isArchived) {
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = NCColor.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.action_edit),
                        color = NCColor.TextPrimary,
                    )
                },
                onClick = onEdit,
            )

            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = NCColor.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.inventory_action_card),
                        color = NCColor.TextPrimary,
                    )
                },
                onClick = onOpenCard,
            )

            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = if (isOnShoppingList) {
                            Icons.Rounded.ShoppingCartCheckout
                        } else {
                            Icons.Rounded.AddShoppingCart
                        },
                        contentDescription = null,
                        tint = if (isOnShoppingList) NCColor.TextTertiary else NCColor.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = stringResource(
                            if (isOnShoppingList) {
                                R.string.inventory_on_shopping_list
                            } else {
                                R.string.inventory_add_to_shopping_list
                            },
                        ),
                        color = if (isOnShoppingList) NCColor.TextTertiary else NCColor.TextPrimary,
                    )
                },
                enabled = !isOnShoppingList,
                onClick = onAddToShoppingList,
            )

            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Archive,
                        contentDescription = null,
                        tint = NCColor.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.inventory_action_archive),
                        color = NCColor.TextPrimary,
                    )
                },
                onClick = onArchive,
            )
        } else {
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Unarchive,
                        contentDescription = null,
                        tint = NCColor.TextPrimary,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.inventory_action_restore),
                        color = NCColor.TextPrimary,
                    )
                },
                onClick = onRestore,
            )
        }

        HorizontalDivider(color = NCColor.Divider)

        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = NCColor.Destructive,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.inventory_action_delete_ellipsis),
                    color = NCColor.Destructive,
                )
            },
            onClick = onDeleteRequest,
        )
    }
}

@Composable
private fun ArchivedSpoolUndoBar(
    spool: Spool?,
    onUndo: (Spool) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = spool != null,
        enter = slideInVertically { it / 2 } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
        modifier = modifier,
    ) {
        if (spool != null) {
            Surface(
                shape = RoundedCornerShape(50),
                color = NCColor.SheetBackground,
                border = BorderStroke(1.dp, NCColor.CardBorder),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Archive,
                        contentDescription = null,
                        tint = NCColor.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.inventory_archived_undo_message,
                            spool.colorName,
                            spool.material,
                        ),
                        fontSize = 13.sp,
                        color = NCColor.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TextButton(
                        onClick = { onUndo(spool) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_undo),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.AccentLight,
                        )
                    }
                }
            }
        }
    }
}

/** Nested storage-location filter (Bambuddy 1.4.2+): picking a parent includes everything inside it. */
@Composable
private fun LocationFilterChip(
    locations: List<StorageLocation>,
    selectedId: Int?,
    onSelect: (Int?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val selected = locations.firstOrNull { it.id == selectedId }
    Box {
        Surface(
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { open = true },
            shape = RoundedCornerShape(50),
            color = if (selected != null) NCColor.Accent else Color.White.copy(alpha = 0.06f),
        ) {
            Text(
                text = (selected?.name ?: stringResource(R.string.inventory_location_filter)) + " ▾",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (selected != null) NCColor.OnAccent else NCColor.TextSecondary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.inventory_location_all)) },
                onClick = { onSelect(null); open = false },
            )
            locations.forEach { loc ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "\u2003".repeat(loc.depth) + loc.name + (loc.spoolCount?.let { " ($it)" } ?: ""),
                            fontWeight = if (loc.id == selectedId) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { onSelect(loc.id); open = false },
                )
            }
        }
    }
}
