package com.victormanuel.nozzlecast.ui.prints

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.ReprintAmsMatcher
import com.victormanuel.nozzlecast.core.network.BambuddyRequiredFilamentDto
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** What is being queued: a finished print's archive, or a file from the server's library. */
sealed interface ReprintSource {
    val title: String
    val subtitle: String?
    val archiveId: Int? get() = null
    val libraryFileId: Int? get() = null
    val plateId: Int? get() = null
    val preferredPrinterId: String? get() = null
    val slicedForModel: String? get() = null

    data class Archive(
        override val title: String,
        override val archiveId: Int,
        override val plateId: Int?,
        override val preferredPrinterId: String?,
        override val subtitle: String?,
    ) : ReprintSource

    data class LibraryFile(
        val fileId: Int,
        override val title: String,
        override val subtitle: String?,
        override val slicedForModel: String?,
    ) : ReprintSource {
        override val libraryFileId: Int get() = fileId
    }
}

private enum class DispatchMode(val manualStart: Boolean, val insertAtTop: Boolean) {
    QUEUE_NEXT(false, true),
    QUEUE_END(false, false),
    STAGE_ONLY(true, false),
}

/** Reprint or print-a-file sheet: pick a printer, map filament to loaded trays, choose when to print. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReprintSheet(
    source: ReprintSource,
    state: AppState,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val printers = state.printers
    var printerId by remember {
        mutableStateOf(
            source.preferredPrinterId?.takeIf { id -> printers.any { it.id == id } }
                ?: source.slicedForModel?.lowercase()?.let { sliced ->
                    printers.firstOrNull { it.model.lowercase().let { m -> m.contains(sliced) || sliced.contains(m) } }?.id
                }
                ?: printers.firstOrNull()?.id.orEmpty(),
        )
    }
    var requirements by remember { mutableStateOf<List<BambuddyRequiredFilamentDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var requirementsError by remember { mutableStateOf<String?>(null) }
    val selections = remember { mutableStateMapOf<Int, Int>() }
    var mode by remember { mutableStateOf(DispatchMode.QUEUE_NEXT) }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }

    val printer = printers.firstOrNull { it.id == printerId }
    val context = LocalContext.current
    val options = remember(printer, state.spools) {
        printer?.let { p ->
            ReprintAmsMatcher.loadedOptions(
                printer = p,
                spoolById = { id -> state.spools.firstOrNull { it.id == id } },
                slotLabel = { unit, slot -> context.getString(R.string.reprint_ams_slot_format, unit, slot) },
                externalLabel = { count, tray ->
                    context.getString(
                        when {
                            count > 1 && tray == 0 -> R.string.reprint_external_left
                            count > 1 -> R.string.reprint_external_right
                            else -> R.string.detail_external_spool
                        },
                    )
                },
            )
        }.orEmpty()
    }
    val active = remember(requirements) { ReprintAmsMatcher.activeRequirements(requirements) }

    LaunchedEffect(source) {
        loading = true
        requirementsError = null
        try {
            requirements = appStore.filamentRequirements(source.archiveId, source.libraryFileId, source.plateId).filaments
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            requirementsError = e.message
        }
        loading = false
    }
    LaunchedEffect(printerId, requirements) {
        selections.clear()
        selections.putAll(ReprintAmsMatcher.autoMap(requirements, options))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (source.libraryFileId != null) R.string.reprint_title_file else R.string.reprint_title),
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            )
            Column {
                Text(source.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                source.plateId?.let { Text(stringResource(R.string.reprint_plate, it), fontSize = 12.5.sp, color = NCColor.TextSecondary) }
                source.subtitle?.let { Text(it, fontSize = 12.sp, color = NCColor.TextTertiary) }
            }

            SectionLabel(stringResource(R.string.reprint_target_printer))
            if (printers.isEmpty()) {
                Text(stringResource(R.string.reprint_no_printers), color = NCColor.TextTertiary)
            } else {
                PrinterPicker(printers, printerId) { printerId = it }
            }
            if (printer?.lacksDeveloperMode == true) {
                Text(stringResource(R.string.reprint_no_dev_lan), fontSize = 12.sp, color = NCColor.StatusWarning)
            }

            SectionLabel(stringResource(R.string.reprint_ams_mapping))
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = NCColor.Accent)
                    Text(stringResource(R.string.reprint_reading_requirements), color = NCColor.TextSecondary)
                }
                requirementsError != null -> Text(requirementsError!!, fontSize = 12.5.sp, color = NCColor.TextTertiary)
                active.isEmpty() -> Text(stringResource(R.string.reprint_server_matches), color = NCColor.TextSecondary)
                else -> active.forEach { req ->
                    FilamentRow(req, options, selections[req.slotId]) { choice ->
                        if (choice == null) selections.remove(req.slotId) else selections[req.slotId] = choice
                    }
                }
            }
            Text(stringResource(R.string.reprint_ams_footer), fontSize = 11.5.sp, color = NCColor.TextTertiary)

            SectionLabel(stringResource(R.string.reprint_when))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DispatchMode.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = mode == option,
                        onClick = { mode = option },
                        shape = SegmentedButtonDefaults.itemShape(index, DispatchMode.entries.size),
                    ) {
                        Text(
                            stringResource(
                                when (option) {
                                    DispatchMode.QUEUE_NEXT -> R.string.reprint_mode_next
                                    DispatchMode.QUEUE_END -> R.string.reprint_mode_end
                                    DispatchMode.STAGE_ONLY -> R.string.reprint_mode_stage
                                },
                            ),
                            fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
            }

            submitError?.let { Text(it, fontSize = 13.sp, color = NCColor.StatusError) }

            Button(
                enabled = !submitting && printerId.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    submitting = true
                    submitError = null
                    scope.launch {
                        try {
                            appStore.enqueuePrint(
                                archiveId = source.archiveId,
                                libraryFileId = source.libraryFileId,
                                printerId = printerId,
                                plateId = source.plateId,
                                amsMapping = ReprintAmsMatcher.buildAmsMapping(active, selections.toMap()),
                                manualStart = mode.manualStart,
                                insertAtTop = mode.insertAtTop,
                            )
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            submitError = e.message
                        }
                        submitting = false
                    }
                },
            ) {
                Text(stringResource(if (mode == DispatchMode.STAGE_ONLY) R.string.reprint_confirm_stage else R.string.reprint_confirm))
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NCColor.TextSecondary)
}

@Composable
private fun PrinterPicker(printers: List<Printer>, selectedId: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = printers.firstOrNull { it.id == selectedId }
    Box {
        Text(
            text = (selected?.let { "${it.name} (${it.model})" } ?: "") + " ▾",
            color = NCColor.AccentLight, fontSize = 14.sp,
            modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable { open = true }.padding(vertical = 6.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            printers.forEach { p ->
                DropdownMenuItem(text = { Text("${p.name} (${p.model})") }, onClick = { onSelect(p.id); open = false })
            }
        }
    }
}

@Composable
private fun FilamentRow(
    req: BambuddyRequiredFilamentDto,
    options: List<ReprintAmsMatcher.SlotOption>,
    chosenGlobalId: Int?,
    onChoose: (Int?) -> Unit,
) {
    val chosen = options.firstOrNull { it.globalId == chosenGlobalId }
    val mismatch = chosen != null && !ReprintAmsMatcher.sameMaterialFamily(chosen.material, req.type)
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            req.color?.takeIf { it.isNotBlank() }?.let {
                Box(Modifier.size(12.dp).clip(CircleShape).background(parseHexColor(it)))
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.reprint_slot_type, req.slotId, req.type), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                req.usedGrams?.let {
                    Text(stringResource(R.string.reprint_grams, it.roundToInt()), fontSize = 11.5.sp, color = NCColor.TextTertiary)
                }
            }
            Box {
                Text(
                    (chosen?.label ?: stringResource(R.string.reprint_auto)) + " ▾",
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = if (mismatch) NCColor.StatusWarning else NCColor.AccentLight,
                    modifier = Modifier.clickable { open = true }.padding(6.dp),
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.reprint_auto_server)) }, onClick = { onChoose(null); open = false })
                    options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(if (option.material.isEmpty()) option.label else "${option.label} · ${option.material}") },
                            onClick = { onChoose(option.globalId); open = false },
                        )
                    }
                }
            }
        }
        if (mismatch && chosen != null) {
            Text(stringResource(R.string.reprint_mismatch, chosen.material, req.type), fontSize = 11.5.sp, color = NCColor.StatusWarning)
        }
    }
}
