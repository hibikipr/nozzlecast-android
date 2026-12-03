package com.victormanuel.nozzlecast.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.storage.CredentialStore
import com.victormanuel.nozzlecast.core.storage.ReadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Hardware-backed encrypted [CredentialStore] using Google Tink (`AES256_GCM` master key in
 * `AndroidKeyStore`) and Jetpack DataStore stored in `noBackupFilesDir`.
 *
 * Intentionally installs no corruption handler and initializes Tink lazily on demand so a locked
 * Keystore / Direct Boot read returns [ReadResult.Unavailable] without crashing or erasing the
 * existing ciphertext file.
 */
class TinkEncryptedCredentialStore(
    private val context: Context,
) : CredentialStore {
    private val initMutex = Mutex()

    @Volatile
    private var aead: Aead? = null

    private val dataStore: DataStore<Map<String, String>> by lazy {
        DataStoreFactory.create(
            serializer = EncryptedCredentialsSerializer { getOrCreateAead() },
            produceFile = { File(context.noBackupFilesDir, CREDENTIALS_FILE_NAME) },
        )
    }

    private suspend fun getOrCreateAead(): Aead {
        aead?.let { return it }
        return initMutex.withLock {
            aead?.let { return it }
            AeadConfig.register()
            val keysetHandle = AndroidKeysetManager.Builder()
                .withSharedPref(context, TINK_KEYSET_NAME, TINK_PREFS_NAME)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
            val resolved = keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            aead = resolved
            resolved
        }
    }

    override suspend fun read(key: String): ReadResult {
        return try {
            val map = dataStore.data.first()
            val value = map[key]
            if (value != null) ReadResult.Found(value) else ReadResult.NotFound
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ReadResult.Unavailable(e)
        }
    }

    override suspend fun set(key: String, value: String): Boolean {
        return try {
            dataStore.updateData { current -> current + (key to value) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    override suspend fun remove(key: String): Boolean {
        return try {
            dataStore.updateData { current -> current - key }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private class EncryptedCredentialsSerializer(
        private val aeadProvider: suspend () -> Aead,
    ) : Serializer<Map<String, String>> {
        override val defaultValue: Map<String, String> = emptyMap()

        override suspend fun readFrom(input: InputStream): Map<String, String> {
            val encrypted = input.readBytes()
            if (encrypted.isEmpty()) return emptyMap()
            val aead = aeadProvider()
            val plaintext = aead.decrypt(encrypted, ASSOCIATED_DATA)
            return NozzleCastJson.decodeFromString(plaintext.decodeToString())
        }

        override suspend fun writeTo(t: Map<String, String>, output: OutputStream) {
            val aead = aeadProvider()
            val plaintext = NozzleCastJson.encodeToString(t).encodeToByteArray()
            val encrypted = aead.encrypt(plaintext, ASSOCIATED_DATA)
            output.write(encrypted)
        }
    }

    companion object {
        private const val CREDENTIALS_FILE_NAME = "nozzlecast_credentials.pb"
        private const val TINK_KEYSET_NAME = "nozzlecast_master_keyset"
        private const val TINK_PREFS_NAME = "nozzlecast_tink_keyset"
        private const val MASTER_KEY_URI = "android-keystore://nozzlecast_master_key"
        private val ASSOCIATED_DATA = "nozzlecast.credentials.v1".encodeToByteArray()
    }
}
