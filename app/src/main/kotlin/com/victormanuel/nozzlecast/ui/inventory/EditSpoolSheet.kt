package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.FilamentMaterial
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.model.SpoolUsageRecord
import com.victormanuel.nozzlecast.core.network.SpoolCreateExtras
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditSpoolSheet(
    existingSpool: Spool?,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var material by remember { mutableStateOf(existingSpool?.material ?: "PLA") }
    var subtype by remember { mutableStateOf(existingSpool?.subtype.orEmpty()) }
    var colorName by remember { mutableStateOf(existingSpool?.colorName.orEmpty()) }
    var colorHex by remember { mutableStateOf(existingSpool?.colorHex ?: "#4F7FE0") }
    var brand by remember { mutableStateOf(existingSpool?.brand?.takeUnless { it == "Unknown" }.orEmpty()) }
    var netWeightText by remember { mutableStateOf((existingSpool?.netWeightGrams ?: 1000).toString()) }
    var tempMinText by remember { mutableStateOf(existingSpool?.nozzleTempMin?.toString().orEmpty()) }
    var tempMaxText by remember { mutableStateOf(existingSpool?.nozzleTempMax?.toString().orEmpty()) }
    var costText by remember { mutableStateOf(existingSpool?.costPerKg?.toString().orEmpty()) }
    var note by remember { mutableStateOf(existingSpool?.note.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }

    var usageRecords by remember { mutableStateOf<List<SpoolUsageRecord>?>(null) }

    LaunchedEffect(existingSpool?.id) {
        if (existingSpool != null) {
            usageRecords = appStore.loadSpoolUsage(existingSpool.id)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilamentSwatch(
                    colorHex = colorHex,
                    colorAlpha = existingSpool?.colorAlpha ?: 1.0,
                    size = 28.dp,
                )
                Text(
                    text = stringResource(if (existingSpool == null) R.string.edit_spool_add_title else R.string.edit_spool_edit_title),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilamentMaterial.entries.forEach { preset ->
                    FilterChip(
                        selected = material.equals(preset.rawValue, ignoreCase = true),
                        onClick = { material = preset.rawValue },
                        label = { Text(preset.rawValue) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                            selectedLabelColor = NCColor.TextPrimary,
                        ),
                    )
                }
            }

            OutlinedTextField(
                value = material,
                onValueChange = { material = it },
                label = { Text(stringResource(R.string.edit_spool_material_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = subtype,
                onValueChange = { subtype = it },
                label = { Text(stringResource(R.string.edit_spool_subtype_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = colorName,
                    onValueChange = { colorName = it },
                    label = { Text(stringResource(R.string.edit_spool_color_name_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = colorHex,
                    onValueChange = { colorHex = it },
                    label = { Text(stringResource(R.string.edit_spool_hex_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.7f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text(stringResource(R.string.edit_spool_brand_label)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = netWeightText,
                    onValueChange = { netWeightText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.edit_spool_net_weight_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(0.8f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = tempMinText,
                    onValueChange = { tempMinText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.edit_spool_min_temp_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = tempMaxText,
                    onValueChange = { tempMaxText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.edit_spool_max_temp_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                if (existingSpool != null) {
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text(stringResource(R.string.edit_spool_cost_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (existingSpool != null) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.edit_spool_notes_label)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    val weight = netWeightText.toIntOrNull()?.coerceAtLeast(1) ?: 1000
                    val minT = tempMinText.toIntOrNull()
                    val maxT = tempMaxText.toIntOrNull()
                    val cost = costText.toDoubleOrNull()
                    scope.launch {
                        isSaving = true
                        if (existingSpool == null) {
                            appStore.createSpool(
                                material = material.trim().ifEmpty { "PLA" },
                                colorName = colorName.trim(),
                                colorHex = colorHex.trim(),
                                brand = brand.trim(),
                                netWeightGrams = weight,
                                extras = SpoolCreateExtras(
                                    subtype = subtype.trim().takeIf { it.isNotEmpty() },
                                    nozzleTempMin = minT,
                                    nozzleTempMax = maxT,
                                ),
                            )
                        } else {
                            appStore.updateSpool(
                                spoolId = existingSpool.id,
                                material = material.trim().ifEmpty { existingSpool.material },
                                colorName = colorName.trim(),
                                colorHex = colorHex.trim(),
                                brand = brand.trim(),
                                subtype = subtype.trim().takeIf { it.isNotEmpty() },
                                netWeightGrams = weight,
                                nozzleTempMin = minT,
                                nozzleTempMax = maxT,
                                costPerKg = cost,
                                note = note.trim().takeIf { it.isNotEmpty() },
                            )
                        }
                        isSaving = false
                        onDismiss()
                    }
                },
                enabled = material.isNotBlank() && !isSaving,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NCColor.Accent,
                    contentColor = NCColor.OnAccent,
                ),
            ) {
                Text(
                    text = stringResource(if (existingSpool == null) R.string.edit_spool_add_title else R.string.edit_spool_save_changes),
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (!usageRecords.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = NCColor.Divider)
                Spacer(modifier = Modifier.height(6.dp))
                SectionEyebrow(text = stringResource(R.string.edit_spool_recent_usage))
                usageRecords.orEmpty().take(8).forEach { usage ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = usage.printName,
                            fontSize = 13.sp,
                            color = NCColor.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(R.string.edit_spool_usage_grams, usage.grams.roundToInt()),
                            fontSize = 12.5.sp,
                            color = NCColor.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}
