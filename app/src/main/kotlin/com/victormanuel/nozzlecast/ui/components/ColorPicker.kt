package com.victormanuel.nozzlecast.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.parseHexColor
import java.util.Locale
import java.util.concurrent.Executors

private val PRESET_HEXES = listOf(
    "#FFFFFF", "#C0C0C0", "#808080", "#000000", "#8B5A2B", "#F5DEB3",
    "#E53935", "#FB8C00", "#FDD835", "#43A047", "#1E88E5", "#8E24AA",
)

private val HUE_STOPS = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { hsvColor(it, 1f, 1f) }

private fun hsvColor(hue: Float, saturation: Float, value: Float): Color =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))

private fun Color.toHex(): String =
    String.format(Locale.ROOT, "#%06X", toArgb() and 0xFFFFFF)

/**
 * Hex colour text field with a dot showing the colour; tapping the dot opens [ColorPickerDialog].
 * Typing a hex value still works, and the dot follows it.
 */
@Composable
fun ColorHexField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    val pickLabel = stringResource(R.string.color_picker_title)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(parseHexColor(value))
                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                    .clickable(onClickLabel = pickLabel, role = Role.Button) { showPicker = true },
            )
        },
        modifier = modifier,
    )
    if (showPicker) {
        ColorPickerDialog(
            initialHex = value,
            onPick = {
                onValueChange(it)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
fun ColorPickerDialog(
    initialHex: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialHsv = remember(initialHex) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(parseHexColor(initialHex).toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember { mutableFloatStateOf(initialHsv[2]) }
    val picked = hsvColor(hue, saturation, brightness)

    // Camera mode samples the colour under the circle live; capturing holds it for fine-tuning.
    val context = LocalContext.current
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var cameraMode by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cameraMode = true
    }

    fun select(color: Color) {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.color_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (cameraMode) {
                    CameraColorSampler(
                        onColor = { select(it) },
                        onCapture = { cameraMode = false },
                        onError = { cameraMode = false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.4f),
                    )
                    Text(text = stringResource(R.string.color_picker_camera_hint), fontSize = 13.sp)
                } else {
                    // Saturation left to right, brightness bottom to top, for the hue chosen below.
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.4f)
                            .clip(RoundedCornerShape(10.dp))
                            .dragPosition { position, size ->
                                saturation = (position.x / size.width).coerceIn(0f, 1f)
                                brightness = 1f - (position.y / size.height).coerceIn(0f, 1f)
                            },
                    ) {
                        drawRect(Brush.horizontalGradient(listOf(Color.White, hsvColor(hue, 1f, 1f))))
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        val thumb = Offset(saturation * size.width, (1f - brightness) * size.height)
                        drawCircle(Color.Black, radius = 9.dp.toPx(), center = thumb, style = Stroke(1.dp.toPx()))
                        drawCircle(Color.White, radius = 8.dp.toPx(), center = thumb, style = Stroke(2.dp.toPx()))
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .dragPosition { position, size ->
                                hue = (position.x / size.width).coerceIn(0f, 1f) * 360f
                            },
                    ) {
                        drawRect(Brush.horizontalGradient(HUE_STOPS))
                        val thumb = Offset(hue / 360f * size.width, size.height / 2f)
                        drawCircle(Color.Black, radius = 10.dp.toPx(), center = thumb, style = Stroke(1.dp.toPx()))
                        drawCircle(Color.White, radius = 9.dp.toPx(), center = thumb, style = Stroke(2.dp.toPx()))
                    }
                    PRESET_HEXES.chunked(6).forEach { rowHexes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            rowHexes.forEach { hex ->
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(parseHexColor(hex))
                                        .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                                        .clickable(onClickLabel = hex, role = Role.Button) { select(parseHexColor(hex)) },
                                )
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(picked)
                            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                    )
                    Text(
                        text = picked.toHex(),
                        fontFamily = FontFamily.Monospace,
                        color = NCColor.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasCamera) {
                        IconButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                when {
                                    cameraMode -> cameraMode = false
                                    granted -> cameraMode = true
                                    else -> cameraPermission.launch(Manifest.permission.CAMERA)
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (cameraMode) Icons.Filled.Palette else Icons.Filled.CameraAlt,
                                contentDescription = stringResource(
                                    if (cameraMode) R.string.color_picker_title else R.string.color_picker_camera,
                                ),
                                tint = NCColor.AccentLight,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(picked.toHex()) }) {
                Text(stringResource(R.string.action_ok), color = NCColor.AccentLight)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        containerColor = NCColor.SheetBackground,
        titleContentColor = NCColor.TextPrimary,
        textContentColor = NCColor.TextSecondary,
    )
}

/** Reports the pointer position on press and while dragging. */
private fun Modifier.dragPosition(onPosition: (Offset, IntSize) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            onPosition(down.position, size)
            drag(down.id) { change ->
                change.consume()
                onPosition(change.position, size)
            }
        }
    }

/**
 * Live back-camera preview that reports the average colour under the centre circle. Tapping the
 * preview captures: the caller keeps the last reported colour. Lighting and white balance shift
 * what the camera sees, so the result is a starting point to fine-tune, not a measurement.
 */
@Composable
private fun CameraColorSampler(
    onColor: (Color) -> Unit,
    onCapture: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnColor by rememberUpdatedState(onColor)
    val latestOnError by rememberUpdatedState(onError)
    // TextureView-backed so the preview clips to rounded corners and layers correctly in a dialog.
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        // Written only on the main thread; checked before every deferred bind or color delivery.
        var disposed = false
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        // Smoothed across frames so sensor noise doesn't make the swatch flicker.
        var smoothed: FloatArray? = null
        analysis.setAnalyzer(executor) { image ->
            val rgb = image.use(::centerRgb)
            if (rgb != null) {
                val next = smoothed?.let { prev -> FloatArray(3) { prev[it] * 0.7f + rgb[it] * 0.3f } } ?: rgb
                smoothed = next
                val color = Color(next[0] / 255f, next[1] / 255f, next[2] / 255f)
                // Compose state must change on the main thread, and a frame still in flight after
                // capture or dismiss must not overwrite the chosen color.
                mainExecutor.execute { if (!disposed) latestOnColor(color) }
            }
        }
        providerFuture.addListener(
            {
                if (!disposed) runCatching {
                    providerFuture.get().bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                }.onFailure { latestOnError() }
            },
            mainExecutor,
        )
        onDispose {
            disposed = true
            runCatching { if (providerFuture.isDone) providerFuture.get().unbind(preview, analysis) }
            executor.shutdown()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NCColor.Well)
            .clickable(onClickLabel = stringResource(R.string.action_ok), role = Role.Button, onClick = onCapture),
    ) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(Color.Black, radius = 17.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, radius = 16.dp.toPx(), style = Stroke(2.dp.toPx()))
        }
    }
}

/** Average red, green, blue (0-255) of a small patch at the centre of an RGBA_8888 frame. */
private fun centerRgb(image: ImageProxy): FloatArray? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val patch = (minOf(image.width, image.height) / 12).coerceAtLeast(4)
    val left = (image.width - patch) / 2
    val top = (image.height - patch) / 2
    var red = 0L
    var green = 0L
    var blue = 0L
    var count = 0
    for (y in top until top + patch step 2) {
        for (x in left until left + patch step 2) {
            val index = y * plane.rowStride + x * plane.pixelStride
            if (index + 2 >= buffer.limit()) continue
            red += buffer.get(index).toInt() and 0xFF
            green += buffer.get(index + 1).toInt() and 0xFF
            blue += buffer.get(index + 2).toInt() and 0xFF
            count++
        }
    }
    if (count == 0) return null
    return floatArrayOf(red.toFloat() / count, green.toFloat() / count, blue.toFloat() / count)
}
