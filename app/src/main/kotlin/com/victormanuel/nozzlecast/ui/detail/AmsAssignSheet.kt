package com.victormanuel.nozzlecast.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmsAssignSheet(
    printer: Printer,
    amsIndex: Int,
    trayIndex: Int,
    spools: List<Spool>,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var searchText by remember { mutableStateOf("") }
    var mismatchSpool by remember { mutableStateOf<Spool?>(null) }

    val unit = printer.amsUnits.firstOrNull { it.index == amsIndex }
    val occupantTray = unit?.trays?.firstOrNull { it.trayIndex == trayIndex }
    val occupant = appStore.spoolById(occupantTray?.spoolId)
    val trayMaterial = occupantTray?.rawMaterialLabel.orEmpty()
    val fallbackAmsName = stringResource(R.string.ams_fallback_name)
    val unitTitle = if (printer.amsUnits.size > 1) {
        (printer.amsUnitName(amsIndex) ?: fallbackAmsName) + " · "
    } else {
        ""
    }

    val filteredSpools = remember(spools, searchText) {
        val q = searchText.trim()
        if (q.isEmpty()) {
            spools
        } else {
            spools.filter {
                it.colorName.contains(q, ignoreCase = true) ||
                    it.brand.contains(q, ignoreCase = true) ||
                    it.material.contains(q, ignoreCase = true)
            }
        }
    }

    fun assignAndClose(spool: Spool) {
        scope.launch {
            appStore.assignSpool(spool.id, printer.id, amsIndex, trayIndex)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.ams_assign_slot_header, printer.name, unitTitle, trayIndex + 1),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )

                when {
                    occupant != null -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilamentSwatch(
                                colorHex = occupant.colorHex,
                                colorAlpha = occupant.colorAlpha,
                                extraColorHexes = occupant.extraColorHexes,
                                isMulticolorWheel = occupant.subtype.equals("Multicolor", ignoreCase = true),
                                size = 22.dp,
                            )
                            Text(
                                text = "${occupant.materialWithSubtype} · ${occupant.colorName}",
                                fontSize = 14.sp,
                                color = NCColor.TextSecondary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        appStore.unassignSlot(printer.id, amsIndex, trayIndex)
                                        onDismiss()
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.action_remove), color = NCColor.Destructive, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    occupantTray?.needsAssignment == true -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilamentSwatch(
                                colorHex = occupantTray.rawColorHex,
                                size = 22.dp,
                            )
                            Text(
                                text = stringResource(R.string.ams_assign_unmatched_slot, occupantTray.rawMaterialLabel ?: stringResource(R.string.ams_assign_unknown_material)),
                                fontSize = 12.5.sp,
                                color = NCColor.StatusWarning,
                            )
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(R.string.ams_assign_empty_slot),
                            fontSize = 13.sp,
                            color = NCColor.TextTertiary,
                        )
                    }
                }

                if (printer.lacksDeveloperMode) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = NCColor.TextTertiary,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.ams_assign_dev_lan_warning),
                            fontSize = 12.sp,
                            color = NCColor.TextTertiary,
                        )
                    }
                }

                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = { Text(stringResource(R.string.ams_assign_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = NCColor.Divider)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
            ) {
                items(filteredSpools, key = { it.id }) { spool ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!MaterialFamily.same(trayMaterial, spool.material)) {
                                    mismatchSpool = spool
                                } else {
                                    assignAndClose(spool)
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FilamentSwatch(
                            colorHex = spool.colorHex,
                            colorAlpha = spool.colorAlpha,
                            extraColorHexes = spool.extraColorHexes,
                            isMulticolorWheel = spool.subtype.equals("Multicolor", ignoreCase = true),
                            size = 24.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${spool.materialWithSubtype} · ${spool.colorName}",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = NCColor.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.ams_assign_spool_weight, spool.brand, spool.remainingGrams, spool.remainingPercent),
                                fontSize = 12.sp,
                                color = NCColor.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                    HorizontalDivider(
                        color = NCColor.Divider,
                        modifier = Modifier.padding(start = 56.dp),
                    )
                }

                if (filteredSpools.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.ams_assign_no_matches, searchText),
                            fontSize = 13.sp,
                            color = NCColor.TextTertiary,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }

    mismatchSpool?.let { candidate ->
        val slotDesc = if (trayMaterial.isEmpty()) {
            stringResource(R.string.ams_assign_slot_empty_desc)
        } else {
            stringResource(R.string.ams_assign_slot_mismatch_desc, trayMaterial, candidate.material)
        }
        AlertDialog(
            onDismissRequest = { mismatchSpool = null },
            title = { Text(stringResource(R.string.ams_assign_mismatch_title)) },
            text = { Text(stringResource(R.string.ams_assign_mismatch_message, slotDesc, candidate.materialWithSubtype, candidate.colorName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = candidate
                        mismatchSpool = null
                        assignAndClose(target)
                    },
                ) {
                    Text(stringResource(R.string.ams_assign_anyway), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(onClick = { mismatchSpool = null }) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }
}
