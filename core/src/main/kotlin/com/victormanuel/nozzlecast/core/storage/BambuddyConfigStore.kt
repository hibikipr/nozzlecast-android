package com.victormanuel.nozzlecast.core.storage

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.Locale

data class BambuddyConfigState(
    val serverUrlString: String = "",
    val apiKey: String = "",
    val storageWasUnavailable: Boolean = false,
) {
    val normalizedServerUrl: String?
        get() = BambuddyConfigStore.normalizedServerUrl(serverUrlString)

    val isConfigured: Boolean
        get() = normalizedServerUrl != null && apiKey.trim().isNotEmpty()

    val maskedApiKey: String
        get() = when {
            apiKey.isEmpty() -> ""
            apiKey.length <= 4 -> "••••"
            else -> "••••••••" + apiKey.takeLast(4)
        }
}

class BambuddyConfigStore(
    private val credentials: CredentialStore,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(BambuddyConfigState())
    val state: StateFlow<BambuddyConfigState> = _state.asStateFlow()

    suspend fun load(): BambuddyConfigState = mutex.withLock {
        loadLocked()
    }

    /**
     * Re-reads credentials only if the previous read was blocked ([ReadResult.Unavailable]) rather
     * than empty, so a process launched before device unlock heals on foreground without
     * overwriting stored credentials.
     */
    suspend fun reloadIfStorageWasUnavailable(): BambuddyConfigState = mutex.withLock {
        if (!_state.value.storageWasUnavailable) return _state.value
        loadLocked()
    }

    private suspend fun loadLocked(): BambuddyConfigState {
        val serverResult = credentials.read(KEY_SERVER_URL)
        val apiKeyResult = credentials.read(KEY_API_KEY)
        val unavailable = serverResult.isUnavailable || apiKeyResult.isUnavailable

        val next = BambuddyConfigState(
            serverUrlString = serverResult.valueOrNull.orEmpty(),
            apiKey = apiKeyResult.valueOrNull.orEmpty(),
            storageWasUnavailable = unavailable,
        )
        _state.value = next
        return next
    }

    suspend fun save(serverUrl: String, apiKey: String): Boolean = mutex.withLock {
        val trimmedKey = apiKey.trim()
        val serverSaved = credentials.set(KEY_SERVER_URL, serverUrl.trim())
        val keySaved = credentials.set(KEY_API_KEY, trimmedKey)
        if (!serverSaved || !keySaved) return false

        _state.value = BambuddyConfigState(
            serverUrlString = serverUrl.trim(),
            apiKey = trimmedKey,
            storageWasUnavailable = false,
        )
        true
    }

    suspend fun clear(): Boolean = mutex.withLock {
        val serverRemoved = credentials.remove(KEY_SERVER_URL)
        val keyRemoved = credentials.remove(KEY_API_KEY)
        if (!serverRemoved || !keyRemoved) return false

        _state.value = BambuddyConfigState()
        true
    }

    companion object {
        const val KEY_SERVER_URL = "bambuddy.serverURL"
        const val KEY_API_KEY = "bambuddy.apiKey"

        fun normalizedServerUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            var candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            while (candidate.endsWith("/")) {
                candidate = candidate.dropLast(1)
            }
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
            val rebuilt = URI(
                scheme,
                uri.userInfo,
                host,
                uri.port,
                uri.rawPath?.takeIf { it.isNotEmpty() },
                uri.rawQuery,
                uri.rawFragment,
            )
            return rebuilt.toASCIIString().trimEnd('/')
        }
    }
}
