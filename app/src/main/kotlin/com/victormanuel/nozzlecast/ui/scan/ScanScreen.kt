package com.victormanuel.nozzlecast.ui.scan

import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import com.victormanuel.nozzlecast.NozzleCastApplication
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.MeasuredWeight
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import com.victormanuel.nozzlecast.ui.components.DEFAULT_CORE_WEIGHT_GRAMS
import com.victormanuel.nozzlecast.ui.components.MeasuredWeightField
import com.victormanuel.nozzlecast.ui.components.WeightTextField
import com.victormanuel.nozzlecast.ui.components.currentWeightUnit
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.network.TagLinkOrigin
import com.victormanuel.nozzlecast.core.scan.BambuRfidParser
import com.victormanuel.nozzlecast.core.scan.BambuddyMaterials
import com.victormanuel.nozzlecast.core.scan.FilamentLabelReader
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import com.victormanuel.nozzlecast.core.scan.ScannedResult
import com.victormanuel.nozzlecast.core.scan.SpoolEffectOptions
import com.victormanuel.nozzlecast.core.scan.SpoolTagMatcher
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.scan.LabelImageAnalyzer
import com.victormanuel.nozzlecast.scan.NfcReadOutcome
import com.victormanuel.nozzlecast.scan.NfcSpoolReader
import com.victormanuel.nozzlecast.ui.components.ColorHexField
import com.victormanuel.nozzlecast.ui.components.FilamentSwatch
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.localizedSpoolEffectLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class ScanMode(@StringRes val labelRes: Int) {
    BARCODE(R.string.scan_mode_barcode),
    LABEL(R.string.scan_mode_label),
    NFC(R.string.scan_mode_nfc),
    MANUAL(R.string.scan_mode_manual),
}

