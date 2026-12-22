package com.victormanuel.nozzlecast.ui.inventory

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
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.niimbot.LabelSize
import com.victormanuel.nozzlecast.core.niimbot.NiimbotImageEncoder
import com.victormanuel.nozzlecast.core.niimbot.NiimbotPrintOptions
import com.victormanuel.nozzlecast.core.niimbot.NiimbotPrintPage
import com.victormanuel.nozzlecast.core.niimbot.NiimbotSession
import com.victormanuel.nozzlecast.core.niimbot.SpoolLabelOptions
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import com.victormanuel.nozzlecast.label.DiscoveredNiimbot
import com.victormanuel.nozzlecast.label.NiimbotBleClient
import com.victormanuel.nozzlecast.label.SpoolLabelRenderer
import com.victormanuel.nozzlecast.storage.LabelPrinterPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Prints a spool label on a NIIMBOT D110/D110_M over Bluetooth LE. Untested on hardware from the cloud build. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelPrinterSheet(spool: Spool, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { LabelPrinterPreferences(context) }
    val renderer = remember { SpoolLabelRenderer(context) }

    var sizeIndex by remember { mutableIntStateOf(prefs.sizeIndex.coerceIn(0, LabelSize.ALL_D110.lastIndex)) }
    var includeQr by remember { mutableStateOf(prefs.includeQr) }
    var showSpoolId by remember { mutableStateOf(prefs.showSpoolId) }
    var density by remember { mutableFloatStateOf(prefs.density.toFloat()) }
    var address by remember { mutableStateOf(prefs.printerAddress) }
    var printerName by remember { mutableStateOf(prefs.printerName) }
    var found by remember { mutableStateOf<List<DiscoveredNiimbot>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    val size = LabelSize.ALL_D110[sizeIndex]
    val options = SpoolLabelOptions(
        includeQr = includeQr,
        qrPayload = if (includeQr) SpoolDeepLink.url(spool.id) else null,
        showSpoolId = showSpoolId,
        brandHeader = !includeQr,
    )
    val content = SpoolLabelRenderer.contentFor(spool)
    val bitmap = remember(spool, sizeIndex, includeQr, showSpoolId) { renderer.render(content, size, options) }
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
                found = NiimbotBleClient(context).scan()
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
        val target = address ?: return
        prefs.sizeIndex = sizeIndex; prefs.includeQr = includeQr; prefs.showSpoolId = showSpoolId; prefs.density = density.toInt()
        isPrinting = true; failed = false; status = null
        scope.launch {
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

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) startScan() else { failed = true; status = permissionDenied }
    }

    ModalBottomSheet(onDismissRequest = { if (!isPrinting) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.label_printer_title), fontSize = 17.sp, fontWeight = FontWeight.Bold)

            Image(bitmap = preview, contentDescription = null, filterQuality = FilterQuality.None, modifier = Modifier.align(Alignment.CenterHorizontally))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabelSize.ALL_D110.forEachIndexed { i, s ->
                    FilterChip(selected = i == sizeIndex, onClick = { sizeIndex = i }, label = { Text("${s.widthMm}×${s.lengthMm}") })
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
                Text(stringResource(R.string.label_printer_density, density.toInt()))
                Slider(value = density, onValueChange = { density = it }, valueRange = 1f..5f, steps = 3)
            }

            Text(stringResource(R.string.label_printer_printer), fontWeight = FontWeight.SemiBold)
            Text(
                printerName ?: address ?: stringResource(R.string.label_printer_not_chosen),
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            found.forEach { d ->
                TextButton(onClick = {
                    address = d.address; printerName = d.name
                    prefs.printerAddress = d.address; prefs.printerName = d.name
                    found = emptyList()
                }) { Text("${d.name}  (${d.address})") }
            }
            OutlinedButton(
                enabled = !isScanning && !isPrinting,
                onClick = {
                    if (hasBluetooth()) startScan()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                },
            ) { Text(stringResource(R.string.label_printer_find)) }

            status?.let {
                Text(it, color = if (failed) androidx.compose.material3.MaterialTheme.colorScheme.error else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = address != null && !isPrinting && !isScanning,
                onClick = {
                    if (hasBluetooth()) print()
                    else permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                },
            ) { Text(stringResource(if (isPrinting) R.string.label_printer_printing else R.string.label_printer_print)) }
            Text(stringResource(R.string.label_printer_footer), fontSize = 12.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
