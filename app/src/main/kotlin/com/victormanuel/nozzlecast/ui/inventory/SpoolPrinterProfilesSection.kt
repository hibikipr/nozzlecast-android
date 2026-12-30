package com.victormanuel.nozzlecast.ui.inventory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.SpoolKProfile
import com.victormanuel.nozzlecast.core.model.SpoolModelPreset
import com.victormanuel.nozzlecast.core.model.SpoolPresetCatalog
import com.victormanuel.nozzlecast.core.model.SpoolPresetOption
import com.victormanuel.nozzlecast.core.model.SpoolPrinterProfiles
import com.victormanuel.nozzlecast.core.model.SpoolPrinterProfilesState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.launch
import java.util.Locale

/** One per-model preset row being chosen: a printer model and a nozzle size (empty: any). */
private data class PresetTarget(val model: String, val nozzleDiameter: String, val currentCode: String?)

/**
 * What Bambuddy pairs a spool with per printer: its K profiles (one per hotend, read-only) and its slicer
 * presets per printer model, which can be chosen from here. Hidden for demo data; when the server can't be
 * read it says why instead of vanishing.
 */
@Composable
fun SpoolPrinterProfilesSection(spoolId: String, appStore: AppStore) {
    var state by remember(spoolId) { mutableStateOf<SpoolPrinterProfilesState>(SpoolPrinterProfilesState.Loading) }
    var reloads by remember(spoolId) { mutableIntStateOf(0) }
    var target by remember { mutableStateOf<PresetTarget?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(spoolId, reloads) { state = appStore.spoolPrinterProfiles(spoolId) }

    when (val current = state) {
        SpoolPrinterProfilesState.Unavailable -> Unit
        SpoolPrinterProfilesState.Loading -> Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = NCColor.AccentLight)
        }
        is SpoolPrinterProfilesState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionEyebrow(stringResource(R.string.spool_printers_title))
            Text(
                stringResource(
                    when (current.reason) {
                        SpoolPrinterProfilesState.Reason.REFUSED -> R.string.spool_printers_failed_refused
                        SpoolPrinterProfilesState.Reason.NEEDS_NEWER_SERVER -> R.string.spool_printers_failed_newer
                        SpoolPrinterProfilesState.Reason.UNREADABLE -> R.string.spool_printers_failed_unreadable
                        SpoolPrinterProfilesState.Reason.FAILED -> R.string.spool_printers_failed_generic
                    },
                ),
                fontSize = 13.sp,
                color = NCColor.TextTertiary,
            )
        }
        is SpoolPrinterProfilesState.Loaded -> {
            val models = appStore.state.value.printers.map { it.model }.filter { it.isNotEmpty() }.distinct()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow(stringResource(R.string.spool_printers_title))
                if (!current.profiles.isEmpty) {
                    GlassCard {
                        ProfileRows(current.profiles, onPreset = { target = it })
                    }
                }
                if (models.isNotEmpty()) {
                    Box {
                        TextButton(onClick = { menuOpen = true }) {
                            Text(stringResource(R.string.spool_printers_add), color = NCColor.AccentLight, fontSize = 14.sp)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            models.forEach { model ->
                                DropdownMenuItem(
                                    text = { Text(model) },
                                    onClick = {
                                        menuOpen = false
                                        target = PresetTarget(model, "", null)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    target?.let { picked ->
        SpoolPresetPickerSheet(
            spoolId = spoolId,
            appStore = appStore,
            target = picked,
            onSaved = { reloads += 1 },
            onDismiss = { target = null },
        )
    }
}

private sealed interface ProfileEntry {
    val key: String

    data class K(val profile: SpoolKProfile) : ProfileEntry {
        override val key = "k/${profile.id}"
    }

    data class Preset(val preset: SpoolModelPreset) : ProfileEntry {
        override val key = "p/${preset.id}"
    }
}

@Composable
private fun ProfileRows(profiles: SpoolPrinterProfiles, onPreset: (PresetTarget) -> Unit) {
    val entries = profiles.kProfiles.map { ProfileEntry.K(it) } + profiles.presets.map { ProfileEntry.Preset(it) }
    Column {
        entries.forEachIndexed { index, entry ->
            when (entry) {
                is ProfileEntry.K -> ProfileRow(
                    title = kTitle(entry.profile, profiles),
                    subtitle = entry.profile.name,
                    value = stringResource(R.string.spool_printers_k_value, String.format(Locale.getDefault(), "%.3f", entry.profile.kValue)),
                    onClick = null,
                )
                is ProfileEntry.Preset -> {
                    val preset = entry.preset
                    ProfileRow(
                        title = if (preset.nozzleDiameter.isEmpty()) {
                            stringResource(R.string.spool_printers_preset_any_nozzle, preset.printerModel)
                        } else {
                            "${preset.printerModel} · " + stringResource(R.string.spool_printers_mm, preset.nozzleDiameter)
                        },
                        subtitle = null,
                        value = preset.presetName,
                        onClick = { onPreset(PresetTarget(preset.printerModel, preset.nozzleDiameter, preset.presetCode)) },
                    )
                }
            }
            if (index != entries.lastIndex) HorizontalDivider(color = NCColor.Divider)
        }
    }
}

/** "Printer · 0.4 mm", with the hotend numbered only on a printer that has K profiles for more than one. */
@Composable
private fun kTitle(profile: SpoolKProfile, profiles: SpoolPrinterProfiles): String {
    val parts = mutableListOf(profile.printerName)
    if (profiles.kProfiles.any { it.printerId == profile.printerId && it.extruder != profile.extruder }) {
        parts += stringResource(R.string.spool_printers_nozzle_n, profile.extruder + 1)
    }
    if (profile.nozzleDiameter.isNotEmpty()) parts += stringResource(R.string.spool_printers_mm, profile.nozzleDiameter)
    return parts.joinToString(" · ")
}

@Composable
private fun ProfileRow(title: String, subtitle: String?, value: String, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, color = NCColor.TextPrimary, maxLines = 2)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, fontSize = 12.sp, color = NCColor.TextTertiary, maxLines = 1)
        }
        // Preset names end in the part that tells them apart ("... @BBL H2C 0.4 nozzle"), so let them wrap.
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = NCColor.TextSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Chooses the slicer preset a spool uses on one printer model: every Bambu Cloud, imported local and
 * built-in filament preset, with the ones whose name says they're for this model first. Saving replaces
 * only this model's row; see [AppStore.setSpoolModelPreset].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpoolPresetPickerSheet(
    spoolId: String,
    appStore: AppStore,
    target: PresetTarget,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<AppStore.SpoolPresetChoices?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // Null: the size the preset's name states, else 0.4. Only used for a model with no row yet.
    var sizeChoice by remember { mutableStateOf<String?>(null) }
    val isNewRow = target.currentCode == null

    LaunchedEffect(Unit) {
        val result = appStore.spoolPresetOptions()
        if (result == null) loadFailed = true else choices = result
    }

    fun finish(error: String?) {
        isSaving = false
        if (error != null) {
            errorMessage = error
        } else {
            onSaved()
            onDismiss()
        }
    }

    fun save(option: SpoolPresetOption?) {
        isSaving = true
        scope.launch {
            val size = if (isNewRow) {
                option?.let { sizeChoice ?: SpoolPresetCatalog.nozzleSizeInPresetName(it.name) ?: "0.4" } ?: target.nozzleDiameter
            } else {
                target.nozzleDiameter
            }
            finish(appStore.setSpoolModelPreset(spoolId, target.model, size, option))
        }
    }

    fun move(size: String) {
        isSaving = true
        scope.launch { finish(appStore.moveSpoolModelPreset(spoolId, target.model, target.nozzleDiameter, size)) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (target.nozzleDiameter.isEmpty()) target.model else "${target.model} · " + stringResource(R.string.spool_printers_mm, target.nozzleDiameter),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            val loaded = choices
            when {
                loaded != null -> {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text(stringResource(R.string.spool_preset_search)) },
                        singleLine = true,
                        enabled = !isSaving,
                        keyboardOptions = KeyboardOptions.Default,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (loaded.unavailable.isNotEmpty()) {
                        val names = loaded.unavailable.map {
                            when (it) {
                                SpoolPresetOption.Source.CLOUD -> R.string.spool_preset_source_cloud
                                SpoolPresetOption.Source.LOCAL -> R.string.spool_preset_source_local_lower
                                SpoolPresetOption.Source.BUILTIN -> R.string.spool_preset_source_builtin_lower
                            }
                        }.map { stringResource(it) }.joinToString(", ")
                        Text(stringResource(R.string.spool_preset_unavailable, names), fontSize = 12.sp, color = NCColor.TextTertiary)
                    }
                    val term = search.trim()
                    val filtered = if (term.isEmpty()) loaded.options else loaded.options.filter { it.name.contains(term, ignoreCase = true) }
                    val suggested = filtered.filter { SpoolPresetCatalog.isSuggested(it.name, target.model) }
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 520.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (isNewRow) {
                            item(key = "size-header") { SectionEyebrow(stringResource(R.string.spool_preset_nozzle_size)) }
                            item(key = "size-choices") {
                                Column {
                                    SizeChoice(stringResource(R.string.spool_preset_size_from_name), sizeChoice == null) { sizeChoice = null }
                                    SpoolPresetCatalog.standardNozzleDiameters.forEach { size ->
                                        SizeChoice(stringResource(R.string.spool_printers_mm, size), sizeChoice == size) { sizeChoice = size }
                                    }
                                    Text(stringResource(R.string.spool_preset_size_footer), fontSize = 12.sp, color = NCColor.TextTertiary)
                                }
                            }
                        } else {
                            if (target.nozzleDiameter.isEmpty()) {
                                item(key = "move-header") { SectionEyebrow(stringResource(R.string.spool_preset_move_header)) }
                                items(SpoolPresetCatalog.standardNozzleDiameters, key = { "move-$it" }) { size ->
                                    PickerRow(stringResource(R.string.spool_printers_mm, size), null, false) { if (!isSaving) move(size) }
                                }
                                item(key = "move-footer") {
                                    Text(stringResource(R.string.spool_preset_move_footer), fontSize = 12.sp, color = NCColor.TextTertiary)
                                }
                            }
                            item(key = "use-own") {
                                PickerRow(stringResource(R.string.spool_preset_use_own), null, false, tint = NCColor.StatusError) {
                                    if (!isSaving) save(null)
                                }
                            }
                        }
                        if (suggested.isNotEmpty()) {
                            item(key = "suggested-header") { SectionEyebrow(stringResource(R.string.spool_preset_for_model, target.model)) }
                            items(suggested, key = { "s-${it.id}" }) { option ->
                                PickerRow(option.name, sourceLabel(option.source), option.code == target.currentCode) { if (!isSaving) save(option) }
                            }
                        }
                        item(key = "all-header") { SectionEyebrow(stringResource(R.string.spool_preset_all)) }
                        items(filtered, key = { "a-${it.id}" }) { option ->
                            PickerRow(option.name, sourceLabel(option.source), option.code == target.currentCode) { if (!isSaving) save(option) }
                        }
                        if (loaded.options.isEmpty()) {
                            item(key = "none") {
                                Text(stringResource(R.string.spool_preset_none_found), color = NCColor.TextTertiary, fontSize = 14.sp)
                            }
                        }
                    }
                }
                loadFailed -> Text(stringResource(R.string.spool_preset_load_failed), color = NCColor.TextTertiary, fontSize = 14.sp)
                else -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = NCColor.AccentLight)
                }
            }
        }
    }

    errorMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text(stringResource(R.string.spool_preset_save_failed)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { errorMessage = null }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

@Composable
private fun sourceLabel(source: SpoolPresetOption.Source): String = stringResource(
    when (source) {
        SpoolPresetOption.Source.CLOUD -> R.string.spool_preset_source_cloud
        SpoolPresetOption.Source.LOCAL -> R.string.spool_preset_source_local
        SpoolPresetOption.Source.BUILTIN -> R.string.spool_preset_source_builtin
    },
)

@Composable
private fun PickerRow(
    title: String,
    caption: String?,
    selected: Boolean,
    tint: androidx.compose.ui.graphics.Color = NCColor.TextPrimary,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, color = tint)
            if (caption != null) Text(caption, fontSize = 12.sp, color = NCColor.TextTertiary)
        }
        if (selected) Text("✓", color = NCColor.AccentLight, fontSize = 16.sp)
    }
}

@Composable
private fun SizeChoice(title: String, selected: Boolean, onClick: () -> Unit) {
    PickerRow(title, null, selected, onClick = onClick)
}
