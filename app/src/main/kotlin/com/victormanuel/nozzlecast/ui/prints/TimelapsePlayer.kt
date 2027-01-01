package com.victormanuel.nozzlecast.ui.prints

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.PrintRecord
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.theme.NCColor
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface TimelapseLoad {
    data object Loading : TimelapseLoad
    data class Ready(val file: File) : TimelapseLoad
    data class Failed(val message: String) : TimelapseLoad
}

/** Plays one print run's archived timelapse with the platform VideoView (no media library). */
@Composable
fun TimelapsePlayerDialog(record: PrintRecord, appStore: AppStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val load by produceState<TimelapseLoad>(TimelapseLoad.Loading, record.logId) {
        value = try {
            val dir = File(context.cacheDir, "timelapses").apply { mkdirs() }
            val cached = dir.listFiles()?.firstOrNull { it.name.startsWith("run-${record.logId}.") }
            TimelapseLoad.Ready(
                cached ?: appStore.downloadTimelapse(record).let { dl ->
                    withContext(Dispatchers.IO) {
                        File(dir, "run-${record.logId}.${dl.extension}").also { it.writeBytes(dl.bytes) }
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            TimelapseLoad.Failed(e.message ?: "Couldn't load the timelapse.")
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (val state = load) {
                TimelapseLoad.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = NCColor.Accent)
                is TimelapseLoad.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp)) {
                    Text(state.message, color = Color.White)
                }
                is TimelapseLoad.Ready -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            val video = VideoView(ctx)
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            video.setMediaController(controller)
                            video.setVideoURI(Uri.fromFile(state.file))
                            video.setOnPreparedListener { it.isLooping = true; video.start() }
                            addView(
                                video,
                                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                    .also { it.gravity = android.view.Gravity.CENTER },
                            )
                        }
                    },
                    onRelease = { (it.getChildAt(0) as? VideoView)?.stopPlayback() },
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Text(stringResource(R.string.action_close), color = Color.White)
            }
        }
    }
}
