package com.victormanuel.nozzlecast.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import com.victormanuel.nozzlecast.core.model.PrinterCardLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.max

private const val CAMERA_POLL_INTERVAL_MS = 5_000L

fun PrinterCardLayout.icon(): ImageVector = when (this) {
    PrinterCardLayout.CLASSIC -> Icons.Filled.ViewAgenda
    PrinterCardLayout.TWIN_TILES -> Icons.Filled.ViewColumn
    PrinterCardLayout.HERO -> Icons.Filled.Photo
    PrinterCardLayout.PICTURE_IN_PICTURE -> Icons.Filled.PictureInPictureAlt
}

fun PrinterCardLayout.labelRes(): Int = when (this) {
    PrinterCardLayout.CLASSIC -> R.string.card_layout_classic
    PrinterCardLayout.TWIN_TILES -> R.string.card_layout_twin_tiles
    PrinterCardLayout.HERO -> R.string.card_layout_hero
    PrinterCardLayout.PICTURE_IN_PICTURE -> R.string.card_layout_pip
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "liveBadgePulse")
    val dotAlpha by transition.animateFloat(
        initialValue = 1.0f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "liveDotAlpha",
    )

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .alpha(dotAlpha)
                .clip(CircleShape)
                .background(NCColor.StatusPrinting),
        )
        Text(
            text = stringResource(R.string.monitor_live_badge),
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 10.sp,
        )
    }
}

private fun decodeRawDownsampled(bytes: ByteArray, maxPixelSize: Int): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longestEdge = max(bounds.outWidth, bounds.outHeight)
    if (longestEdge <= 0) return null

    var sampleSize = 1
    if (maxPixelSize > 0) {
        while (longestEdge / sampleSize > maxPixelSize) {
            sampleSize *= 2
        }
    }

    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()
}

suspend fun decodeDownsampledBitmap(bytes: ByteArray, maxPixelSize: Int): ImageBitmap? =
    withContext(Dispatchers.Default) {
        decodeRawDownsampled(bytes, maxPixelSize)?.asImageBitmap()
    }

fun sampleCornerBackdropColor(bitmap: Bitmap): Color? {
    if (bitmap.width <= 0 || bitmap.height <= 0) return null
    val pixel = bitmap.getPixel(0, 0)
    val alpha = (pixel ushr 24) and 0xFF
    return if (alpha >= 250) Color(pixel) else null
}

suspend fun sampleCornerBackdropColor(bytes: ByteArray): Color? =
    withContext(Dispatchers.Default) {
        val bmp = decodeRawDownsampled(bytes, maxPixelSize = 128) ?: return@withContext null
        sampleCornerBackdropColor(bmp)
    }

private data class DecodedCover(
    val bitmap: ImageBitmap,
    val backdropColor: Color?,
)

@Composable
fun PrinterCardMedia(
    printer: Printer,
    coverBytes: ByteArray?,
    fallbackCoverBytes: ByteArray?,
    maxPixelSize: Int,
    isActive: Boolean,
    isDemoMode: Boolean,
    appStore: AppStore,
    allowPrinterArtFallback: Boolean,
    onLiveFrameChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latestCallback by rememberUpdatedState(onLiveFrameChanged)
    var liveBitmap by remember(printer.id) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(printer.id, printer.state) {
        if (printer.state != PrinterState.PRINTING) {
            liveBitmap = null
            latestCallback(false)
        }
    }

    LaunchedEffect(printer.id, printer.state, isActive, isResumed, isDemoMode, maxPixelSize) {
        if (printer.state != PrinterState.PRINTING || !isActive || !isResumed || isDemoMode) {
            return@LaunchedEffect
        }
        while (currentCoroutineContext().isActive && isActive) {
            val bytes = appStore.cameraSnapshotBytes(printer.id)
            val decoded = if (bytes != null && bytes.isNotEmpty()) {
                decodeDownsampledBitmap(bytes, maxPixelSize)
            } else {
                null
            }
            if (decoded != null) {
                liveBitmap = decoded
                latestCallback(true)
            } else {
                latestCallback(liveBitmap != null)
            }
            delay(CAMERA_POLL_INTERVAL_MS)
        }
    }

    val effectiveCoverBytes = coverBytes ?: fallbackCoverBytes
    val decodedCover by produceState<DecodedCover?>(
        initialValue = null,
        key1 = effectiveCoverBytes,
        key2 = maxPixelSize,
    ) {
        value = if (effectiveCoverBytes != null && effectiveCoverBytes.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                val bmp = decodeRawDownsampled(effectiveCoverBytes, maxPixelSize)
                    ?: return@withContext null
                DecodedCover(
                    bitmap = bmp.asImageBitmap(),
                    backdropColor = sampleCornerBackdropColor(bmp),
                )
            }
        } else {
            null
        }
    }

    val currentLive = liveBitmap
    val currentCover = decodedCover
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        when {
            currentLive != null && printer.state == PrinterState.PRINTING -> {
                Image(
                    bitmap = currentLive,
                    contentDescription = printer.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            currentCover != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(currentCover.backdropColor ?: NCColor.PrinterWell),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = currentCover.bitmap,
                        contentDescription = printer.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            allowPrinterArtFallback && printer.imageAssetName != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PrinterArtBackdrop.colorFor(printer.imageAssetName)),
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedPrinterImage(
                        assetName = printer.imageAssetName!!,
                        state = printer.state,
                        isActive = isActive && isResumed,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                    )
                }
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NCColor.PrinterWell),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Inventory2,
                        contentDescription = null,
                        tint = NCColor.TextTertiary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}
