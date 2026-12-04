package com.victormanuel.nozzlecast.core.storage

import com.victormanuel.nozzlecast.core.network.WebPushCrypto
import com.victormanuel.nozzlecast.core.network.WebPushKeyPair
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Persists this device's RFC 8291 P-256 ECDH keypair and 16-byte authentication secret inside
 * encrypted [CredentialStore] storage without overwriting existing keys on transient [ReadResult.Unavailable].
 */
class WebPushKeyStore(
    private val credentials: CredentialStore,
) {
    private val mutex = Mutex()

    suspend fun currentKeyPair(): WebPushKeyPair? = mutex.withLock {
        readExistingLocked().keyPair
    }

    suspend fun getOrCreateKeyPair(): WebPushKeyPair? = mutex.withLock {
        val status = readExistingLocked()
        if (status.unavailable) return@withLock null
        status.keyPair?.let { return@withLock it }

        val generated = WebPushCrypto.generateKeyPair()
        val privOk = credentials.set(KEY_PRIVATE_PKCS8, generated.privateKeyPkcs8Base64Url)
        val pubOk = credentials.set(KEY_PUBLIC_P256DH, generated.p256dhBase64Url)
        val authOk = credentials.set(KEY_AUTH_SECRET, generated.authBase64Url)
        if (!privOk || !pubOk || !authOk) return@withLock null
        generated
    }

    private data class ExistingStatus(
        val keyPair: WebPushKeyPair?,
        val unavailable: Boolean,
    )

    private suspend fun readExistingLocked(): ExistingStatus {
        val priv = credentials.read(KEY_PRIVATE_PKCS8)
        val pub = credentials.read(KEY_PUBLIC_P256DH)
        val auth = credentials.read(KEY_AUTH_SECRET)
        val unavailable = priv.isUnavailable || pub.isUnavailable || auth.isUnavailable
        if (unavailable) return ExistingStatus(keyPair = null, unavailable = true)

        val privVal = priv.valueOrNull
        val pubVal = pub.valueOrNull
        val authVal = auth.valueOrNull
        if (!privVal.isNullOrBlank() && !pubVal.isNullOrBlank() && !authVal.isNullOrBlank()) {
            return ExistingStatus(
                keyPair = WebPushKeyPair(
                    privateKeyPkcs8Base64Url = privVal,
                    p256dhBase64Url = pubVal,
                    authBase64Url = authVal,
                ),
                unavailable = false,
            )
        }
        return ExistingStatus(keyPair = null, unavailable = false)
    }

    companion object {
        const val KEY_PRIVATE_PKCS8 = "unifiedpush.privateKeyPkcs8"
        const val KEY_PUBLIC_P256DH = "unifiedpush.publicKeyP256dh"
        const val KEY_AUTH_SECRET = "unifiedpush.authSecret"
    }
}
