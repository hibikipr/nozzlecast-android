package com.victormanuel.nozzlecast

import android.app.Application
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.CredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import com.victormanuel.nozzlecast.core.store.AppStore
import com.victormanuel.nozzlecast.storage.TinkEncryptedCredentialStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NozzleCastApplication : Application() {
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

    val appStore: AppStore by lazy {
        AppStore(
            bambuddyConfigStore = bambuddyConfigStore,
            relayConfigStore = relayConfigStore,
        )
    }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            appStore.initialize()
        }
    }
}
