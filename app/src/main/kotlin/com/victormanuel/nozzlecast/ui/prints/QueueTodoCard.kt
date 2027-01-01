package com.victormanuel.nozzlecast.ui.prints

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.QueueTodoEntry
import com.victormanuel.nozzlecast.core.model.QueueTodoGroup
import com.victormanuel.nozzlecast.core.model.QueueTodoKind
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlin.math.roundToInt

/** "Needs action" at the top of the Queue segment: what waiting jobs need a person for (Bambuddy 1.4+). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueTodoCard(
    groups: List<QueueTodoGroup>,
    totalCount: Int,
    onMarkPlateClear: (printerId: String) -> Unit,
    onStartJob: (jobId: Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(true) }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.queue_todo_title), color = NCColor.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.clip(CircleShape).background(NCColor.StatusWarning).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(totalCount.toString(), color = androidx.compose.ui.graphics.Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (expanded) {
            groups.forEach { group ->
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(group.printerName, color = NCColor.TextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    group.entries.forEach { entry -> TodoEntryRow(group, entry, onMarkPlateClear, onStartJob) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodoEntryRow(
    group: QueueTodoGroup,
    entry: QueueTodoEntry,
    onMarkPlateClear: (String) -> Unit,
    onStartJob: (Int) -> Unit,
) {
    val title = when (entry.kind) {
        QueueTodoKind.PLATE_CLEAR -> stringResource(R.string.queue_todo_plate_clear)
        QueueTodoKind.PLATE_CHANGER_EMPTY -> stringResource(R.string.queue_todo_plate_changer_empty)
        QueueTodoKind.NO_SD_CARD -> stringResource(R.string.queue_todo_no_sd_card)
        QueueTodoKind.LOAD_FILAMENT -> stringResource(R.string.queue_todo_load_filament)
        QueueTodoKind.START_STAGED -> stringResource(R.string.queue_todo_start_staged)
        QueueTodoKind.SENSOR_INTERLOCK -> stringResource(R.string.queue_todo_sensor_interlock)
        QueueTodoKind.POWER_ON_FAILED -> stringResource(R.string.queue_todo_power_on_failed)
        QueueTodoKind.LAST_PRINT_FAILED -> stringResource(R.string.queue_todo_last_print_failed)
        QueueTodoKind.RESTORE_FILE -> stringResource(R.string.queue_todo_restore_file)
        QueueTodoKind.OTHER -> entry.fallbackTitle
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape)
                    .background(if (entry.kind.isWarning) NCColor.StatusError else NCColor.StatusWarning),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = NCColor.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                entry.detail?.let { Text(it, color = NCColor.TextSecondary, fontSize = 12.sp) }
                if (entry.jobs.isNotEmpty()) {
                    Text(
                        entry.jobs.joinToString(", ") { it.name.removeSuffix(".3mf").removeSuffix(".gcode") },
                        color = NCColor.TextTertiary, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (entry.filaments.isNotEmpty()) {
            FlowRow(
                Modifier.padding(start = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                entry.filaments.forEach { fil ->
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(NCColor.WellAlt).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        fil.colorHex?.let { Box(Modifier.size(9.dp).clip(CircleShape).background(parseHexColor(it))) }
                        Text(
                            fil.colorName?.let { "${fil.type} · $it" } ?: fil.type,
                            color = NCColor.TextSecondary, fontSize = 11.5.sp, maxLines = 1,
                        )
                        if (fil.noStock) {
                            Text(stringResource(R.string.queue_todo_out_of_stock), color = NCColor.StatusError, fontSize = 11.5.sp)
                        } else if (fil.isShort && fil.requiredGrams != null) {
                            Text(
                                stringResource(R.string.queue_todo_needs_grams, fil.requiredGrams!!.roundToInt()),
                                color = NCColor.StatusWarning, fontSize = 11.5.sp,
                            )
                        }
                    }
                }
            }
        }
        val printerId = group.printerId
        val startable = entry.jobs.firstOrNull { it.canStart }
        if (entry.kind == QueueTodoKind.PLATE_CLEAR && printerId != null) {
            ActionPill(stringResource(R.string.queue_todo_mark_clear)) { onMarkPlateClear(printerId) }
        } else if (entry.kind == QueueTodoKind.START_STAGED && startable != null) {
            ActionPill(stringResource(R.string.queue_todo_start)) { onStartJob(startable.id) }
        }
    }
}

@Composable
private fun ActionPill(text: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 16.dp).clip(RoundedCornerShape(50)).background(NCColor.Accent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, color = NCColor.OnAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
