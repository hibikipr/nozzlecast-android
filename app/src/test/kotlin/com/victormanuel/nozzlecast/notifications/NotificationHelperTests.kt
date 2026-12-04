package com.victormanuel.nozzlecast.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.victormanuel.nozzlecast.core.model.AlertHistoryEntry
import com.victormanuel.nozzlecast.core.model.LivePrintNotificationData
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationHelperTests {
    private lateinit var app: Application
    private lateinit var notificationManager: NotificationManager
    private lateinit var helper: NotificationHelper

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(notificationManager).setNotificationsEnabled(true)
        notificationManager.cancelAll()
        helper = NotificationHelper(app)
    }

    @Test
    fun `ensureChannels configures alerts urgent and non-min silent live print channels`() {
        helper.ensureChannels()

        val alerts = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_ALERTS)
        val urgent = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_ALERTS_URGENT)
        val live = notificationManager.getNotificationChannel(NotificationHelper.CHANNEL_LIVE_PRINTS)

        assertNotNull(alerts)
        assertNotNull(urgent)
        assertNotNull(live)

        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, alerts.importance)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, urgent.importance)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, live.importance)
        assertFalse(live.canShowBadge())
        assertFalse(live.shouldVibrate())
    }

    @Test
    fun `postAlerts routes urgency caps batch at five with summary and attaches deep link`() = runTest {
        val entries = (1..7).map { index ->
            AlertHistoryEntry(
                id = "alert-$index",
                title = "Alert $index",
                body = "Body $index",
                receivedAtEpochMs = 1_700_000_000_000L + index,
                printerName = "Vic H2C",
                timeSensitive = index == 7,
                hasPhoto = false,
            )
        }

        helper.postAlerts(entries)

        val posted = Shadows.shadowOf(notificationManager).allNotifications
        // 5 individual alerts (takeLast(5)) + 1 summary notification
        assertEquals(6, posted.size)

        val urgentNote = posted.firstOrNull {
            it.extras.getString(Notification.EXTRA_TITLE) == "Alert 7"
        }
        assertNotNull(urgentNote)
        assertEquals(NotificationHelper.CHANNEL_ALERTS_URGENT, urgentNote!!.channelId)
        val pendingIntent = Shadows.shadowOf(urgentNote.contentIntent).savedIntent
        assertEquals(
            NotificationHelper.ROUTE_NOTIFICATIONS,
            pendingIntent.getStringExtra(NotificationHelper.EXTRA_OPEN_ROUTE),
        )

        val summaryNote = posted.firstOrNull {
            it.extras.getString(Notification.EXTRA_TITLE) == "More printer alerts"
        }
        assertNotNull(summaryNote)
        assertEquals(NotificationHelper.CHANNEL_ALERTS, summaryNote!!.channelId)
    }

    @Test
    fun `postAlerts skips posting when notifications disabled`() = runTest {
        Shadows.shadowOf(notificationManager).setNotificationsEnabled(false)
        helper.postAlerts(
            listOf(
                AlertHistoryEntry(
                    id = "disabled-1",
                    title = "Should Not Appear",
                    body = "Body",
                    receivedAtEpochMs = 1_700_000_000_000L,
                ),
            ),
        )
        assertEquals(0, Shadows.shadowOf(notificationManager).allNotifications.size)
    }

    @Test
    fun `postOrUpdateLivePrint and cancelLivePrint manage ongoing progress notification`() {
        val posted = helper.postOrUpdateLivePrint(
            LivePrintNotificationData(
                printerId = "vic-h2c",
                printerName = "Vic H2C",
                state = "PRINTING",
                jobName = "Gridfinity Box",
                progressPercent = 64,
                currentLayer = 32,
                totalLayers = 50,
                remainingMinutes = 75,
                hmsCount = 1,
                hmsSeverity = "warning",
            ),
        )

        assertTrue(posted)
        assertTrue(helper.hasActiveLivePrint("vic-h2c"))

        val active = Shadows.shadowOf(notificationManager).allNotifications
        assertEquals(1, active.size)
        val note = active.single()
        assertEquals(NotificationHelper.CHANNEL_LIVE_PRINTS, note.channelId)
        assertTrue((note.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals("Vic H2C · Printing · 1 HMS", note.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Gridfinity Box · 64% · Layer 32/50 · 1h 15m left", note.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(64, note.extras.getInt(NotificationCompat.EXTRA_PROGRESS))

        val deepLinkIntent = Shadows.shadowOf(note.contentIntent).savedIntent
        assertEquals("vic-h2c", deepLinkIntent.getStringExtra(NotificationHelper.EXTRA_OPEN_PRINTER_ID))

        helper.cancelLivePrint("vic-h2c")
        assertFalse(helper.hasActiveLivePrint("vic-h2c"))
        assertEquals(0, Shadows.shadowOf(notificationManager).allNotifications.size)
    }

    @Test
    fun `postPrintFinished routes FAILED to urgent channel and COMPLETED to default channel`() {
        helper.postPrintFinished(
            printerId = "p1",
            printerName = "Vic H2C",
            state = "FAILED",
            jobName = "Part A",
        )
        helper.postPrintFinished(
            printerId = "p2",
            printerName = "Vic P1S",
            state = "COMPLETED",
            jobName = "Part B",
        )

        val notes = Shadows.shadowOf(notificationManager).allNotifications
        val failedNote = notes.first { it.extras.getString(Notification.EXTRA_TITLE) == "Vic H2C · Failed" }
        val completedNote = notes.first { it.extras.getString(Notification.EXTRA_TITLE) == "Vic P1S · Completed" }

        assertEquals(NotificationHelper.CHANNEL_ALERTS_URGENT, failedNote.channelId)
        assertEquals(NotificationHelper.CHANNEL_ALERTS, completedNote.channelId)
        assertEquals(
            "p1",
            Shadows.shadowOf(failedNote.contentIntent).savedIntent.getStringExtra(NotificationHelper.EXTRA_OPEN_PRINTER_ID),
        )
    }
}
