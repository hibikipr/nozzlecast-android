package com.victormanuel.nozzlecast.ui.components

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.ArtRect
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterArtBackdropKind
import com.victormanuel.nozzlecast.core.model.PrinterArtCatalog
import com.victormanuel.nozzlecast.core.model.PrinterArtGeometry
import com.victormanuel.nozzlecast.core.model.PrinterArtLightRole
import com.victormanuel.nozzlecast.core.model.PrinterPose
import com.victormanuel.nozzlecast.core.model.PrinterState
import com.victormanuel.nozzlecast.core.model.isArtAnimated
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private const val FRAME_INTERVAL_NANOS = 33_333_333L

object PrinterArtworkResources {
    private val bitmapCache = object : LruCache<Int, ImageBitmap>(16) {}

    @DrawableRes
    fun drawableRes(assetName: String?): Int? = when (assetName) {
        "PrinterA1" -> R.drawable.printer_a1
        "PrinterA2L" -> R.drawable.printer_a2l
        "PrinterH2C" -> R.drawable.printer_h2c
        "PrinterH2D" -> R.drawable.printer_h2d
        "PrinterH2S" -> R.drawable.printer_h2s
        "PrinterH3C" -> R.drawable.printer_h3c
        "PrinterP1P" -> R.drawable.printer_p1p
        "PrinterP1S" -> R.drawable.printer_p1s
        "PrinterP2S" -> R.drawable.printer_p2s
        "PrinterP3C" -> R.drawable.printer_p3c
        "PrinterX1C" -> R.drawable.printer_x1c
        "PrinterX1E" -> R.drawable.printer_x1e
        "PrinterX2D" -> R.drawable.printer_x2d
        "PrinterGeneric" -> R.drawable.printer_generic
        "PrinterCoreXY" -> R.drawable.printer_corexy
        "PrinterCartesian" -> R.drawable.printer_cartesian
        else -> null
    }

    fun bitmapFor(resources: Resources, @DrawableRes resId: Int): ImageBitmap {
        synchronized(bitmapCache) {
            bitmapCache.get(resId)?.let { return it }
            val decoded = ImageBitmap.imageResource(resources, resId)
            bitmapCache.put(resId, decoded)
            return decoded
        }
    }
}

object PrinterArtBackdrop {
    val DarkBackdrop: Color = Color(PrinterArtCatalog.BACKDROP_DARK_ARGB)
    val LightBackdrop: Color = Color(PrinterArtCatalog.BACKDROP_LIGHT_ARGB)

    fun colorFor(assetName: String?): Color = when (PrinterArtCatalog.backdropFor(assetName)) {
        PrinterArtBackdropKind.DARK -> DarkBackdrop
        PrinterArtBackdropKind.LIGHT -> LightBackdrop
        null -> NCColor.PrinterWell
    }
}

private fun PrinterArtLightRole.toColor(): Color = when (this) {
    PrinterArtLightRole.ACCENT -> NCColor.Accent
    PrinterArtLightRole.WARNING -> NCColor.StatusWarning
    PrinterArtLightRole.IDLE -> Color(PrinterArtCatalog.IDLE_LIGHT_ARGB)
    PrinterArtLightRole.ACCENT_LIGHT -> NCColor.AccentLight
    PrinterArtLightRole.ERROR -> NCColor.StatusError
    PrinterArtLightRole.OFFLINE -> Color(PrinterArtCatalog.OFFLINE_LIGHT_ARGB)
}

/**
 * Renders a printer's 640x640 artwork animated by [state]: moving toolhead(s), growing printed
 * part on the build plate, status light/screen tinting, failure shake, and desaturated offline pose.
 */
