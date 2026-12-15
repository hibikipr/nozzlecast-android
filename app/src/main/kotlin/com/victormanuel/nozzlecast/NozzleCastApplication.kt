package com.victormanuel.nozzlecast

import android.app.Application
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
import com.victormanuel.nozzlecast.core.scan.FilamentLookupService
import com.victormanuel.nozzlecast.core.scan.OfdClient
import com.victormanuel.nozzlecast.core.scan.SpoolmanDbCommunityClient
import com.victormanuel.nozzlecast.core.storage.AlertPersistence
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.CredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import com.victormanuel.nozzlecast.core.storage.WebPushKeyStore
import com.victormanuel.nozzlecast.core.store.AlertSyncEngine
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.notifications.AlertSyncWorker
import com.victormanuel.nozzlecast.notifications.NotificationHelper
import com.victormanuel.nozzlecast.storage.CardLayoutPreferences
import com.victormanuel.nozzlecast.storage.ScanModePreferences
import com.victormanuel.nozzlecast.storage.WeightUnitPreferences
import com.victormanuel.nozzlecast.storage.FileAlertPersistence
import com.victormanuel.nozzlecast.storage.FileLookupCacheStorage
import com.victormanuel.nozzlecast.storage.TinkEncryptedCredentialStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

open class NozzleCastApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val credentialStore: CredentialStore by lazy {
        TinkEncryptedCredentialStore(applicationContext)
    }

    val bambuddyConfigStore: BambuddyConfigStore by lazy {
        BambuddyConfigStore(credentialStore)
    }

    val relayConfigStore: RelayConfigStore by lazy {
        RelayConfigStore(credentialStore)
    }

    val hmsCodeLookup: HmsCodeLookup by lazy {
        HmsCodeLookup()
    }

    val cardLayoutPreferences: CardLayoutPreferences by lazy {
        CardLayoutPreferences(applicationContext)
    }

    val weightUnitPreferences: WeightUnitPreferences by lazy {
        WeightUnitPreferences(applicationContext)
    }

    val scanModePreferences: ScanModePreferences by lazy {
        ScanModePreferences(applicationContext)
    }

    val lookupCacheStorage: FileLookupCacheStorage by lazy {
        FileLookupCacheStorage(applicationContext)
    }

    val filamentLookupService: FilamentLookupService by lazy {
        FilamentLookupService(
            ofdClient = OfdClient(cacheStorage = lookupCacheStorage),
            spoolmanDbClient = SpoolmanDbCommunityClient(cacheStorage = lookupCacheStorage),
        )
    }

    val alertPersistence: AlertPersistence by lazy {
        FileAlertPersistence(applicationContext)
    }

    val notificationHelper: NotificationHelper by lazy {
        NotificationHelper(applicationContext)
    }

    val webPushKeyStore: WebPushKeyStore by lazy {
        WebPushKeyStore(credentialStore)
    }

    val alertSyncEngine: AlertSyncEngine by lazy {
        AlertSyncEngine(
            persistence = alertPersistence,
            relayAlertClient = RelayAlertClient(),
            relayCoverClient = RelayCoverClient(),
        )
    }

    val appStore: AppStore by lazy {
        AppStore(
            bambuddyConfigStore = bambuddyConfigStore,
            relayConfigStore = relayConfigStore,
            alertSyncEngine = alertSyncEngine,
            webPushKeyStore = webPushKeyStore,
        ).apply {
            onNewAlerts = { alerts ->
                applicationScope.launch {
                    notificationHelper.postAlerts(
                        alerts = alerts,
                        photoLoader = { entryId -> loadAlertPhoto(entryId) },
                    )
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannels()
        applicationScope.launch {
            appStore.initialize()
        }
        applicationScope.launch {
            appStore.state
                .map { state ->
                    bambuddyConfigStore.state.value.isConfigured && state.unifiedPushEndpoint == null
                }
                .distinctUntilChanged()
                .collect { shouldSync ->
                    AlertSyncWorker.scheduleOrCancel(this@NozzleCastApplication, shouldSync)
                }
        }
    }
}
