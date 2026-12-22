package com.victormanuel.nozzlecast.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch

private const val MIN_TEMP = 45
private const val MAX_TEMP = 85
private const val MIN_HOURS = 1
private const val MAX_HOURS = 24

/**
 * Starts an AMS drying cycle. Temperature and time start from the server's plan (the same one its
 * auto-drying uses). Needs Developer LAN mode like pause and stop, and has not been tested on a printer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DryingSheet(
    appStore: AppStore,
    printerId: String,
    unitTitle: String,
    amsIndex: Int,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var temp by remember { mutableIntStateOf(55) }
    var hours by remember { mutableIntStateOf(8) }
    var filament by remember { mutableStateOf("") }
    var isLoadingPlan by remember { mutableStateOf(true) }

    LaunchedEffect(printerId, amsIndex) {
        appStore.dryingPlan(printerId, amsIndex)?.let { plan ->
            plan.temp?.let { temp = it.coerceIn(MIN_TEMP, MAX_TEMP) }
            plan.hours?.let { hours = it.coerceIn(MIN_HOURS, MAX_HOURS) }
            filament = plan.filament.orEmpty()
        }
        isLoadingPlan = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.ams_dry_title, unitTitle),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NCColor.TextPrimary,
            )
            StepperRow(
                label = stringResource(R.string.ams_dry_temperature),
                value = stringResource(R.string.ams_temp_c, temp),
                canDecrease = temp > MIN_TEMP,
                canIncrease = temp < MAX_TEMP,
                onDecrease = { temp = (temp - 5).coerceAtLeast(MIN_TEMP) },
                onIncrease = { temp = (temp + 5).coerceAtMost(MAX_TEMP) },
            )
            StepperRow(
                label = stringResource(R.string.ams_dry_time),
                value = stringResource(R.string.ams_dry_hours, hours),
                canDecrease = hours > MIN_HOURS,
                canIncrease = hours < MAX_HOURS,
                onDecrease = { hours = (hours - 1).coerceAtLeast(MIN_HOURS) },
                onIncrease = { hours = (hours + 1).coerceAtMost(MAX_HOURS) },
            )
            if (filament.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.ams_dry_filament_label), fontSize = 14.sp, color = NCColor.TextSecondary)
                    Text(filament, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = NCColor.TextPrimary)
                }
            }
            Text(
                text = stringResource(R.string.ams_dry_footer),
                fontSize = 12.5.sp,
                color = NCColor.TextTertiary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = NCColor.TextSecondary)
                }
                Button(
                    enabled = !isLoadingPlan,
                    onClick = {
                        scope.launch { appStore.startDrying(printerId, amsIndex, temp, hours, filament) }
                        onDismiss()
                    },
                ) {
                    Text(stringResource(R.string.ams_dry_start))
                }
            }
        }
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = NCColor.TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDecrease, enabled = canDecrease) {
                Icon(Icons.Filled.Remove, contentDescription = null)
            }
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = NCColor.TextPrimary)
            IconButton(onClick = onIncrease, enabled = canIncrease) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }
    }
}
