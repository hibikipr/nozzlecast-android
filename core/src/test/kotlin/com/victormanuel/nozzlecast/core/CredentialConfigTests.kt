package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.InMemoryCredentialStore
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CredentialConfigTests {
    @Test
    fun `BambuddyConfigStore normalizes server URLs`() {
        assertEquals("https://bambuddy.example.com", BambuddyConfigStore.normalizedServerUrl("bambuddy.example.com/"))
        assertEquals("http://192.168.1.50:8000", BambuddyConfigStore.normalizedServerUrl("http://192.168.1.50:8000///"))
        assertNull(BambuddyConfigStore.normalizedServerUrl("   "))
        assertNull(BambuddyConfigStore.normalizedServerUrl("ftp://bambuddy.example.com"))
    }

    @Test
    fun `BambuddyConfigStore preserves credentials across temporary Unavailable and heals on retry`() = runTest {
        val creds = InMemoryCredentialStore(
            mapOf(
                BambuddyConfigStore.KEY_SERVER_URL to "https://bambuddy.local",
                BambuddyConfigStore.KEY_API_KEY to "bb_secret_1234",
            ),
        )
        creds.simulatedReadUnavailable = IllegalStateException("Keystore locked")

        val store = BambuddyConfigStore(creds)
        val blocked = store.load()
        assertTrue(blocked.storageWasUnavailable)
        assertFalse(blocked.isConfigured)

        // Device unlocks: Keystore becomes readable again and nothing was overwritten.
        creds.simulatedReadUnavailable = null
        val recovered = store.reloadIfStorageWasUnavailable()
        assertFalse(recovered.storageWasUnavailable)
        assertTrue(recovered.isConfigured)
        assertEquals("https://bambuddy.local", recovered.normalizedServerUrl)
        assertEquals("••••••••1234", recovered.maskedApiKey)
    }

    @Test
    fun `RelayConfigStore validates, saves, and recovers from Unavailable`() = runTest {
        assertNull(RelayConfigStore.validatedUrl("relay.example.com")) // requires explicit scheme
        assertEquals("https://relay.example.com", RelayConfigStore.validatedUrl("https://relay.example.com/"))

        val creds = InMemoryCredentialStore()
        val store = RelayConfigStore(creds)
        val saved = store.save("https://relay.example.com/", "top-secret")
        assertEquals("https://relay.example.com", saved.url)
        assertEquals("top-secret", saved.authSecret)

        creds.simulatedReadUnavailable = IllegalStateException("Locked")
        val blocked = store.load()
        assertTrue(blocked.storageWasUnavailable)
        assertNull(blocked.config)

        creds.simulatedReadUnavailable = null
        val recovered = store.reloadIfStorageWasUnavailable()
        assertFalse(recovered.storageWasUnavailable)
        assertNotNull(recovered.config)
        assertEquals("https://relay.example.com", recovered.config?.url)
    }
}
