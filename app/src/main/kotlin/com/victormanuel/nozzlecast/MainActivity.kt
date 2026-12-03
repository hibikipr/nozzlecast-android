package com.victormanuel.nozzlecast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as NozzleCastApplication

        setContent {
            val bambuddyState by app.bambuddyConfigStore.state.collectAsState()
            val relayState by app.relayConfigStore.state.collectAsState()

            LaunchedEffect(Unit) {
                app.bambuddyConfigStore.load()
                app.relayConfigStore.load()
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "NozzleCast",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = if (bambuddyState.isConfigured) {
                                "Bambuddy configured (${bambuddyState.normalizedServerUrl})"
                            } else {
                                "Demo mode · No Bambuddy server configured"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            text = if (relayState.isConfigured) {
                                "Relay configured"
                            } else {
                                "Relay not configured"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Note: foreground reload of previously-unavailable credentials happens via coroutine in Phase 1 AppStore.
    }
}
