package com.victormanuel.nozzlecast

import android.app.Application
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.CredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import com.victormanuel.nozzlecast.storage.TinkEncryptedCredentialStore

class NozzleCastApplication : Application() {
    val credentialStore: CredentialStore by lazy {
        TinkEncryptedCredentialStore(applicationContext)
    }

    val bambuddyConfigStore: BambuddyConfigStore by lazy {
        BambuddyConfigStore(credentialStore)
    }

    val relayConfigStore: RelayConfigStore by lazy {
        RelayConfigStore(credentialStore)
    }
}
