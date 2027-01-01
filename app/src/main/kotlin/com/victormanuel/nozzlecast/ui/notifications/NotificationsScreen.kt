package com.victormanuel.nozzlecast.ui.notifications

import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import androidx.compose.ui.platform.LocalUriHandler
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.victormanuel.nozzlecast.core.model.AlertHistoryEntry
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.ui.components.GlassCard
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    state: AppState,
    appStore: AppStore,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showMutedSheet by remember { mutableStateOf(false) }
    var viewingImageEntryId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        appStore.markAllAlertsRead()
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
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = NCColor.TextPrimary,
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.notifications_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    if (state.alertHistory.isNotEmpty()) {
                        TextButton(onClick = { scope.launch { appStore.clearAlertHistory() } }) {
                            Text(stringResource(R.string.notifications_clear), color = NCColor.AccentLight)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.mutedAlerts.isNotEmpty()) {
                item(key = "muted-banner") {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showMutedSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsOff,
                                    contentDescription = null,
                                    tint = NCColor.TextTertiary,
                                )
                                Text(
                                    text = stringResource(R.string.notifications_muted_count, state.mutedAlerts.size),
                                    fontWeight = FontWeight.SemiBold,
                                    color = NCColor.TextPrimary,
                                )
                            }
                            Text(
                                text = stringResource(R.string.notifications_manage),
                                color = NCColor.AccentLight,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (state.alertHistory.isEmpty()) {
                item(key = "empty-state") {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Notifications,
                                contentDescription = null,
                                tint = NCColor.TextTertiary,
                                modifier = Modifier.size(26.dp),
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.notifications_empty_title),
                                    fontWeight = FontWeight.SemiBold,
                                    color = NCColor.TextPrimary,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.notifications_empty_body),
                                    fontSize = 12.5.sp,
                                    color = NCColor.TextSecondary,
                                )
                            }
                        }
                    }
                }
            } else {
                items(
                    items = state.alertHistory,
                    key = { it.id },
                ) { entry ->
                    AlertHistoryCard(
                        entry = entry,
                        appStore = appStore,
                        onOpenPhoto = { viewingImageEntryId = entry.id },
                        onMute = {
                            scope.launch { appStore.muteAlert(entry.title, entry.body) }
                        },
                    )
                }
            }
        }
    }

    if (showMutedSheet) {
        MutedAlertsSheet(
            mutedAlerts = state.mutedAlerts,
            onUnmute = { alert ->
                scope.launch { appStore.unmuteAlert(alert) }
            },
            onDismiss = { showMutedSheet = false },
        )
    }

    viewingImageEntryId?.let { entryId ->
        FullScreenAlertPhotoDialog(
            entryId = entryId,
            appStore = appStore,
            onDismiss = { viewingImageEntryId = null },
        )
    }
}

@Composable
private fun AlertHistoryCard(
    entry: AlertHistoryEntry,
    appStore: AppStore,
    onOpenPhoto: () -> Unit,
    onMute: () -> Unit,
) {
    val thumbnail by produceState<ImageBitmap?>(initialValue = null, entry.id, entry.hasPhoto) {
        if (!entry.hasPhoto) return@produceState
        value = withContext(Dispatchers.IO) {
            val bytes = appStore.loadAlertPhoto(entry.id) ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            thumbnail?.let { bmp ->
                Image(
                    bitmap = bmp,
                    contentDescription = stringResource(R.string.notifications_attachment_cd),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenPhoto),
                )
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!entry.isRead) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(NCColor.Accent),
                        )
                    }
                    Text(
                        text = entry.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NCColor.TextPrimary,
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = entry.body,
                    fontSize = 13.sp,
                    color = NCColor.TextSecondary,
                )
                val hmsCodes = remember(entry.title, entry.body) { HmsCodeLookup.extractCodes("${entry.title} ${entry.body}") }
                if (hmsCodes.isNotEmpty()) {
                    val uriHandler = LocalUriHandler.current
                    Spacer(modifier = Modifier.height(4.dp))
                    hmsCodes.forEach { code ->
                        Text(
                            text = if (hmsCodes.size == 1) {
                                stringResource(R.string.notifications_view_on_wiki)
                            } else {
                                stringResource(R.string.notifications_wiki_code, code)
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.AccentLight,
                            modifier = Modifier
                                .clickable { runCatching { uriHandler.openUri(HmsCodeLookup.wikiUrl(code)) } }
                                .padding(vertical = 3.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entry.printerName?.takeIf { it.isNotBlank() }?.let { printerName ->
                        Text(
                            text = printerName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = NCColor.AccentLight,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(NCColor.WellAlt)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    val relative = remember(entry.receivedAtEpochMs) {
                        DateUtils.getRelativeTimeSpanString(
                            entry.receivedAtEpochMs,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS,
                        ).toString()
                    }
                    Text(
                        text = relative,
                        fontSize = 11.5.sp,
                        color = NCColor.TextTertiary,
                    )
                }
            }

            IconButton(onClick = onMute) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsOff,
                    contentDescription = stringResource(R.string.notifications_mute_cd),
                    tint = NCColor.TextTertiary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MutedAlertsSheet(
    mutedAlerts: List<RelayAlertClient.MutedAlert>,
    onUnmute: (RelayAlertClient.MutedAlert) -> Unit,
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.notifications_muted_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.notifications_muted_sheet_desc),
                fontSize = 12.5.sp,
                color = NCColor.TextSecondary,
            )

            if (mutedAlerts.isEmpty()) {
                Text(
                    text = stringResource(R.string.notifications_no_muted),
                    color = NCColor.TextTertiary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                mutedAlerts.forEach { muted ->
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = muted.title,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NCColor.TextPrimary,
                                )
                                Text(
                                    text = muted.body,
                                    fontSize = 12.5.sp,
                                    color = NCColor.TextSecondary,
                                )
                            }
                            TextButton(onClick = { onUnmute(muted) }) {
                                Text(stringResource(R.string.notifications_unmute), color = NCColor.AccentLight)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenAlertPhotoDialog(
    entryId: String,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val image by produceState<ImageBitmap?>(initialValue = null, entryId) {
        value = withContext(Dispatchers.IO) {
            val bytes = appStore.loadAlertPhoto(entryId) ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable(onClick = onDismiss),
        ) {
            image?.let { bmp ->
                Image(
                    bitmap = bmp,
                    contentDescription = stringResource(R.string.notifications_attachment_full_cd),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.notifications_close_image_cd),
                    tint = Color.White,
                )
            }
        }
    }
}
