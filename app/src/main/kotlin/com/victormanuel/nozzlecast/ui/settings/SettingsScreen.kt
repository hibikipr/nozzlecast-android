package com.victormanuel.nozzlecast.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.victormanuel.nozzlecast.core.store.AppState
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.core.store.ConnectionStatus
import com.victormanuel.nozzlecast.ui.components.GlassCard
import com.victormanuel.nozzlecast.ui.components.SectionEyebrow
import com.victormanuel.nozzlecast.ui.theme.NCColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: AppState,
    appStore: AppStore,
    openServerSheetInitially: Boolean = false,
    onServerSheetHandled: () -> Unit = {},
) {
    val bambuddyConfig by appStore.bambuddyConfigStore.state.collectAsStateWithLifecycle()
    val relayConfig by appStore.relayConfigStore.state.collectAsStateWithLifecycle()

    var showServerSheet by remember(openServerSheetInitially) {
        mutableStateOf(openServerSheetInitially)
    }
    var showRelaySheet by remember { mutableStateOf(false) }

    if (openServerSheetInitially) {
        onServerSheetHandled()
    }

    Scaffold(
        containerColor = NCColor.CanvasBackground,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NCColor.CanvasBackground,
                    titleContentColor = NCColor.TextPrimary,
                ),
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "server-section") {
                SectionEyebrow(
                    text = "Printer Server",
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showServerSheet = true },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bambuddy",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val detail = when (val status = state.connectionStatus) {
                                ConnectionStatus.NotConfigured -> "Not configured (demo mode)"
                                ConnectionStatus.Connecting -> "Connecting…"
                                is ConnectionStatus.Connected ->
                                    "${status.username} · ${bambuddyConfig.normalizedServerUrl.orEmpty()}"
                                is ConnectionStatus.Error -> status.message
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = detail,
                                fontSize = 13.sp,
                                color = if (state.connectionStatus is ConnectionStatus.Error) {
                                    NCColor.StatusError
                                } else {
                                    NCColor.TextSecondary
                                },
                            )
                            if (bambuddyConfig.maskedApiKey.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Key ${bambuddyConfig.maskedApiKey}",
                                    fontSize = 12.sp,
                                    color = NCColor.TextTertiary,
                                )
                            }
                        }
                        Text(
                            text = if (bambuddyConfig.isConfigured) "Edit" else "Connect",
                            color = NCColor.AccentLight,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    val connected = state.connectionStatus as? ConnectionStatus.Connected
                    if (connected != null && connected.permissions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            connected.permissions.sorted().forEach { perm ->
                                Text(
                                    text = perm,
                                    fontSize = 11.sp,
                                    color = NCColor.TextSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(NCColor.WellAlt)
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "relay-section") {
                SectionEyebrow(
                    text = "Relay & Covers",
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, bottom = 4.dp),
                )
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showRelaySheet = true },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "nozzlecast-relay",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val relaySummary = relayConfig.config?.let { cfg ->
                                val delivery = state.relayAlertsDelivery
                                if (delivery?.active == true) {
                                    "${cfg.url} · Alerts active"
                                } else {
                                    cfg.url
                                }
                            } ?: "Not configured (optional)"
                            Text(
                                text = relaySummary,
                                fontSize = 13.sp,
                                color = NCColor.TextSecondary,
                            )
                        }
                        Text(
                            text = if (relayConfig.isConfigured) "Edit" else "Set Up",
                            color = NCColor.AccentLight,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            item(key = "about-section") {
                SectionEyebrow(
                    text = "About",
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, bottom = 4.dp),
                )
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "NozzleCast for Android · v0.1.0",
                        fontWeight = FontWeight.SemiBold,
                        color = NCColor.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Direct connection to your self-hosted Bambuddy server. No NozzleCast backend, account system, or analytics. Credentials are encrypted with Google Tink and Android Keystore.",
                        fontSize = 12.5.sp,
                        color = NCColor.TextSecondary,
                    )
                }
            }
        }
    }

    if (showServerSheet) {
        BambuddyConnectionSheet(
            initialUrl = bambuddyConfig.serverUrlString,
            initialApiKey = bambuddyConfig.apiKey,
            isConfigured = bambuddyConfig.isConfigured,
            appStore = appStore,
            onDismiss = { showServerSheet = false },
        )
    }

    if (showRelaySheet) {
        RelayConnectionSheet(
            initialUrl = relayConfig.config?.url.orEmpty(),
            initialSecret = relayConfig.config?.authSecret.orEmpty(),
            isConfigured = relayConfig.isConfigured,
            appStore = appStore,
            onDismiss = { showRelaySheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BambuddyConnectionSheet(
    initialUrl: String,
    initialApiKey: String,
    isConfigured: Boolean,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var serverUrl by remember { mutableStateOf(initialUrl) }
    var apiKey by remember { mutableStateOf(initialApiKey) }
    var isTesting by remember { mutableStateOf(false) }
    var successUser by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Connect Bambuddy Server",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )

            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Server URL") },
                placeholder = { Text("https://bambuddy.example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Find your API key in Bambuddy under Settings → API Keys. Read Status is required.",
                fontSize = 12.sp,
                color = NCColor.TextSecondary,
            )

            successUser?.let { user ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = NCColor.StatusPrinting,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("Connected as $user", color = NCColor.StatusPrinting, fontSize = 13.5.sp)
                }
            }

            errorMsg?.let { msg ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = null,
                        tint = NCColor.StatusError,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(msg, color = NCColor.StatusError, fontSize = 13.5.sp)
                }
            }

            Button(
                onClick = {
                    scope.launch {
                        isTesting = true
                        successUser = null
                        errorMsg = null
                        val result = appStore.testAndSaveBambuddy(serverUrl, apiKey)
                        isTesting = false
                        result
                            .onSuccess { user ->
                                successUser = user
                                delay(500)
                                onDismiss()
                            }
                            .onFailure { err ->
                                errorMsg = err.message ?: "Connection failed"
                            }
                    }
                },
                enabled = serverUrl.isNotBlank() && apiKey.isNotBlank() && !isTesting,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NCColor.Accent,
                    contentColor = NCColor.OnAccent,
                ),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = NCColor.OnAccent,
                    )
                } else {
                    Text("Save & Test Connection", fontWeight = FontWeight.SemiBold)
                }
            }

            if (isConfigured) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            appStore.disconnectBambuddy()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NCColor.Destructive),
                ) {
                    Text("Disconnect")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RelayConnectionSheet(
    initialUrl: String,
    initialSecret: String,
    isConfigured: Boolean,
    appStore: AppStore,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(initialUrl) }
    var secret by remember { mutableStateOf(initialSecret) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "nozzlecast-relay",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Relay URL") },
                placeholder = { Text("https://relay.example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it },
                label = { Text("Registration Secret") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Provides cover renders for HTTPS-dispatched prints and push-driven alerts.",
                fontSize = 12.sp,
                color = NCColor.TextSecondary,
            )

            errorMsg?.let { msg ->
                Text(text = msg, color = NCColor.StatusError, fontSize = 13.sp)
            }

            Button(
                onClick = {
                    scope.launch {
                        isSaving = true
                        errorMsg = null
                        val result = appStore.saveRelay(url, secret)
                        isSaving = false
                        result
                            .onSuccess { onDismiss() }
                            .onFailure { err -> errorMsg = err.message ?: "Failed to save relay" }
                    }
                },
                enabled = url.isNotBlank() && secret.isNotBlank() && !isSaving,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NCColor.Accent,
                    contentColor = NCColor.OnAccent,
                ),
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }

            if (isConfigured) {
                TextButton(
                    onClick = {
                        scope.launch {
                            appStore.disconnectRelay()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Disconnect", color = NCColor.Destructive)
                }
            }
        }
    }
}