private enum class ScanStep {
    CAPTURE,
    LOADING,
    EXISTING,
    REVIEW,
    DONE,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScanScreen(
    state: AppState,
    appStore: AppStore,
    onViewInventory: (spoolId: String?) -> Unit,
    onOpenSpoolCard: (spoolId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val app = remember(context) { context.applicationContext as NozzleCastApplication }
    val scope = rememberCoroutineScope()

    // Reopen on whichever add type the user picked last. Manual has no capture step, so it
    // starts straight on the (default-filled) review form.
    val initialMode = remember {
        ScanMode.entries.firstOrNull { it.name == app.scanModePreferences.lastMode } ?: ScanMode.BARCODE
    }
    var mode by remember { mutableStateOf(initialMode) }
    var step by remember {
        mutableStateOf(if (initialMode == ScanMode.MANUAL) ScanStep.REVIEW else ScanStep.CAPTURE)
    }
    var sourceLabel by remember {
        mutableStateOf(if (initialMode == ScanMode.MANUAL) "manual" else null)
    }

    // Form / review state
    var material by remember { mutableStateOf("PLA") }
    var brand by remember { mutableStateOf("") }
    var subtype by remember { mutableStateOf("") }
    var colorName by remember { mutableStateOf("") }
    var colorHex by remember { mutableStateOf("#808080") }
    var effectType by remember { mutableStateOf<String?>(null) }
    var extraColorHexes by remember { mutableStateOf<List<String>>(emptyList()) }
    // Weight fields hold text in the unit the user picked (g or oz).
    val weightUnit = currentWeightUnit()
    var weightText by remember { mutableStateOf(weightUnit.formatInput(1000.0)) }
    var measuredText by remember { mutableStateOf("") }
    var remainingText by remember { mutableStateOf("") }
    var coreWeightText by remember { mutableStateOf(weightUnit.formatInput(DEFAULT_CORE_WEIGHT_GRAMS.toDouble())) }
    val appState by appStore.state.collectAsStateWithLifecycle()
    val tracksCoreWeight = appState.inventoryBackend == InventoryBackend.BUILT_IN
    var minTempText by remember { mutableStateOf("") }
    var maxTempText by remember { mutableStateOf("") }
    var matchedCode by remember { mutableStateOf<String?>(null) }
    var alsoMatches by remember { mutableStateOf<String?>(null) }
    var tagUid by remember { mutableStateOf<String?>(null) }
    var trayUuid by remember { mutableStateOf<String?>(null) }
    var slicerFilament by remember { mutableStateOf<String?>(null) }
    var slicerFilamentName by remember { mutableStateOf<String?>(null) }
    var quantity by remember { mutableIntStateOf(1) }

    var showManualCodeDialog by remember { mutableStateOf(false) }
    var manualCodeText by remember { mutableStateOf("") }
    var showPasteLabelDialog by remember { mutableStateOf(false) }
    var pasteLabelText by remember { mutableStateOf("") }
    var noticeMessage by remember { mutableStateOf<String?>(null) }
    var nfcStatusNote by remember { mutableStateOf<String?>(null) }
    var showLinkExistingSheet by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var addedCount by remember { mutableIntStateOf(0) }
    var linkedExistingSpoolName by remember { mutableStateOf<String?>(null) }
    var existingSpool by remember { mutableStateOf<Spool?>(null) }

    fun applyScannedResult(result: ScannedResult, src: String?) {
        material = result.material.ifBlank { "PLA" }
        brand = result.brand
        subtype = result.subtype.orEmpty()
        colorName = result.colorName
        colorHex = result.colorHex
        effectType = result.effectType
        extraColorHexes = result.extraColorHexes
        weightText = weightUnit.formatInput(result.netWeightGrams.toDouble())
        measuredText = ""
        remainingText = ""
        coreWeightText = weightUnit.formatInput((result.coreWeight ?: DEFAULT_CORE_WEIGHT_GRAMS).toDouble())
        minTempText = result.nozzleTempMin?.toString().orEmpty()
        maxTempText = result.nozzleTempMax?.toString().orEmpty()
        matchedCode = result.matchedCode ?: result.barcode
        alsoMatches = result.alsoMatches
        tagUid = result.tagUid
        trayUuid = result.trayUuid
        slicerFilament = result.slicerFilament
        slicerFilamentName = result.slicerFilamentName
        sourceLabel = src
        quantity = 1
    }

    fun resetToCapture(targetMode: ScanMode = mode) {
        mode = targetMode
        sourceLabel = null
        noticeMessage = null
        nfcStatusNote = null
        linkedExistingSpoolName = null
        existingSpool = null
        addedCount = 0
        if (targetMode == ScanMode.MANUAL) {
            applyScannedResult(
                ScannedResult(
                    material = "PLA",
                    colorName = "",
                    colorHex = "#808080",
                    brand = "",
                    netWeightGrams = 1000,
                ),
                src = "manual",
            )
            step = ScanStep.REVIEW
        } else {
            step = ScanStep.CAPTURE
        }
    }

    fun runBarcodeLookup(code: String, notifyMissing: Boolean = false) {
        step = ScanStep.LOADING
        scope.launch {
            val outcome = app.filamentLookupService.lookup(code, appStore.threeDFPClient())
            applyScannedResult(outcome.result, if (outcome.found) outcome.source else null)
            step = ScanStep.REVIEW
            if (outcome.lookupError != null) {
                noticeMessage = outcome.lookupError
            } else if (!outcome.found && notifyMissing) {
                noticeMessage = context.getString(R.string.scan_barcode_not_found, code)
            }
        }
    }

    fun runLabelReading(reading: FilamentLabelReader.Reading) {
        step = ScanStep.LOADING
        scope.launch {
            val outcome = app.filamentLookupService.analyze(reading, appStore.threeDFPClient())
            applyScannedResult(outcome.result, outcome.source)
            step = ScanStep.REVIEW
            if (outcome.lookupError != null) {
                noticeMessage = outcome.lookupError
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        step = ScanStep.LOADING
        scope.launch {
            val reading = LabelImageAnalyzer.analyzeUri(context, uri)
            if (reading == null) {
                step = ScanStep.CAPTURE
                noticeMessage = context.getString(R.string.scan_photo_read_error)
            } else {
                val outcome = app.filamentLookupService.analyze(reading, appStore.threeDFPClient())
                applyScannedResult(outcome.result, outcome.source)
                step = ScanStep.REVIEW
                if (outcome.lookupError != null) noticeMessage = outcome.lookupError
            }
        }
    }

    // A tag that is already linked to a spool shows that spool instead of the add form, so a
    // second scan doesn't create a duplicate. Reads the store directly: the reader callback
    // outlives the composition that captured `state`.
    fun showNfcResult(result: ScannedResult, src: String) {
        applyScannedResult(result, src)
        val match = SpoolTagMatcher.find(
            appStore.state.value.let { it.spools + it.archivedSpools },
            result.tagUid, result.trayUuid)
        existingSpool = match
        step = if (match != null) ScanStep.EXISTING else ScanStep.REVIEW
    }

    val nfcAdapter = remember(context) { NfcAdapter.getDefaultAdapter(context) }

    // Reader mode has to stay on while a tag is being read (LOADING): turning it off restarts the
    // NFC polling loop and drops the tag mid-read. Keying on this flag rather than on `step` keeps
    // the CAPTURE -> LOADING transition from disposing the effect.
    val nfcReaderActive = mode == ScanMode.NFC && (step == ScanStep.CAPTURE || step == ScanStep.LOADING)
    DisposableEffect(activity, nfcAdapter, nfcReaderActive) {
        if (activity != null && nfcAdapter != null && nfcAdapter.isEnabled && nfcReaderActive) {
            val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or
                // The system NDEF probe authenticates with default keys, which Bambu tags reject;
                // skipping it leaves the tag connected for our own read.
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
            nfcAdapter.enableReaderMode(
                activity,
                { tag ->
                    scope.launch {
                        // A tag rediscovered while one is already being read is ignored.
                        if (step != ScanStep.CAPTURE) return@launch
                        step = ScanStep.LOADING
                        val outcome = withContext(Dispatchers.IO) { NfcSpoolReader.readTag(context, tag) }
                        when (outcome) {
                            is NfcReadOutcome.BambuTag -> {
                                nfcStatusNote = null
                                // The tag has the colour value but no name; ask the server's catalog.
                                val scanned = outcome.data.toScannedResult()
                                val catalogName = appStore.catalogColorName(
                                    colorHex = scanned.colorHex,
                                    material = outcome.data.detailedFilamentType.trim().ifEmpty { scanned.material },
                                )
                                showNfcResult(scanned.copy(colorName = catalogName ?: scanned.colorName), src = "bambu-nfc")
                            }

                            is NfcReadOutcome.GenericTag -> {
                                nfcStatusNote = outcome.note
                                showNfcResult(
                                    ScannedResult(
                                        material = "PLA",
                                        colorName = "",
                                        colorHex = "#808080",
                                        brand = "",
                                        netWeightGrams = 1000,
                                        tagUid = outcome.tagUid,
                                    ),
                                    src = "nfc-uid",
                                )
                            }

                            is NfcReadOutcome.Error -> {
                                step = ScanStep.CAPTURE
                                noticeMessage = outcome.message
                            }
                        }
                    }
                },
                flags,
                null,
            )
            onDispose {
                runCatching { nfcAdapter.disableReaderMode(activity) }
            }
        } else {
            onDispose {}
        }
    }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.systemBars.only(androidx.compose.foundation.layout.WindowInsetsSides.Top + androidx.compose.foundation.layout.WindowInsetsSides.Horizontal),
        modifier = modifier.fillMaxSize(),
        containerColor = NCColor.CanvasBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NCColor.CanvasBackground,
                    titleContentColor = NCColor.TextPrimary,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.scan_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (step == ScanStep.REVIEW || step == ScanStep.EXISTING) {
                        IconButton(onClick = { resetToCapture(if (mode == ScanMode.MANUAL) ScanMode.BARCODE else mode) }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.scan_reset_cd), tint = NCColor.TextPrimary)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (step == ScanStep.CAPTURE || step == ScanStep.REVIEW) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ScanMode.entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = mode == entry,
                            onClick = {
                                app.scanModePreferences.setLastMode(entry.name)
                                resetToCapture(entry)
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ScanMode.entries.size,
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = NCColor.Accent.copy(alpha = 0.22f),
                                activeContentColor = NCColor.AccentLight,
                                inactiveContainerColor = NCColor.CardFill,
                                inactiveContentColor = NCColor.TextSecondary,
                            ),
                        ) {
                            Text(stringResource(entry.labelRes), fontSize = 12.5.sp, maxLines = 1)
                        }
                    }
                }
            }

