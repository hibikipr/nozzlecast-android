package com.victormanuel.nozzlecast.ui.inventory

import com.victormanuel.nozzlecast.core.network.ServerLabelPrinterStatus
import com.victormanuel.nozzlecast.core.store.AppStore
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolE11
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolPrintOptions
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolSession
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.niimbot.LabelSize
import com.victormanuel.nozzlecast.core.niimbot.NiimbotImageEncoder
import com.victormanuel.nozzlecast.core.niimbot.NiimbotPrintOptions
import com.victormanuel.nozzlecast.core.niimbot.NiimbotPrintPage
import com.victormanuel.nozzlecast.core.niimbot.NiimbotSession
import com.victormanuel.nozzlecast.core.niimbot.SpoolLabelOptions
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import com.victormanuel.nozzlecast.label.KatasymbolBleClient
import com.victormanuel.nozzlecast.label.NiimbotBleClient
import com.victormanuel.nozzlecast.label.SpoolLabelRenderer
import com.victormanuel.nozzlecast.storage.LabelPrinterPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Prints a spool label on a NIIMBOT D110/D110_M or a KATASYMBOL E11 over Bluetooth LE. Untested on hardware from the cloud build. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelPrinterSheet(spool: Spool, appStore: AppStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { LabelPrinterPreferences(context) }
    val renderer = remember { SpoolLabelRenderer(context) }

    var isKatasymbol by remember { mutableStateOf(prefs.kind == "katasymbol") }
    var isServer by remember { mutableStateOf(prefs.kind == "server") }
    val appState by appStore.state.collectAsState()
    val serverStatus = appState.serverLabelPrinter
    var serverLength by remember { mutableDoubleStateOf(prefs.serverLengthMm) }
    LaunchedEffect(Unit) { appStore.refreshServerLabelPrinter() }
    var sizeIndex by remember { mutableIntStateOf(prefs.sizeIndex.coerceIn(0, LabelSize.ALL_D110.lastIndex)) }
    var kataSizeIndex by remember { mutableIntStateOf(prefs.katasymbolSizeIndex.coerceIn(0, LabelSize.ALL_D110.lastIndex)) }
    var kataDensity by remember { mutableFloatStateOf(prefs.katasymbolDensity.toFloat()) }
    var kataAddress by remember { mutableStateOf(prefs.katasymbolAddress) }
    var kataName by remember { mutableStateOf(prefs.katasymbolName) }
    var includeQr by remember { mutableStateOf(prefs.includeQr) }
    var showSpoolId by remember { mutableStateOf(prefs.showSpoolId) }
    var density by remember { mutableFloatStateOf(prefs.density.toFloat()) }
    var address by remember { mutableStateOf(prefs.printerAddress) }
    var printerName by remember { mutableStateOf(prefs.printerName) }
    var found by remember { mutableStateOf<List<Triple<String, String, Int>>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    val size = LabelSize.ALL_D110[if (isKatasymbol) kataSizeIndex else sizeIndex]
    val options = SpoolLabelOptions(
        includeQr = includeQr,
        qrPayload = if (includeQr) SpoolDeepLink.url(spool.id) else null,
        showSpoolId = showSpoolId,
        brandHeader = !includeQr,
    )
    val content = SpoolLabelRenderer.contentFor(spool)
    val bitmap = remember(spool, sizeIndex, kataSizeIndex, isKatasymbol, includeQr, showSpoolId) {
        if (isKatasymbol) {
            // The E11 feeds the first and last 2 mm blank and prints 11 mm of the tape, so the design is
            // laid out on 11 mm x (length - 4 mm) and padded with the blank ends.
            val (w, l) = KatasymbolE11.designSize(size.lengthMm)
            KatasymbolE11.paddedForBlankEnds(renderer.render(content, LabelSize(w, l), options))
        } else {
            renderer.render(content, size, options)
        }
    }
    val preview = remember(bitmap) { SpoolLabelRenderer.previewBitmap(bitmap, 4).asImageBitmap() }

    fun hasBluetooth() = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    val permissionDenied = stringResource(R.string.label_printer_permission_denied)
    val scanning = stringResource(R.string.label_printer_scanning)
    val noneFound = stringResource(R.string.label_printer_none_found)
    val sent = stringResource(R.string.label_printer_sent)

    fun startScan() {
        isScanning = true; failed = false; status = scanning
        scope.launch {
            try {
                found = if (isKatasymbol) {
                    KatasymbolBleClient(context).scan().map { Triple(it.address, it.name, it.rssi) }
                } else {
                    NiimbotBleClient(context).scan().map { Triple(it.address, it.name, it.rssi) }
                }
                status = if (found.isEmpty()) noneFound else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true; status = e.message
            } finally {
                isScanning = false
            }
        }
    }

    fun print() {
        val target = (if (isKatasymbol) kataAddress else address) ?: return
        prefs.kind = if (isKatasymbol) "katasymbol" else "niimbot"
        prefs.sizeIndex = sizeIndex; prefs.katasymbolSizeIndex = kataSizeIndex
        prefs.includeQr = includeQr; prefs.showSpoolId = showSpoolId
        prefs.density = density.toInt(); prefs.katasymbolDensity = kataDensity.toInt()
        isPrinting = true; failed = false; status = null
        scope.launch {
            if (isKatasymbol) {
                val client = KatasymbolBleClient(context)
                try {
                    client.connect(target)
                    val session = KatasymbolSession(client)
                    session.print(bitmap, KatasymbolPrintOptions(density = kataDensity.toInt(), lengthMm = size.lengthMm))
                    status = sent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true; status = e.message ?: e.toString()
                } finally {
                    client.disconnect()
                    isPrinting = false
                }
            } else {
                val client = NiimbotBleClient(context)
                try {
                    client.connect(target)
                    val session = NiimbotSession(client)
                    session.connect()
                    val page = NiimbotPrintPage(NiimbotImageEncoder.encode(bitmap))
                    session.print(listOf(page), NiimbotPrintOptions(density = density.toInt()))
                    status = sent
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true; status = e.message ?: e.toString()
                } finally {
                    client.disconnect()
                    isPrinting = false
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) startScan() else { failed = true; status = permissionDenied }
    }

    ModalBottomSheet(onDismissRequest = { if (!isPrinting) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.label_printer_title), fontSize = 17.sp, fontWeight = FontWeight.Bold)

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = !isKatasymbol && !isServer, onClick = { isKatasymbol = false; isServer = false; found = emptyList(); status = null }, label = { Text("NIIMBOT D110") })
                FilterChip(selected = isKatasymbol && !isServer, onClick = { isKatasymbol = true; isServer = false; found = emptyList(); status = null }, label = { Text("KATASYMBOL E11") })
                FilterChip(selected = isServer, onClick = { isServer = true; found = emptyList(); status = null }, label = { Text(stringResource(R.string.label_printer_server_chip)) })
            }

            if (isServer) {
                ServerLabelSection(
                    status = serverStatus,
                    length = serverLength,
                    onLength = { serverLength = it; prefs.serverLengthMm = it },
                    isBusy = isPrinting,
                    message = status,
                    failed = failed,
                    onRefresh = { scope.launch { appStore.refreshServerLabelPrinter() } },
                    onPrint = {
                        prefs.kind = "server"
                        isPrinting = true; failed = false; status = null
                        scope.launch {
                            try {
                                appStore.printServerLabel(spool, serverStatus.tape, serverStatus.effectiveLengthMm(serverLength)) { }
                                status = sent
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failed = true; status = e.message ?: e.toString()
                            } finally {
                                isPrinting = false
                            }
                        }
                    },
                    onTest = {
                        isPrinting = true; failed = false; status = null
                        scope.launch {
                            try {
                                appStore.testServerLabelPrinter()
                                status = sent
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failed = true; status = e.message ?: e.toString()
                            } finally {
                                isPrinting = false
                            }
                        }
                    },
                )
            } else {

            Image(bitmap = preview, contentDescription = null, filterQuality = FilterQuality.None, modifier = Modifier.align(Alignment.CenterHorizontally))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LabelSize.ALL_D110.forEachIndexed { i, s ->
                    FilterChip(selected = i == (if (isKatasymbol) kataSizeIndex else sizeIndex), onClick = { if (isKatasymbol) kataSizeIndex = i else sizeIndex = i }, label = { Text("${s.widthMm}×${s.lengthMm}") })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_printer_qr))
                Switch(checked = includeQr, onCheckedChange = { includeQr = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_printer_spool_id))
                Switch(checked = showSpoolId, onCheckedChange = { showSpoolId = it })
            }
            Column {
                if (isKatasymbol) {
                    Text(stringResource(R.string.label_printer_density, kataDensity.toInt()))
                    Slider(value = kataDensity, onValueChange = { kataDensity = it }, valueRange = 1f..7f, steps = 5)
                } else {
                    Text(stringResource(R.string.label_printer_density, density.toInt()))
                    Slider(value = density, onValueChange = { density = it }, valueRange = 1f..5f, steps = 3)
                }
            }

            Text(stringResource(R.string.label_printer_printer), fontWeight = FontWeight.SemiBold)
            Text(
                (if (isKatasymbol) kataName ?: kataAddress else printerName ?: address) ?: stringResource(R.string.label_printer_not_chosen),
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            found.forEach { (addr, name, _) ->
                TextButton(onClick = {
                    if (isKatasymbol) {
                        kataAddress = addr; kataName = name
                        prefs.katasymbolAddress = addr; prefs.katasymbolName = name
                    } else {
                        address = addr; printerName = name
                        prefs.printerAddress = addr; prefs.printerName = name
                    }
                    found = emptyList()
                }) { Text("$name  ($addr)") }
            }
            OutlinedButton(
                enabled = !isScanning && !isPrinting,
                onClick = {
                    if (hasBluetooth()) startScan()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                },
            ) { Text(stringResource(if (isKatasymbol) R.string.label_printer_find_katasymbol else R.string.label_printer_find)) }

            status?.let {
                Text(it, color = if (failed) androidx.compose.material3.MaterialTheme.colorScheme.error else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = (if (isKatasymbol) kataAddress else address) != null && !isPrinting && !isScanning,
                onClick = {
                    if (hasBluetooth()) print()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                },
            ) { Text(stringResource(if (isPrinting) R.string.label_printer_printing else R.string.label_printer_print)) }
            Text(stringResource(if (isKatasymbol) R.string.label_printer_footer_katasymbol else R.string.label_printer_footer), fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The server's Brother QL: the server renders and prints, so there is no Bluetooth, preview or density here. */
@Composable
private fun ServerLabelSection(
    status: ServerLabelPrinterStatus,
    length: Double,
    onLength: (Double) -> Unit,
    isBusy: Boolean,
    message: String?,
    failed: Boolean,
    onRefresh: () -> Unit,
    onPrint: () -> Unit,
    onTest: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.label_server_status))
            Text(
                stringResource(if (status.configured) R.string.label_server_configured else R.string.label_server_not_configured),
                color = if (status.configured) androidx.compose.ui.graphics.Color(0xFF34C759) else androidx.compose.ui.graphics.Color(0xFFF59E0B),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.label_server_tape))
            Text("${status.tape} mm", color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (status.isDieCutTape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.label_server_length))
                Text(
                    stringResource(R.string.label_server_die_cut, status.effectiveLengthMm(length).toInt()),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(stringResource(R.string.label_server_length))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ServerLabelPrinterStatus.LENGTH_OPTIONS_MM.forEach { option ->
                    FilterChip(selected = option == length, onClick = { onLength(option) }, label = { Text("${option.toInt()} mm", maxLines = 1, softWrap = false) })
                }
            }
        }
        OutlinedButton(onClick = onRefresh, enabled = !isBusy) { Text(stringResource(R.string.label_server_refresh)) }
        message?.let {
            Text(it, color = if (failed) androidx.compose.material3.MaterialTheme.colorScheme.error else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(modifier = Modifier.fillMaxWidth(), enabled = status.configured && !isBusy, onClick = onPrint) {
            Text(stringResource(if (isBusy) R.string.label_printer_printing else R.string.label_printer_print))
        }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = status.configured && !isBusy, onClick = onTest) {
            Text(stringResource(R.string.label_server_test))
        }
        Text(stringResource(R.string.label_server_footer), fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
