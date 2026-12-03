package com.victormanuel.nozzlecast.core.storage

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Result of reading a secret from [CredentialStore].
 *
 * Distinguishing [NotFound] from [Unavailable] prevents transient keystore/locked-device errors
 * (for example, a background wake before first unlock) from looking like "not configured" and
 * causing callers to overwrite or clear valid credentials.
 */
sealed interface ReadResult {
    data class Found(val value: String) : ReadResult
    data object NotFound : ReadResult
    data class Unavailable(val cause: Throwable? = null) : ReadResult

    val valueOrNull: String?
        get() = (this as? Found)?.value

    val isUnavailable: Boolean
        get() = this is Unavailable
}

interface CredentialStore {
    suspend fun read(key: String): ReadResult
    suspend fun set(key: String, value: String): Boolean
    suspend fun remove(key: String): Boolean
}

/**
 * Thread-safe in-memory [CredentialStore] for unit tests, with optional simulated availability
 * failures to verify locked/unavailable behavior.
 */
class InMemoryCredentialStore(
    initialValues: Map<String, String> = emptyMap(),
) : CredentialStore {
    private val mutex = Mutex()
    private val values = initialValues.toMutableMap()

    @Volatile
    var simulatedReadUnavailable: Throwable? = null

    @Volatile
    var simulatedWriteFailure: Boolean = false

    override suspend fun read(key: String): ReadResult = mutex.withLock {
        simulatedReadUnavailable?.let { return ReadResult.Unavailable(it) }
        val v = values[key]
        if (v != null) ReadResult.Found(v) else ReadResult.NotFound
    }

    override suspend fun set(key: String, value: String): Boolean = mutex.withLock {
        if (simulatedWriteFailure) return false
        values[key] = value
        true
    }

    override suspend fun remove(key: String): Boolean = mutex.withLock {
        if (simulatedWriteFailure) return false
        values.remove(key)
        true
    }
}
