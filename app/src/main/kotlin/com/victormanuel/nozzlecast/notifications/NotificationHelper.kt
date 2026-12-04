package com.victormanuel.nozzlecast.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.victormanuel.nozzlecast.MainActivity
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.AlertHistoryEntry
import com.victormanuel.nozzlecast.core.model.LivePrintNotificationData
import com.victormanuel.nozzlecast.core.model.PrinterIdNormalizer
import com.victormanuel.nozzlecast.ui.theme.formatDurationMinutesLeft
import com.victormanuel.nozzlecast.ui.theme.localizedJobStateLabel
import java.util.concurrent.ConcurrentHashMap

class NotificationHelper(context: Context) {
    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val activeLivePrintIds = ConcurrentHashMap.newKeySet<String>()

    fun ensureChannels() {
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            appContext.getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = appContext.getString(R.string.channel_alerts_desc)
        }

        val urgent = NotificationChannel(
            CHANNEL_ALERTS_URGENT,
            appContext.getString(R.string.channel_alerts_urgent_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = appContext.getString(R.string.channel_alerts_urgent_desc)
        }

        // Must not be IMPORTANCE_MIN so Android 16 can promote Ongoing Live Updates.
        val livePrints = NotificationChannel(
            CHANNEL_LIVE_PRINTS,
            appContext.getString(R.string.channel_live_prints_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = appContext.getString(R.string.channel_live_prints_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        notificationManager.createNotificationChannels(listOf(alerts, urgent, livePrints))
    }

    fun canPostNotifications(): Boolean {
        if (!notificationManager.areNotificationsEnabled()) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canPostPromotedNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= 36) {
            notificationManager.canPostPromotedNotifications()
        } else {
            false
        }
    }

    suspend fun postAlerts(
        alerts: List<AlertHistoryEntry>,
        photoLoader: suspend (String) -> ByteArray? = { null },
    ) {
        if (alerts.isEmpty() || !canPostNotifications()) return
        ensureChannels()

        val shown = alerts.takeLast(MAX_NOTIFICATIONS_PER_CHECK)
        for (alert in shown) {
            val channel = if (alert.timeSensitive) CHANNEL_ALERTS_URGENT else CHANNEL_ALERTS
            val builder = NotificationCompat.Builder(appContext, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(alert.title)
                .setContentText(alert.body)
                .setAutoCancel(true)
                .setContentIntent(routePendingIntent(ROUTE_NOTIFICATIONS, alert.id.hashCode()))
                .setPriority(
                    if (alert.timeSensitive) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT,
                )

            alert.printerName?.takeIf { it.isNotBlank() }?.let { builder.setSubText(it) }

            val photoBytes = if (alert.hasPhoto) photoLoader(alert.id) else null
            val bitmap = photoBytes?.let(::decodeBitmap)
            if (bitmap != null) {
                builder
                    .setLargeIcon(bitmap)
                    .setStyle(
                        NotificationCompat.BigPictureStyle()
                            .bigPicture(bitmap)
                            .bigLargeIcon(null as Bitmap?)
                            .setSummaryText(alert.body),
                    )
            } else {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            }

            notificationManager.notify(alertNotificationId(alert.id), builder.build())
        }

        val skipped = alerts.size - shown.size
        if (skipped > 0) {
            val summary = NotificationCompat.Builder(appContext, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(appContext.getString(R.string.notification_more_alerts_title))
                .setContentText(
                    appContext.resources.getQuantityString(
                        R.plurals.notification_more_alerts_body,
                        skipped,
                        skipped,
                    ),
                )
                .setAutoCancel(true)
                .setContentIntent(routePendingIntent(ROUTE_NOTIFICATIONS, 991))
                .build()
            notificationManager.notify(ALERT_SUMMARY_NOTIFICATION_ID, summary)
        }
    }

    fun postOrUpdateLivePrint(data: LivePrintNotificationData): Boolean {
        if (!canPostNotifications()) return false
        ensureChannels()
        activeLivePrintIds.add(data.printerId)

        val progress = data.progressPercent.coerceIn(0, 100)
        val notificationId = livePrintNotificationId(data.printerId)
        val coverBitmap = data.coverImageBytes?.let(::decodeBitmap)

        if (Build.VERSION.SDK_INT >= 36) {
            postLivePrintApi36(
                notificationId = notificationId,
                data = data,
                progress = progress,
                coverBitmap = coverBitmap,
            )
        } else {
            postLivePrintCompat(
                notificationId = notificationId,
                data = data,
                progress = progress,
                coverBitmap = coverBitmap,
            )
        }
        return true
    }

    @RequiresApi(36)
    private fun postLivePrintApi36(
        notificationId: Int,
        data: LivePrintNotificationData,
        progress: Int,
        coverBitmap: Bitmap?,
    ) {
        val segmentColor = when {
            data.state.equals("Paused", ignoreCase = true) ||
                data.state.equals("PAUSED", ignoreCase = true) -> COLOR_WARNING

            data.hmsSeverity.equals("error", ignoreCase = true) -> COLOR_ERROR
            else -> COLOR_ACCENT
        }

        val progressStyle = Notification.ProgressStyle()
            .setProgress(progress)
            .setStyledByProgress(true)
            .addProgressSegment(
                Notification.ProgressStyle.Segment(100)
                    .setColor(segmentColor),
            )

        val extras = Bundle().apply {
            putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        }

        val builder = Notification.Builder(appContext, CHANNEL_LIVE_PRINTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(liveTitle(data))
            .setContentText(liveContentText(data, progress))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setShortCriticalText(appContext.getString(R.string.notification_percent, progress))
            .setStyle(progressStyle)
            .addExtras(extras)
            .setContentIntent(printerPendingIntent(data.printerId, notificationId))

        if (coverBitmap != null) {
            builder.setLargeIcon(coverBitmap)
        }

        notificationManager.notify(notificationId, builder.build())
    }

    private fun postLivePrintCompat(
        notificationId: Int,
        data: LivePrintNotificationData,
        progress: Int,
        coverBitmap: Bitmap?,
    ) {
        val builder = NotificationCompat.Builder(appContext, CHANNEL_LIVE_PRINTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(liveTitle(data))
            .setContentText(liveContentText(data, progress))
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(printerPendingIntent(data.printerId, notificationId))

        if (coverBitmap != null) {
            builder.setLargeIcon(coverBitmap)
        }

        notificationManager.notify(notificationId, builder.build())
    }

    fun cancelLivePrint(printerId: String) {
        activeLivePrintIds.remove(printerId)
        notificationManager.cancel(livePrintNotificationId(printerId))
    }

    fun hasActiveLivePrint(printerId: String): Boolean = activeLivePrintIds.contains(printerId)

    fun postPrintFinished(
        printerId: String,
        printerName: String,
        state: String,
        jobName: String?,
    ) {
        if (!canPostNotifications()) return
        ensureChannels()
        val isFailure = state.equals("FAILED", ignoreCase = true)
        val channel = if (isFailure) CHANNEL_ALERTS_URGENT else CHANNEL_ALERTS
        val stateLabel = localizedJobStateLabel(appContext, state)
        val title = appContext.getString(R.string.notification_live_title, printerName, stateLabel)
        val body = jobName?.takeIf { it.isNotBlank() }
            ?: appContext.getString(R.string.notification_print_job_updated)
        val notification = NotificationCompat.Builder(appContext, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(printerPendingIntent(printerId, ("end-$printerId").hashCode()))
            .build()
        notificationManager.notify(alertNotificationId("end-$printerId"), notification)
    }

    private fun liveTitle(data: LivePrintNotificationData): String {
        val stateLabel = localizedJobStateLabel(appContext, data.state)
        return if (data.hmsCount > 0) {
            appContext.getString(
                R.string.notification_live_title_hms,
                data.printerName,
                stateLabel,
                data.hmsCount,
            )
        } else {
            appContext.getString(R.string.notification_live_title, data.printerName, stateLabel)
        }
    }

    private fun liveContentText(data: LivePrintNotificationData, progress: Int): String {
        val parts = mutableListOf<String>()
        data.jobName?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        parts.add(appContext.getString(R.string.notification_percent, progress))
        val currentLayer = data.currentLayer
        val totalLayers = data.totalLayers
        if (currentLayer != null && totalLayers != null && totalLayers > 0) {
            parts.add(appContext.getString(R.string.notification_layer_progress, currentLayer, totalLayers))
        }
        data.remainingMinutes?.let { mins ->
            parts.add(formatDurationMinutesLeft(appContext, mins))
        }
        return parts.joinToString(" · ")
    }

    private fun routePendingIntent(route: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, route)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun printerPendingIntent(printerId: String, requestCode: Int): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PRINTER_ID, printerId)
        }
        return PendingIntent.getActivity(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun livePrintNotificationId(printerId: String): Int {
        val normalized = PrinterIdNormalizer.normalizedId(printerId).ifBlank { printerId }
        return LIVE_PRINT_ID_BASE + (normalized.hashCode() and 0x7FFF)
    }

    private fun alertNotificationId(entryId: String): Int =
        ALERT_ID_BASE + (entryId.hashCode() and 0x7FFF)

    private fun decodeBitmap(bytes: ByteArray): Bitmap? =
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()

    companion object {
        const val CHANNEL_ALERTS = "nozzlecast_alerts"
        const val CHANNEL_ALERTS_URGENT = "nozzlecast_alerts_urgent"
        const val CHANNEL_LIVE_PRINTS = "nozzlecast_live_prints"

        const val EXTRA_OPEN_ROUTE = "nozzlecast.open_route"
        const val EXTRA_OPEN_PRINTER_ID = "nozzlecast.open_printer_id"
        const val ROUTE_NOTIFICATIONS = "notifications"

        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
        private const val MAX_NOTIFICATIONS_PER_CHECK = 5
        private const val LIVE_PRINT_ID_BASE = 20_000
        private const val ALERT_ID_BASE = 10_000
        private const val ALERT_SUMMARY_NOTIFICATION_ID = 9_999

        private const val COLOR_ACCENT = 0xFF4F7FE0.toInt()
        private const val COLOR_WARNING = 0xFFF59E0B.toInt()
        private const val COLOR_ERROR = 0xFFEF4444.toInt()
    }
}
