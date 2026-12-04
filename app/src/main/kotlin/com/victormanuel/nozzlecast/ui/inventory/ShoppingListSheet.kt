package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.ShoppingListItem
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.localizedTitle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingListSheet(
    state: AppState,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        appStore.loadShoppingList()
    }

    val lowStockSuggestions = remember(state.spools, state.shoppingList) {
        val seen = mutableListOf<Spool>()
        val low = state.spools.filter { it.isLowStock }.sortedBy { it.remainingPercent }
        for (spool in low) {
            if (appStore.shoppingListItemFor(spool) != null) continue
            val alreadySuggested = seen.any {
                it.material.equals(spool.material, ignoreCase = true) &&
                    it.brand.equals(spool.brand, ignoreCase = true) &&
                    (it.subtype ?: "").equals(spool.subtype ?: "", ignoreCase = true) &&
                    it.colorName.equals(spool.colorName, ignoreCase = true)
            }
            if (!alreadySuggested) seen.add(spool)
        }
        seen
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.shopping_list_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_done), color = NCColor.AccentLight)
                }
            }
            HorizontalDivider(color = NCColor.Divider)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (lowStockSuggestions.isNotEmpty()) {
                    item(key = "low-header") {
                        SectionEyebrow(text = stringResource(R.string.shopping_running_low))
                    }
                    items(lowStockSuggestions, key = { "suggest-${it.id}" }) { spool ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilamentSwatch(
                                colorHex = spool.colorHex,
                                colorAlpha = spool.colorAlpha,
                                extraColorHexes = spool.extraColorHexes,
                                isMulticolorWheel = spool.subtype.equals("Multicolor", ignoreCase = true),
                                size = 22.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${spool.brand} ${spool.materialWithSubtype} · ${spool.colorName}",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NCColor.TextPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.shopping_percent_left, spool.remainingPercent),
                                    fontSize = 12.sp,
                                    color = NCColor.StatusWarning,
                                )
                            }
                            IconButton(onClick = { scope.launch { appStore.addToShoppingList(spool) } }) {
                                Icon(
                                    imageVector = Icons.Filled.AddShoppingCart,
                                    contentDescription = stringResource(R.string.inventory_add_to_shopping_cd),
                                    tint = NCColor.AccentLight,
                                )
                            }
                        }
                    }
                }

                ShoppingListItem.Status.entries.forEach { status ->
                    val itemsForStatus = state.shoppingList.filter { it.status == status }
                    if (itemsForStatus.isNotEmpty()) {
                        item(key = "header-${status.rawValue}") {
                            SectionEyebrow(
                                text = status.localizedTitle(),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        items(itemsForStatus, key = { it.id }) { item ->
                            val nextStatus = when (item.status) {
                                ShoppingListItem.Status.PENDING -> ShoppingListItem.Status.PURCHASED
                                ShoppingListItem.Status.PURCHASED -> ShoppingListItem.Status.RECEIVED
                                ShoppingListItem.Status.RECEIVED -> null
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = NCColor.TextPrimary,
                                    )
                                    Text(
                                        text = stringResource(R.string.shopping_qty, item.quantity),
                                        fontSize = 12.sp,
                                        color = NCColor.TextSecondary,
                                    )
                                }
                                if (nextStatus != null) {
                                    TextButton(
                                        onClick = {
                                            scope.launch { appStore.setShoppingListStatus(item.id, nextStatus) }
                                        },
                                    ) {
                                        Text(nextStatus.localizedTitle(), color = NCColor.AccentLight, fontSize = 12.sp)
                                        Spacer(modifier = Modifier.size(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = NCColor.AccentLight,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch { appStore.removeFromShoppingList(item.id) }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.shopping_remove_item_cd),
                                        tint = NCColor.Destructive,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.shoppingList.isEmpty() && lowStockSuggestions.isEmpty()) {
                    item(key = "empty-shopping") {
                        Text(
                            text = stringResource(R.string.shopping_empty),
                            fontSize = 13.sp,
                            color = NCColor.TextTertiary,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}
