package com.victormanuel.nozzlecast.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.victormanuel.nozzlecast.NozzleCastApplication
import com.victormanuel.nozzlecast.core.store.AlertSyncEngine
import kotlinx.coroutines.launch

class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? NozzleCastApplication ?: return
        val action = intent.action ?: return
        val pendingResult = goAsync()

        app.applicationScope.launch {
            try {
                when (action) {
                    ACTION_NEW_ENDPOINT -> {
                        val endpoint = intent.getStringExtra(EXTRA_ENDPOINT)
                        val distributor = intent.getStringExtra(EXTRA_DISTRIBUTOR)
                            ?: app.appStore.state.value.unifiedPushDistributor
                        if (!endpoint.isNullOrBlank()) {
                            app.appStore.onUnifiedPushEndpoint(endpoint, distributor)
                            AlertSyncWorker.scheduleOrCancel(app, shouldScheduleWorker(app))
                        }
                    }

                    ACTION_UNREGISTERED, ACTION_REGISTRATION_FAILED -> {
                        app.appStore.onUnifiedPushUnregistered()
                        AlertSyncWorker.scheduleOrCancel(app, shouldScheduleWorker(app))
                    }

                    ACTION_MESSAGE -> {
                        val rawBytes = intent.getByteArrayExtra(EXTRA_BYTES_MESSAGE)
                        val handled = if (rawBytes != null) {
                            app.appStore.handleIncomingPushBytes(rawBytes)
                        } else {
                            val rawPayload = intent.getStringExtra(EXTRA_MESSAGE) ?: return@launch
                            app.appStore.handleIncomingPush(rawPayload)
                        }
                        when (handled) {
                            is AlertSyncEngine.PushHandleResult.Alert -> {
                                app.notificationHelper.postAlerts(
                                    alerts = listOf(handled.entry),
                                    photoLoader = { handled.photoBytes ?: app.appStore.loadAlertPhoto(it) },
                                )
                            }

                            is AlertSyncEngine.PushHandleResult.PrintUpdate -> {
                                app.notificationHelper.postOrUpdateLivePrint(handled.data)
                            }

                            is AlertSyncEngine.PushHandleResult.PrintEnd -> {
                                app.notificationHelper.cancelLivePrint(handled.printerId)
                                app.notificationHelper.postPrintFinished(
                                    printerId = handled.printerId,
                                    printerName = handled.printerName,
                                    state = handled.state,
                                    jobName = handled.jobName,
                                )
                            }

                            AlertSyncEngine.PushHandleResult.Ignored -> Unit
                        }
                    }
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun shouldScheduleWorker(app: NozzleCastApplication): Boolean {
        val bambuddyConfigured = app.bambuddyConfigStore.state.value.isConfigured
        val state = app.appStore.state.value
        return bambuddyConfigured && state.unifiedPushEndpoint == null
    }

    companion object {
        private const val ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE"
        private const val ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT"
        private const val ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED"
        private const val ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED"

        private const val EXTRA_ENDPOINT = "endpoint"
        private const val EXTRA_DISTRIBUTOR = "distributor"
        private const val EXTRA_MESSAGE = "message"
        private const val EXTRA_BYTES_MESSAGE = "bytesMessage"
    }
}