            when (step) {
                ScanStep.CAPTURE -> {
                    when (mode) {
                        ScanMode.BARCODE -> {
                            CameraScannerPreview(
                                scanMode = CameraScanMode.BARCODE,
                                onBarcodeDetected = { code ->
                                    if (step == ScanStep.CAPTURE) {
                                        // Our own spool label: open its card instead of a catalog lookup.
                                        val labelSpoolId = SpoolDeepLink.spoolId(code)
                                        if (labelSpoolId != null) {
                                            onOpenSpoolCard(labelSpoolId)
                                        } else {
                                            runBarcodeLookup(code, notifyMissing = true)
                                        }
                                    }
                                },
                                onLabelCaptured = {},
                                onError = { noticeMessage = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            )
                            Text(
                                text = stringResource(R.string.scan_barcode_hint),
                                fontSize = 12.sp,
                                color = NCColor.TextSecondary,
                            )
                            OutlinedButton(
                                onClick = { showManualCodeDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.scan_enter_code_manually))
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        ScanMode.LABEL -> {
                            CameraScannerPreview(
                                scanMode = CameraScanMode.LABEL_PHOTO,
                                onBarcodeDetected = {},
                                onLabelCaptured = { bitmap ->
                                    step = ScanStep.LOADING
                                    scope.launch {
                                        val reading = LabelImageAnalyzer.analyzeBitmap(bitmap)
                                        runLabelReading(reading)
                                    }
                                },
                                onError = { noticeMessage = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(stringResource(R.string.scan_pick_photo))
                                }
                                OutlinedButton(
                                    onClick = { showPasteLabelDialog = true },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.scan_paste_text))
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }

                        ScanMode.NFC -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                GlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Nfc,
                                            contentDescription = null,
                                            tint = if (nfcAdapter?.isEnabled == true) NCColor.AccentLight else NCColor.TextTertiary,
                                            modifier = Modifier.size(44.dp),
                                        )
                                        val (nfcHeadline, nfcBody) = when {
                                            nfcAdapter == null ->
                                                stringResource(R.string.scan_nfc_no_hardware_title) to stringResource(R.string.scan_nfc_no_hardware_body)

                                            !nfcAdapter.isEnabled ->
                                                stringResource(R.string.scan_nfc_off_title) to stringResource(R.string.scan_nfc_off_body)

                                            else ->
                                                stringResource(R.string.scan_nfc_ready_title) to stringResource(R.string.scan_nfc_ready_body)
                                        }
                                        Text(
                                            text = nfcHeadline,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = NCColor.TextPrimary,
                                        )
                                        Text(
                                            text = nfcBody,
                                            fontSize = 13.sp,
                                            color = NCColor.TextSecondary,
                                        )
                                        if (nfcAdapter != null && !nfcAdapter.isEnabled) {
                                            OutlinedButton(
                                                onClick = {
                                                    runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                                                },
                                            ) {
                                                Text(stringResource(R.string.scan_open_nfc_settings))
                                            }
                                        }
                                    }
                                }

                                if (state.isShowingDemoData) {
                                    Button(
                                        onClick = {
                                            applyScannedResult(
                                                BambuRfidParser.sampleDemoBambuTag().toScannedResult(),
                                                src = "bambu-nfc-demo",
                                            )
                                            step = ScanStep.REVIEW
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = NCColor.Accent,
                                            contentColor = NCColor.OnAccent,
                                        ),
                                    ) {
                                        Text(stringResource(R.string.scan_simulate_bambu_tag), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        ScanMode.MANUAL -> Unit
                    }
                }

                ScanStep.LOADING -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = NCColor.Accent)
                            Text(stringResource(R.string.scan_reading_details), color = NCColor.TextSecondary)
                            TextButton(onClick = { resetToCapture(ScanMode.BARCODE) }) {
                                Text(stringResource(R.string.action_cancel), color = NCColor.AccentLight)
                            }
                        }
                    }
                }

                ScanStep.REVIEW -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FilamentSwatch(
                                    colorHex = colorHex,
                                    extraColorHexes = extraColorHexes,
                                    isMulticolorWheel = effectType in listOf("multicolor", "rainbow", "gradient", "tri-color"),
                                    size = 38.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    val summaryTitle = listOf(brand, material, subtype, colorName)
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() }
                                        .joinToString(" · ")
                                        .ifEmpty { stringResource(R.string.scan_new_spool_fallback) }
                                    Text(
                                        text = summaryTitle,
                                        fontWeight = FontWeight.SemiBold,
                                        color = NCColor.TextPrimary,
                                    )
                                    val metaParts = buildList {
                                        sourceLabel?.let { add(it.uppercase()) }
                                        matchedCode?.let { add(it) }
                                        tagUid?.let { add(stringResource(R.string.scan_tag_prefix, it)) }
                                    }
                                    if (metaParts.isNotEmpty()) {
                                        Text(
                                            text = metaParts.joinToString(" · "),
                                            fontSize = 11.5.sp,
                                            color = NCColor.AccentLight,
                                        )
                                    }
                                    alsoMatches?.let { alt ->
                                        Text(
                                            text = stringResource(R.string.scan_also_matches, alt),
                                            fontSize = 11.5.sp,
                                            color = NCColor.TextTertiary,
                                        )
                                    }
                                    nfcStatusNote?.let { note ->
                                        Text(
                                            text = note,
                                            fontSize = 11.5.sp,
                                            color = NCColor.StatusWarning,
                                        )
                                    }
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BambuddyMaterials.common.take(8).forEach { mat ->
                                FilterChip(
                                    selected = material.equals(mat, ignoreCase = true),
                                    onClick = { material = mat },
                                    label = { Text(mat, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                                        selectedLabelColor = NCColor.AccentLight,
                                    ),
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = material,
                                onValueChange = { material = it },
                                label = { Text(stringResource(R.string.edit_spool_material_label)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = subtype,
                                onValueChange = { subtype = it },
                                label = { Text(stringResource(R.string.scan_subtype_label)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        OutlinedTextField(
                            value = brand,
                            onValueChange = { brand = it },
                            label = { Text(stringResource(R.string.edit_spool_brand_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = colorName,
                                onValueChange = { colorName = it },
                                label = { Text(stringResource(R.string.edit_spool_color_name_label)) },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f),
                            )
                            ColorHexField(
                                value = colorHex,
                                onValueChange = { colorHex = it },
                                label = stringResource(R.string.scan_color_hex_label),
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Text(
                            text = stringResource(R.string.scan_finish_effect),
                            fontSize = 12.sp,
                            color = NCColor.TextTertiary,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SpoolEffectOptions.all.forEach { (value, _) ->
                                val selected = (effectType.orEmpty()) == value
                                FilterChip(
                                    selected = selected,
                                    onClick = { effectType = value.takeIf { it.isNotEmpty() } },
                                    label = { Text(localizedSpoolEffectLabel(value), fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NCColor.Accent.copy(alpha = 0.24f),
                                        selectedLabelColor = NCColor.AccentLight,
                                    ),
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WeightTextField(
                                text = weightText,
                                onTextChange = { weightText = it },
                                label = stringResource(R.string.scan_weight_label),
                                modifier = Modifier.weight(1.2f),
                            )
                            OutlinedTextField(
                                value = minTempText,
                                onValueChange = { minTempText = it },
                                label = { Text(stringResource(R.string.edit_spool_min_temp_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.75f),
                            )
                            OutlinedTextField(
                                value = maxTempText,
                                onValueChange = { maxTempText = it },
                                label = { Text(stringResource(R.string.edit_spool_max_temp_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(0.75f),
                            )
                        }

                        val netGrams = weightUnit.parseToGrams(weightText)?.roundToInt()?.coerceAtLeast(1) ?: 1000
                        val coreGrams = weightUnit.parseToGrams(coreWeightText)?.roundToInt() ?: DEFAULT_CORE_WEIGHT_GRAMS
                        val remainingGrams = weightUnit.parseToGrams(remainingText)
                        if (tracksCoreWeight) {
                            MeasuredWeightField(
                                remainingText = remainingText,
                                onRemainingTextChange = { remainingText = it },
                                measuredText = measuredText,
                                onMeasuredTextChange = { measuredText = it },
                                coreWeightGrams = coreGrams,
                                labelWeightGrams = netGrams,
                                coreWeightText = coreWeightText,
                                onCoreWeightTextChange = { coreWeightText = it },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.scan_quantity_label), color = NCColor.TextSecondary, fontSize = 14.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { if (quantity > 1) quantity -= 1 },
                                    enabled = quantity > 1,
                                ) {
                                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.scan_decrease_qty_cd))
                                }
                                Text(
                                    text = quantity.toString(),
                                    fontWeight = FontWeight.Bold,
                                    color = NCColor.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                                IconButton(
                                    onClick = { if (quantity < 10) quantity += 1 },
                                    enabled = quantity < 10,
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.scan_increase_qty_cd))
                                }
                            }
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    isSaving = true
                                    val scanned = ScannedResult(
                                        material = BambuddyMaterials.canonical(material.ifBlank { "PLA" }),
                                        colorName = colorName.trim().ifBlank { material.trim().ifBlank { "PLA" } },
                                        colorHex = colorHex.trim().ifBlank { "#808080" },
                                        brand = brand.trim(),
                                        netWeightGrams = netGrams,
                                        subtype = subtype.trim().takeIf { it.isNotEmpty() },
                                        effectType = effectType,
                                        extraColorHexes = extraColorHexes,
                                        nozzleTempMin = minTempText.toIntOrNull(),
                                        nozzleTempMax = maxTempText.toIntOrNull(),
                                        tagUid = tagUid,
                                        trayUuid = trayUuid,
                                        slicerFilament = slicerFilament,
                                        slicerFilamentName = slicerFilamentName,
                                    )
                                    var createdCount = 0
                                    var lastCreated: Spool? = null
                                    repeat(quantity) {
                                        val created = appStore.createSpool(
                                            material = scanned.material,
                                            colorName = scanned.colorName,
                                            colorHex = scanned.colorHex,
                                            brand = scanned.brand,
                                            netWeightGrams = scanned.netWeightGrams,
                                            extras = if (tracksCoreWeight) {
                                                scanned.createExtras.copy(
                                                    coreWeight = coreGrams,
                                                    weightUsed = remainingGrams?.let {
                                                        MeasuredWeight.usedFromRemaining(it, netGrams)
                                                    },
                                                )
                                            } else {
                                                scanned.createExtras
                                            },
                                        )
                                        if (created != null) {
                                            createdCount += 1
                                            lastCreated = created
                                        }
                                    }
                                    val uid = tagUid
                                    if (uid != null && lastCreated != null && quantity == 1) {
                                        appStore.linkTag(
                                            spoolId = lastCreated!!.id,
                                            tagUid = uid,
                                            trayUuid = trayUuid,
                                            origin = TagLinkOrigin.NEW_SPOOL,
                                        )
                                    }
                                    isSaving = false
                                    if (createdCount > 0) {
                                        addedCount = createdCount
                                        step = ScanStep.DONE
                                    }
                                }
                            },
                            enabled = material.isNotBlank() && !isSaving &&
                                (!tracksCoreWeight || remainingText.isBlank() || remainingGrams != null),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NCColor.Accent,
                                contentColor = NCColor.OnAccent,
                            ),
                        ) {
                            Text(
                                text = if (isSaving) {
                                    stringResource(R.string.scan_adding)
                                } else {
                                    pluralStringResource(R.plurals.scan_add_spools, quantity, quantity)
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        if (tagUid != null) {
                            OutlinedButton(
                                onClick = { showLinkExistingSheet = true },
                                enabled = !isSaving,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.scan_link_existing_spool))
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                ScanStep.EXISTING -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.scan_existing_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = NCColor.TextPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.scan_existing_subtitle, tagUid.orEmpty()),
                                    color = NCColor.TextSecondary,
                                    fontSize = 13.5.sp,
                                )
                                existingSpool?.let { spool ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        FilamentSwatch(
                                            colorHex = spool.colorHex,
                                            colorAlpha = spool.colorAlpha,
                                            extraColorHexes = spool.extraColorHexes,
                                            size = 38.dp,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${spool.brand} · ${spool.materialWithSubtype}",
                                                fontWeight = FontWeight.SemiBold,
                                                color = NCColor.TextPrimary,
                                            )
                                            val detailParts = buildList {
                                                add(spool.colorName)
                                                add("${spool.remainingPercent}%")
                                                if (spool.isArchived) add(stringResource(R.string.spool_location_archived))
                                            }
                                            Text(
                                                text = detailParts.joinToString(" · "),
                                                fontSize = 12.sp,
                                                color = NCColor.TextSecondary,
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = {
                                        // Capture before the reset clears the match.
                                        val matchedSpoolId = existingSpool?.id
                                        resetToCapture(ScanMode.BARCODE)
                                        onViewInventory(matchedSpoolId)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NCColor.Accent,
                                        contentColor = NCColor.OnAccent,
                                    ),
                                ) {
                                    Text(stringResource(R.string.scan_view_inventory), fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { resetToCapture(ScanMode.NFC) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.scan_scan_another))
                                }
                                TextButton(onClick = { step = ScanStep.REVIEW }) {
                                    Text(stringResource(R.string.scan_existing_add_new), color = NCColor.AccentLight)
                                }
                            }
                        }
                    }
                }

                ScanStep.DONE -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = NCColor.StatusPrinting,
                                    modifier = Modifier.size(48.dp),
                                )
                                val doneTitle = if (linkedExistingSpoolName != null) {
                                    stringResource(R.string.scan_done_linked)
                                } else {
                                    pluralStringResource(R.plurals.scan_done_added, addedCount, addedCount)
                                }
                                Text(
                                    text = doneTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = NCColor.TextPrimary,
                                )
                                val subtitle = linkedExistingSpoolName?.let {
                                    stringResource(R.string.scan_done_linked_subtitle, tagUid.orEmpty(), it)
                                } ?: listOf(brand, material, colorName.ifBlank { null })
                                    .filterNotNull()
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                if (subtitle.isNotEmpty()) {
                                    Text(text = subtitle, color = NCColor.TextSecondary, fontSize = 13.5.sp)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = {
                                        resetToCapture(ScanMode.BARCODE)
                                        onViewInventory(null)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NCColor.Accent,
                                        contentColor = NCColor.OnAccent,
                                    ),
                                ) {
                                    Text(stringResource(R.string.scan_view_inventory), fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { resetToCapture(if (mode == ScanMode.MANUAL) ScanMode.BARCODE else mode) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.scan_scan_another))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualCodeDialog) {
        AlertDialog(
            onDismissRequest = {
                showManualCodeDialog = false
                manualCodeText = ""
            },
            title = { Text(stringResource(R.string.scan_enter_code_manually)) },
            text = {
                OutlinedTextField(
                    value = manualCodeText,
                    onValueChange = { manualCodeText = it },
                    label = { Text(stringResource(R.string.scan_barcode_or_sku)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val code = manualCodeText.trim()
                        showManualCodeDialog = false
                        manualCodeText = ""
                        if (code.isNotEmpty()) runBarcodeLookup(code, notifyMissing = true)
                    },
                ) {
                    Text(stringResource(R.string.scan_look_up), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showManualCodeDialog = false
                        manualCodeText = ""
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    if (showPasteLabelDialog) {
        AlertDialog(
            onDismissRequest = {
                showPasteLabelDialog = false
                pasteLabelText = ""
            },
            title = { Text(stringResource(R.string.scan_parse_label_title)) },
            text = {
                OutlinedTextField(
                    value = pasteLabelText,
                    onValueChange = { pasteLabelText = it },
                    label = { Text(stringResource(R.string.scan_parse_label_hint)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = pasteLabelText.trim()
                        showPasteLabelDialog = false
                        pasteLabelText = ""
                        if (text.isNotEmpty()) runLabelReading(FilamentLabelReader.Reading(text = text))
                    },
                ) {
                    Text(stringResource(R.string.scan_analyze), color = NCColor.AccentLight)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPasteLabelDialog = false
                        pasteLabelText = ""
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    noticeMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { noticeMessage = null },
            title = { Text(stringResource(R.string.scan_notice_title)) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { noticeMessage = null }) {
                    Text(stringResource(R.string.action_ok), color = NCColor.AccentLight)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }

    if (showLinkExistingSheet && tagUid != null) {
        LinkTagToExistingSheet(
            spools = state.spools,
            tagUid = tagUid!!,
            onSelectSpool = { spool ->
                val uid = tagUid!!
                showLinkExistingSheet = false
                scope.launch {
                    isSaving = true
                    val ok = appStore.linkTag(
                        spoolId = spool.id,
                        tagUid = uid,
                        trayUuid = trayUuid,
                        origin = TagLinkOrigin.EXISTING_SPOOL,
                    )
                    isSaving = false
                    if (ok) {
                        linkedExistingSpoolName = "${spool.brand} ${spool.material} · ${spool.colorName}"
                        step = ScanStep.DONE
                    }
                }
            },
            onDismiss = { showLinkExistingSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkTagToExistingSheet(
    spools: List<Spool>,
    tagUid: String,
    onSelectSpool: (Spool) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.scan_link_tag_title, tagUid),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.scan_link_tag_subtitle),
                fontSize = 13.sp,
                color = NCColor.TextSecondary,
            )
            spools.take(30).forEach { spool ->
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSelectSpool(spool) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilamentSwatch(
                            colorHex = spool.colorHex,
                            colorAlpha = spool.colorAlpha,
                            extraColorHexes = spool.extraColorHexes,
                            size = 24.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${spool.brand} · ${spool.materialWithSubtype}",
                                fontWeight = FontWeight.SemiBold,
                                color = NCColor.TextPrimary,
                            )
                            Text(
                                text = "${spool.colorName} · ${spool.remainingPercent}%",
                                fontSize = 12.sp,
                                color = NCColor.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