@Composable
fun AnimatedPrinterImage(
    assetName: String,
    state: PrinterState,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
) {
    val resId = PrinterArtworkResources.drawableRes(assetName)
    if (resId == null) {
        Box(modifier = modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.Print,
                contentDescription = null,
                tint = NCColor.TextTertiary,
                modifier = Modifier.fillMaxSize(0.45f),
            )
        }
        return
    }

    val context = LocalContext.current
    val resources = context.resources
    val bitmap = remember(resources, resId) {
        PrinterArtworkResources.bitmapFor(resources, resId)
    }
    val geometry = remember(assetName) { PrinterArtGeometry.forAsset(assetName) }
    if (geometry == null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.aspectRatio(1f),
        )
        return
    }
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

    val reduceMotion = remember(context, isResumed) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    val shouldAnimate = !reduceMotion && isActive && isResumed && state.isArtAnimated
    val timeSeconds = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(shouldAnimate) {
        if (!shouldAnimate) {
            timeSeconds.doubleValue = 0.0
            return@LaunchedEffect
        }
        var startNanos = 0L
        var lastEmitNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) {
                    startNanos = frameNanos
                    lastEmitNanos = frameNanos
                    timeSeconds.doubleValue = 0.0
                } else if (frameNanos - lastEmitNanos >= FRAME_INTERVAL_NANOS) {
                    lastEmitNanos = frameNanos
                    timeSeconds.doubleValue = (frameNanos - startNanos) / 1_000_000_000.0
                }
            }
        }
    }

    val layerPaint = remember { Paint() }
    val offlinePaint = remember {
        Paint().apply {
            alpha = 0.5f
            colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        }
    }

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .clearAndSetSemantics {},
    ) {
        val t = if (shouldAnimate) timeSeconds.doubleValue else 0.0
        val pose = PrinterPose.compute(state = state, timeSeconds = t, animated = shouldAnimate)
        val sidePx = min(size.width, size.height)
        if (sidePx <= 0f) return@Canvas
        val scale = sidePx / PrinterArtGeometry.CANVAS
        val originX = (size.width - sidePx) / 2f
        val originY = (size.height - sidePx) / 2f

        val drawArtworkLayers: DrawScope.() -> Unit = {
            translate(left = originX + pose.shakeX * scale, top = originY) {
                drawArtLayers(
                    bitmap = bitmap,
                    geometry = geometry,
                    pose = pose,
                    sidePx = sidePx,
                    scale = scale,
                    layerPaint = layerPaint,
                )
            }
        }

        if (state == PrinterState.OFFLINE) {
            drawContext.canvas.saveLayer(Rect(Offset.Zero, size), offlinePaint)
            try {
                drawArtworkLayers()
            } finally {
                drawContext.canvas.restore()
            }
        } else {
            drawArtworkLayers()
        }
    }
}

private fun DrawScope.drawArtLayers(
    bitmap: ImageBitmap,
    geometry: PrinterArtGeometry,
    pose: PrinterPose,
    sidePx: Float,
    scale: Float,
    layerPaint: Paint,
) {
    val dstIntSide = sidePx.roundToInt().coerceAtLeast(1)
    val headOffset = geometry.headOffset(pose.headPosition)
    val srcScaleX = bitmap.width / PrinterArtGeometry.CANVAS
    val srcScaleY = bitmap.height / PrinterArtGeometry.CANVAS

    // Base artwork + hiding static drawn toolheads (isolated layer for open-frame DstOut).
    val drawBaseAndHideHeads: () -> Unit = {
        drawImage(
            image = bitmap,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(dstIntSide, dstIntSide),
            filterQuality = FilterQuality.Medium,
        )
        val windowColor = geometry.windowColorArgb?.let { Color(it) }
        val railColor = Color(geometry.railColorArgb)
        geometry.heads.forEach { head ->
            val patch = head.inset(-2f, -2f)
            if (windowColor != null) {
                drawArtBox(patch, windowColor, scale, cornerRatio = 0f)
                drawArtBox(
                    ArtRect(patch.left, geometry.rail.top, patch.width, geometry.rail.height),
                    railColor,
                    scale,
                    cornerRatio = 0f,
                )
            } else {
                drawArtBox(
                    patch,
                    Color.Black,
                    scale,
                    cornerRatio = 0f,
                    blendMode = BlendMode.DstOut,
                )
                drawArtBox(
                    ArtRect(geometry.rail.left, patch.top, geometry.rail.width, patch.height),
                    railColor,
                    scale,
                    cornerRatio = 0f,
                )
            }
        }
    }

    if (geometry.windowColorArgb == null) {
        drawContext.canvas.saveLayer(Rect(0f, 0f, sidePx, sidePx), layerPaint)
        try {
            drawBaseAndHideHeads()
        } finally {
            drawContext.canvas.restore()
        }
    } else {
        drawBaseAndHideHeads()
    }

    // Printed part growing up from the plate.
    val partHeight = geometry.partSize.height * pose.partHeight
    if (partHeight > 0.5f) {
        val partRect = ArtRect(
            left = geometry.partCenterX - geometry.partSize.width / 2f,
            top = geometry.floorY - partHeight,
            width = geometry.partSize.width,
            height = partHeight,
        )
        scale(
            scaleX = pose.partScale,
            scaleY = pose.partScale,
            pivot = Offset(geometry.partCenterX * scale, geometry.floorY * scale),
        ) {
            drawArtBox(partRect, Color(PrinterArtCatalog.PART_COLOR_ARGB), scale, cornerRatio = 0.12f)
        }
    }

    // Synthetic rail and head for models whose source art draws an empty window (H3C, P3C).
    val addedRail = geometry.addedRail
    val addedHead = geometry.addedHead
    if (addedRail != null && addedHead != null) {
        drawArtBox(addedRail, Color(geometry.railColorArgb), scale, cornerRatio = 0.5f)
        drawArtBox(
            addedHead.offset(dx = headOffset, dy = 0f),
            Color(geometry.headColorArgb),
            scale,
            cornerRatio = 0.25f,
        )
    }

    // Moving toolhead(s) sliced directly from the source artwork.
    val dx = if (geometry.kind == PrinterArtGeometry.Kind.ENCLOSED) headOffset else 0f
    val dy = if (geometry.kind == PrinterArtGeometry.Kind.OPEN_FRAME) headOffset else 0f
    geometry.heads.forEach { head ->
        translate(left = (head.left + dx) * scale, top = (head.top + dy) * scale) {
            drawImage(
                image = bitmap,
                srcOffset = IntOffset(
                    x = (head.left * srcScaleX).roundToInt(),
                    y = (head.top * srcScaleY).roundToInt(),
                ),
                srcSize = IntSize(
                    width = (head.width * srcScaleX).roundToInt().coerceAtLeast(1),
                    height = (head.height * srcScaleY).roundToInt().coerceAtLeast(1),
                ),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(
                    width = ceil(head.width * scale).toInt().coerceAtLeast(1),
                    height = ceil(head.height * scale).toInt().coerceAtLeast(1),
                ),
                filterQuality = FilterQuality.Medium,
            )
        }
    }

    // Status light strip + display bar.
    val lightColor = pose.lightRole.toColor()
    drawArtBox(geometry.strip, Color(geometry.stripBaseArgb), scale, cornerRatio = 0.5f)
    drawArtBox(geometry.strip, lightColor.copy(alpha = pose.lightOpacity), scale, cornerRatio = 0.5f)

    val screen = geometry.screen
    if (screen != null) {
        drawArtBox(screen, Color(geometry.screenBaseArgb), scale, cornerRatio = 0.45f)
        if (pose.screenFill > 0f) {
            drawArtBox(
                ArtRect(screen.left, screen.top, screen.width * pose.screenFill, screen.height),
                lightColor.copy(alpha = pose.screenOpacity),
                scale,
                cornerRatio = 0.45f,
            )
        }
    }
}

