package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolLocation
import com.victormanuel.nozzlecast.core.scan.SlotCandidate
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatchBackground
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch

/**
 * What a scanned spool label opens: a read-only card that says which spool this is, how much is left
 * and where it is, with the two things you usually do with a spool in hand: reorder it and put it in
 * an AMS slot. Editing the record is one tap away, behind Edit.
 *
 * An empty spool leads with archiving and reordering instead, and assigning it is demoted, because
 * assigning makes Bambuddy send the spool's filament settings to the printer.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpoolCardSheet(
    spoolId: String,
    state: AppState,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val current = appStore.spoolById(spoolId)
    var isEditing by remember { mutableStateOf(false) }
    var isPickingSlot by remember { mutableStateOf(false) }
    var isPrintingLabel by remember { mutableStateOf(false) }
    var pendingSlot by remember { mutableStateOf<SlotCandidate?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        if (current == null) {
            Text(
                text = stringResource(R.string.spool_card_not_found),
                color = NCColor.TextSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(20.dp),
            )
            return@ModalBottomSheet
        }
        val isEmpty = !current.isArchived && current.remainingPercent <= 0
        val amsLocation = (current.location as? SpoolLocation.Ams)?.takeIf { !current.isArchived }
        val shoppingItem = appStore.shoppingListItemFor(current)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.spool_card_title), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row {
                    TextButton(onClick = { isPrintingLabel = true }) {
                        Text(stringResource(R.string.label_printer_print_label), color = NCColor.AccentLight)
                    }
                    if (!current.isArchived) {
                        TextButton(onClick = { isEditing = true }) {
                            Text(stringResource(R.string.spool_card_edit), color = NCColor.AccentLight)
                        }
                    }
                }
            }

            // Identity
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                FilamentSwatchBackground(
                    spool = current,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .border(1.dp, NCColor.PrinterWellBorder, CircleShape),
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "${current.materialWithSubtype} · ${current.colorName}",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = NCColor.TextPrimary,
                    )
                    val number = SpoolDeepLink.displayNumber(current.id)
                    Text(
                        text = if (number != null) stringResource(R.string.spool_card_brand_number, current.brand, number) else current.brand,
                        fontSize = 14.sp,
                        color = NCColor.TextSecondary,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(current.material)
                val subtype = current.subtype?.trim()
                if (!subtype.isNullOrEmpty() && !subtype.equals(current.material, ignoreCase = true)) Chip(subtype)
                Chip(current.colorHex.uppercase(), monospaced = true)
                Chip(stringResource(R.string.spool_card_grams, current.netWeightGrams))
                if (current.isArchived) {
                    Chip(stringResource(R.string.inventory_filter_archived), tint = NCColor.TextTertiary)
                } else if (amsLocation != null) {
                    Chip(stringResource(R.string.inventory_filter_in_ams), tint = NCColor.StatusPrinting)
                }
                if (isEmpty) Chip(stringResource(R.string.spool_card_empty_chip), tint = NCColor.StatusError)
            }

            // Stock
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow(stringResource(R.string.spool_card_stock))
                GlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.spool_card_grams_left, current.remainingGrams),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(R.string.spool_card_of_grams, current.netWeightGrams),
                                fontSize = 14.sp,
                                color = NCColor.TextTertiary,
                            )
                        }
                        if (isEmpty) {
                            Text(stringResource(R.string.spool_card_is_empty), fontSize = 13.sp, color = NCColor.StatusError, fontWeight = FontWeight.Medium)
                        } else if (current.isLowStock) {
                            Text(stringResource(R.string.spool_card_running_low), fontSize = 13.sp, color = NCColor.StatusWarning, fontWeight = FontWeight.Medium)
                        }
                        if (isEmpty) {
                            val title = when {
                                amsLocation != null && shoppingItem == null -> R.string.spool_card_retire_ams_list
                                amsLocation != null -> R.string.spool_card_retire_ams
                                shoppingItem == null -> R.string.spool_card_retire_list
                                else -> R.string.spool_card_retire
                            }
                            CardButton(stringResource(title), prominent = true) {
                                scope.launch {
                                    if (shoppingItem == null) appStore.addToShoppingList(current)
                                    if (amsLocation != null) appStore.unassignSlot(amsLocation.printerId, amsLocation.amsIndex, amsLocation.trayIndex)
                                    appStore.archiveSpool(current.id)
                                    onDismiss()
                                }
                            }
                        } else if (shoppingItem != null) {
                            Text(
                                stringResource(R.string.spool_card_on_list, shoppingItem.status.title),
                                fontSize = 13.sp,
                                color = NCColor.AccentLight,
                                fontWeight = FontWeight.Medium,
                            )
                        } else if (!current.isArchived) {
                            CardButton(stringResource(R.string.spool_card_add_shopping)) {
                                scope.launch { appStore.addToShoppingList(current) }
                            }
                        }
                    }
                }
            }

            // Location
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow(stringResource(R.string.spool_card_location))
                GlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            current.locationCaption(
                                printerName = { appStore.printerById(it)?.name },
                                amsUnitName = { printerId, amsIndex -> appStore.printerById(printerId)?.amsUnitName(amsIndex) },
                            ),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (current.isArchived) {
                            CardButton(stringResource(R.string.spool_card_restore), prominent = true) {
                                scope.launch { appStore.restoreSpool(current.id) }
                            }
                        } else if (amsLocation != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CardButton(stringResource(R.string.spool_card_move), modifier = Modifier.weight(1f)) { isPickingSlot = true }
                                CardButton(stringResource(R.string.spool_card_unassign), tint = NCColor.StatusError, modifier = Modifier.weight(1f)) {
                                    scope.launch { appStore.unassignSlot(amsLocation.printerId, amsLocation.amsIndex, amsLocation.trayIndex) }
                                }
                            }
                        } else if (isEmpty) {
                            CardButton(stringResource(R.string.spool_card_assign_anyway), tint = NCColor.StatusWarning) { isPickingSlot = true }
                        } else {
                            appStore.suggestedSlots(current).firstOrNull()?.let { suggestion ->
                                SuggestionCard(appStore.slotTitle(suggestion.printerId, suggestion.amsIndex, suggestion.trayIndex)) {
                                    pendingSlot = suggestion
                                }
                            }
                            CardButton(stringResource(R.string.spool_card_choose_slot)) { isPickingSlot = true }
                        }
                    }
                }
            }

            SpoolPrinterProfilesSection(spoolId = current.id, appStore = appStore)
        }
    }

    if (isPrintingLabel && current != null) {
        LabelPrinterSheet(spool = current, appStore = appStore, onDismiss = { isPrintingLabel = false })
    }

    if (isEditing && current != null) {
        EditSpoolSheet(existingSpool = current, appStore = appStore, onDismiss = { isEditing = false })
    }

    if (isPickingSlot && current != null) {
        SlotPickerSheet(
            state = state,
            appStore = appStore,
            onPick = { slot ->
                isPickingSlot = false
                pendingSlot = slot
            },
            onDismiss = { isPickingSlot = false },
        )
    }

    val slot = pendingSlot
    if (slot != null && current != null) {
        val title = appStore.slotTitle(slot.printerId, slot.amsIndex, slot.trayIndex)
        AlertDialog(
            onDismissRequest = { pendingSlot = null },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
            title = { Text(stringResource(R.string.spool_card_assign_title)) },
            text = { Text(stringResource(R.string.spool_card_assign_message, current.materialWithSubtype, current.colorName, title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingSlot = null
                        scope.launch { appStore.assignSpool(current.id, slot.printerId, slot.amsIndex, slot.trayIndex) }
                    },
                ) { Text(stringResource(R.string.spool_card_assign_confirm), color = NCColor.AccentLight) }
            },
            dismissButton = {
                TextButton(onClick = { pendingSlot = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
        )
    }
}

/** Every AMS slot on every printer, for moving a spool or assigning one the suggestion didn't find. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotPickerSheet(
    state: AppState,
    appStore: AppStore,
    onPick: (SlotCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        val slots = state.printers.flatMap { printer ->
            printer.amsUnits.flatMap { unit ->
                unit.trays.map { tray ->
                    SlotCandidate(printer.id, tray.amsIndex, tray.trayIndex, tray.isLoaded, tray.spoolId, tray.rawMaterialLabel, tray.rawColorHex)
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.spool_card_picker_title), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (slots.isEmpty()) {
                Text(stringResource(R.string.spool_card_picker_empty), color = NCColor.TextSecondary, fontSize = 14.sp)
            }
            slots.forEach { slot ->
                val occupant = appStore.spoolById(slot.assignedSpoolId)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NCColor.WellAlt)
                        .clickable { onPick(slot) }
                        .padding(12.dp),
                ) {
                    Text(appStore.slotTitle(slot.printerId, slot.amsIndex, slot.trayIndex), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    val detail = occupant?.let { "${it.materialWithSubtype} · ${it.colorName}" }
                        ?: slot.materialLabel?.takeIf { slot.isLoaded && it.isNotBlank() }
                        ?: stringResource(R.string.spool_card_picker_empty_slot)
                    Text(detail, fontSize = 12.5.sp, color = NCColor.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, monospaced: Boolean = false, tint: Color? = null) {
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = if (monospaced) FontFamily.Monospace else null,
        color = tint ?: NCColor.TextSecondary,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(tint?.copy(alpha = 0.18f) ?: NCColor.WellAlt)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun CardButton(
    text: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (prominent) NCColor.Accent else (tint?.copy(alpha = 0.15f) ?: NCColor.WellAlt))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (prominent) NCColor.OnAccent else (tint ?: NCColor.AccentLight),
        )
    }
}

@Composable
private fun SuggestionCard(slotTitle: String, onAssign: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NCColor.Accent.copy(alpha = 0.12f))
            .border(1.5.dp, NCColor.Accent, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(slotTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.spool_card_suggestion_reason), fontSize = 12.5.sp, color = NCColor.TextSecondary)
        CardButton(stringResource(R.string.spool_card_assign_this_slot), prominent = true, onClick = onAssign)
    }
}
