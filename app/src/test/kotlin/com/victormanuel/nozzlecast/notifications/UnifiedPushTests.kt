package com.victormanuel.nozzlecast.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.victormanuel.nozzlecast.NozzleCastApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

class TestNozzleCastApplication : NozzleCastApplication() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestNozzleCastApplication::class)
class UnifiedPushTests {
    private lateinit var app: NozzleCastApplication
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(notificationManager).setNotificationsEnabled(true)
        notificationManager.cancelAll()
        Shadows.shadowOf(app).clearBroadcastIntents()
    }

    @Test
    fun `UnifiedPushManager discovers distributors and broadcasts register and unregister intents`() {
        val distributorPkg = "io.heckel.ntfy"
        val component = ComponentName(distributorPkg, "$distributorPkg.UpReceiver")
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.addReceiverIfNotPresent(component)
        shadowPm.addIntentFilterForReceiver(
            component,
            IntentFilter("org.unifiedpush.android.distributor.REGISTER"),
        )

        val found = UnifiedPushManager.installedDistributors(app)
        assertTrue(found.any { it.packageName == distributorPkg })

        UnifiedPushManager.register(app, distributorPackage = distributorPkg)
        UnifiedPushManager.unregister(app, distributorPackage = distributorPkg)

        val broadcasts = Shadows.shadowOf(app).broadcastIntents
        assertEquals(2, broadcasts.size)

        val regIntent = broadcasts[0]
        assertEquals("org.unifiedpush.android.distributor.REGISTER", regIntent.action)
        assertEquals(distributorPkg, regIntent.`package`)
        assertEquals(app.packageName, regIntent.getStringExtra("application"))
        assertEquals(UnifiedPushManager.DEFAULT_INSTANCE, regIntent.getStringExtra("token"))
        assertNotNull(regIntent.getParcelableExtra("pi", android.app.PendingIntent::class.java))

        val unregIntent = broadcasts[1]
        assertEquals("org.unifiedpush.android.distributor.UNREGISTER", unregIntent.action)
        assertEquals(distributorPkg, unregIntent.`package`)
        assertEquals(UnifiedPushManager.DEFAULT_INSTANCE, unregIntent.getStringExtra("token"))
    }

    @Test
    fun `AlertSyncWorker scheduleOrCancel enqueues and cancels unique periodic work`() {
        val workManager = WorkManager.getInstance(app)

        AlertSyncWorker.scheduleOrCancel(app, enabled = true)
        val scheduled = workManager.getWorkInfosForUniqueWork("nozzlecast_alert_sync").get()
        assertEquals(1, scheduled.size)
        assertTrue(scheduled[0].state == WorkInfo.State.ENQUEUED || scheduled[0].state == WorkInfo.State.RUNNING)

        AlertSyncWorker.scheduleOrCancel(app, enabled = false)
        val cancelled = workManager.getWorkInfosForUniqueWork("nozzlecast_alert_sync").get()
        assertTrue(cancelled.isEmpty() || cancelled.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun `UnifiedPushReceiver processes alert print_update and print_end messages`() = runBlocking {
        val receiver = UnifiedPushReceiver()

        // Wait for NozzleCastApplication.onCreate initialization to complete cleanly first.
        withTimeout(5_000) {
            app.appStore.initialize()
        }

        val alertPayload = """
            {"type":"alert","id":"up-1","title":"Nozzle Temperature Drop","body":"Check thermistor","printer":"Vic H2C","timeSensitive":true}
        """.trimIndent()
        receiver.onReceive(
            app,
            Intent("org.unifiedpush.android.connector.MESSAGE").apply {
                putExtra("bytesMessage", alertPayload.encodeToByteArray())
            },
        )

        withTimeout(5_000) {
            while (Shadows.shadowOf(notificationManager).allNotifications.none {
                    it.extras.getString(Notification.EXTRA_TITLE) == "Nozzle Temperature Drop"
                }
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20)
            }
        }
        assertTrue(app.appStore.state.value.alertHistory.any { it.id == "up-1" })

        val updatePayload = """
            {"type":"print_update","printerId":"vic-h2c","printerName":"Vic H2C","state":"PRINTING","jobName":"Benchy","progress":42,"currentLayer":21,"totalLayers":50,"remainingMinutes":18}
        """.trimIndent()
        receiver.onReceive(
            app,
            Intent("org.unifiedpush.android.connector.MESSAGE").apply {
                putExtra("message", updatePayload)
            },
        )

        withTimeout(5_000) {
            while (!app.notificationHelper.hasActiveLivePrint("vic-h2c")) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20)
            }
        }

        val endPayload = """
            {"type":"print_end","printerId":"vic-h2c","printerName":"Vic H2C","state":"COMPLETED","jobName":"Benchy"}
        """.trimIndent()
        receiver.onReceive(
            app,
            Intent("org.unifiedpush.android.connector.MESSAGE").apply {
                putExtra("message", endPayload)
            },
        )

        withTimeout(5_000) {
            while (app.notificationHelper.hasActiveLivePrint("vic-h2c") ||
                Shadows.shadowOf(notificationManager).allNotifications.none {
                    it.extras.getString(Notification.EXTRA_TITLE) == "Vic H2C · Completed"
                }
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20)
            }
        }
        assertFalse(app.notificationHelper.hasActiveLivePrint("vic-h2c"))
    }

    @Test
    fun `UnifiedPushReceiver decrypts RFC 8291 binary bytesMessage alert using stored WebPushKeyStore keys`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TestNozzleCastApplication>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val keyPair = app.webPushKeyStore.getOrCreateKeyPair()
            ?: error("Expected WebPushKeyStore to create and persist keypair")
        val payload = """
            {"type":"alert","id":"up-e2e-alert-1","title":"Nozzle Clog Detected","body":"Extruder stalled on layer 18","printerName":"Vic H2C","timeSensitive":true}
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val ciphertext = com.victormanuel.nozzlecast.core.network.WebPushCrypto.encryptAes128Gcm(
            plaintext = payload,
            recipientP256dhBase64Url = keyPair.p256dhBase64Url,
            recipientAuthBase64Url = keyPair.authBase64Url,
        )

        val receiver = UnifiedPushReceiver()
        receiver.onReceive(
            app,
            Intent("org.unifiedpush.android.connector.MESSAGE").apply {
                putExtra("bytesMessage", ciphertext)
            },
        )

        withTimeout(5_000) {
            while (
                app.appStore.state.value.alertHistory.none { it.id == "up-e2e-alert-1" } ||
                Shadows.shadowOf(notificationManager).allNotifications.none {
                    it.extras.getString(Notification.EXTRA_TITLE) == "Nozzle Clog Detected"
                }
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(20)
            }
        }
        assertEquals(
            "Extruder stalled on layer 18",
            app.appStore.state.value.alertHistory.first { it.id == "up-e2e-alert-1" }.body,
        )
    }
}
