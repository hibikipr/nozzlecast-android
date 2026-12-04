package com.victormanuel.nozzlecast.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object UnifiedPushManager {
    private const val ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER"
    private const val ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER"

    private const val EXTRA_APPLICATION = "application"
    private const val EXTRA_TOKEN = "token"
    private const val EXTRA_MESSAGE = "message"
    private const val EXTRA_PENDING_INTENT = "pi"

    data class DistributorInfo(
        val packageName: String,
        val label: String,
    )

    fun installedDistributors(context: Context): List<DistributorInfo> {
        val pm = context.packageManager
        val intent = Intent(ACTION_REGISTER)
        val receivers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryBroadcastReceivers(intent, 0)
        }
        return receivers
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm).toString().ifBlank { pkg }
                DistributorInfo(packageName = pkg, label = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun register(
        context: Context,
        distributorPackage: String,
        instance: String = DEFAULT_INSTANCE,
    ) {
        val appContext = context.applicationContext
        val verificationPi = PendingIntent.getBroadcast(
            appContext,
            0,
            Intent(appContext, UnifiedPushReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val intent = Intent(ACTION_REGISTER).apply {
            `package` = distributorPackage
            putExtra(EXTRA_APPLICATION, appContext.packageName)
            putExtra(EXTRA_TOKEN, instance)
            putExtra(EXTRA_MESSAGE, DEFAULT_MESSAGE)
            putExtra(EXTRA_PENDING_INTENT, verificationPi)
        }
        appContext.sendBroadcast(intent)
    }

    fun unregister(
        context: Context,
        distributorPackage: String?,
        instance: String = DEFAULT_INSTANCE,
    ) {
        val appContext = context.applicationContext
        val intent = Intent(ACTION_UNREGISTER).apply {
            if (!distributorPackage.isNullOrBlank()) {
                `package` = distributorPackage
            }
            putExtra(EXTRA_TOKEN, instance)
        }
        appContext.sendBroadcast(intent)
    }

    const val DEFAULT_INSTANCE = "default"
    private const val DEFAULT_MESSAGE = "default"
}
