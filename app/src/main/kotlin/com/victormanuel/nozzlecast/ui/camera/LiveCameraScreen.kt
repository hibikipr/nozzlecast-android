package com.victormanuel.nozzlecast.ui.camera

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.network.BambuddyApiException
import com.victormanuel.nozzlecast.core.network.MjpegStreamClient
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LiveCamera"

@Composable
fun LiveCameraScreen(
    printerId: String,
    printerName: String,
    appStore: AppStore,
    appScope: CoroutineScope,
    onClose: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val mjpegClient = remember { MjpegStreamClient() }

    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var currentFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var errorDetail by remember { mutableStateOf<String?>(null) }
    var reloadId by remember { mutableIntStateOf(0) }

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
        }
    }

    DisposableEffect(lifecycleOwner, printerId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> {
                    isResumed = false
                    currentFrame = null
                    appScope.launch { appStore.stopLiveStream(printerId) }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            currentFrame = null
            appScope.launch { appStore.stopLiveStream(printerId) }
        }
    }

    LaunchedEffect(printerId, isResumed, reloadId) {
        if (!isResumed) return@LaunchedEffect
        failed = false
        errorDetail = null
        currentFrame = null

        val url = appStore.liveStreamUrl(printerId)
        if (url == null) {
            Log.w(TAG, "Failed to obtain live stream URL for printer=$printerId")
            failed = true
            return@LaunchedEffect
        }

        Log.d(TAG, "Starting MJPEG stream: ${MjpegStreamClient.redactUrlForLogging(url)}")

        val frameChannel = Channel<ByteArray>(Channel.CONFLATED)
        var loggedFirstFrame = false

        try {
            coroutineScope {
                val decoderJob = launch(Dispatchers.Default) {
                    for (bytes in frameChannel) {
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                        val imageBitmap = bitmap.asImageBitmap()
                        if (!loggedFirstFrame) {
                            loggedFirstFrame = true
                            Log.i(TAG, "First frame decoded: ${bitmap.width}x${bitmap.height}")
                        }
                        withContext(Dispatchers.Main) {
                            currentFrame = imageBitmap
                        }
                    }
                }

                try {
                    mjpegClient.stream(url) { frameBytes ->
                        frameChannel.trySend(frameBytes)
                    }
                } finally {
                    frameChannel.close()
                }
                decoderJob.join()
            }

            // Stream ended on its own without throwing; surface Retry so the viewer isn't stuck.
            Log.w(TAG, "Stream ended unexpectedly for printer=$printerId")
            currentFrame = null
            failed = true
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Stream error: ${t.message}", t)
            currentFrame = null
            errorDetail = (t as? BambuddyApiException.Http)?.let { "HTTP ${it.statusCode}" }
            failed = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val frame = currentFrame
        when {
            frame != null -> {
                ZoomableCameraFrame(
                    bitmap = frame,
                    contentDescription = printerName,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            failed -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.VideocamOff,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(38.dp),
                    )
                    Text(
                        text = stringResource(R.string.live_camera_error),
                        fontSize = 14.sp,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    errorDetail?.let { detail ->
                        Text(
                            text = detail,
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.45f),
                        )
                    }
                    Button(
                        onClick = { reloadId++ },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NCColor.Accent,
                            contentColor = NCColor.OnAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(stringResource(R.string.action_retry), fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            else -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = printerName,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )

            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.live_camera_close_cd),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ZoomableCameraFrame(
    bitmap: ImageBitmap,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(target: Offset, targetScale: Float): Offset {
        if (targetScale <= 1f || containerSize == IntSize.Zero) return Offset.Zero
        val maxX = (containerSize.width * (targetScale - 1f)) / 2f
        val maxY = (containerSize.height * (targetScale - 1f)) / 2f
        return Offset(
            x = target.x.coerceIn(-maxX, maxX),
            y = target.y.coerceIn(-maxY, maxY),
        )
    }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    offset = clampOffset(offset + pan, newScale)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}