private fun DrawScope.drawArtBox(
    rect: ArtRect,
    color: Color,
    scale: Float,
    cornerRatio: Float,
    blendMode: BlendMode = DrawScope.DefaultBlendMode,
) {
    val r = min(rect.width, rect.height) * cornerRatio * scale
    drawRoundRect(
        color = color,
        topLeft = Offset(rect.left * scale, rect.top * scale),
        size = Size(rect.width * scale, rect.height * scale),
        cornerRadius = CornerRadius(r, r),
        blendMode = blendMode,
    )
}

@Composable
fun PrinterArtTile(
    assetName: String?,
    state: PrinterState,
    contentDescription: String,
    size: Dp = 64.dp,
    cornerRadius: Dp = 14.dp,
    contentPadding: Dp = 6.dp,
    isActive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val hasArt = assetName != null && PrinterArtworkResources.drawableRes(assetName) != null

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(PrinterArtBackdrop.colorFor(assetName))
            .border(1.dp, NCColor.PrinterWellBorder, shape)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (hasArt) {
            AnimatedPrinterImage(
                assetName = assetName!!,
                state = state,
                isActive = isActive,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Print,
                contentDescription = null,
                tint = NCColor.TextTertiary,
                modifier = Modifier.size(size * 0.42f),
            )
        }
    }
}

@Composable
fun PrinterArtworkOrCover(
    printer: Printer,
    coverBytes: ByteArray?,
    preferCover: Boolean,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = preferCover, key2 = coverBytes) {
        value = if (preferCover && coverBytes != null && coverBytes.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                runCatching {
                    BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        } else {
            null
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        val shape = RoundedCornerShape(cornerRadius)
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(NCColor.PrinterWell)
                .border(1.dp, NCColor.PrinterWellBorder, shape),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = loaded,
                contentDescription = printer.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        PrinterArtTile(
            assetName = printer.imageAssetName,
            state = printer.state,
            contentDescription = printer.name,
            size = size,
            cornerRadius = cornerRadius,
            modifier = modifier,
        )
    }
}
