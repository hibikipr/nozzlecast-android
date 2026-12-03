package com.victormanuel.nozzlecast.core.storage

import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale

@Serializable
data class RelayConfig(
    val url: String,
    val authSecret: String,
)

data class RelayConfigState(
    val config: RelayConfig? = null,
    val storageWasUnavailable: Boolean = false,
) {
    val isConfigured: Boolean
        get() = config != null
}

sealed class RelayConfigException(message: String) : Exception(message) {
    class InvalidUrl : RelayConfigException("Enter a valid relay URL, e.g. https://relay.example.com.")
    class EmptySecret : RelayConfigException("Enter the relay's registration secret.")
    class StorageWriteFailed : RelayConfigException("Couldn't save the relay connection to encrypted storage.")
}

class RelayConfigStore(
    private val credentials: CredentialStore,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(RelayConfigState())
    val state: StateFlow<RelayConfigState> = _state.asStateFlow()

    suspend fun load(): RelayConfigState = mutex.withLock {
        loadLocked()
    }

    suspend fun reloadIfStorageWasUnavailable(): RelayConfigState = mutex.withLock {
        if (!_state.value.storageWasUnavailable) return _state.value
        loadLocked()
    }

    private suspend fun loadLocked(): RelayConfigState {
        val next = when (val result = credentials.read(KEY_RELAY_CONFIG)) {
            is ReadResult.Found -> {
                val parsed = runCatching {
                    NozzleCastJson.decodeFromString<RelayConfig>(result.value)
                }.getOrNull()
                RelayConfigState(config = parsed, storageWasUnavailable = false)
            }

            ReadResult.NotFound -> RelayConfigState(config = null, storageWasUnavailable = false)
            is ReadResult.Unavailable -> RelayConfigState(config = null, storageWasUnavailable = true)
        }
        _state.value = next
        return next
    }

    suspend fun save(urlString: String, authSecret: String): RelayConfig = mutex.withLock {
        val validated = validatedUrl(urlString) ?: throw RelayConfigException.InvalidUrl()
        val trimmedSecret = authSecret.trim()
        if (trimmedSecret.isEmpty()) throw RelayConfigException.EmptySecret()

        val config = RelayConfig(url = validated, authSecret = trimmedSecret)
        val encoded = NozzleCastJson.encodeToString(config)
        if (!credentials.set(KEY_RELAY_CONFIG, encoded)) {
            throw RelayConfigException.StorageWriteFailed()
        }
        _state.value = RelayConfigState(config = config, storageWasUnavailable = false)
        config
    }

    suspend fun clear(): Boolean = mutex.withLock {
        val removed = credentials.remove(KEY_RELAY_CONFIG)
        if (!removed) return false
        _state.value = RelayConfigState(config = null, storageWasUnavailable = false)
        true
    }

    companion object {
        const val KEY_RELAY_CONFIG = "relay-config"

        fun validatedUrl(raw: String): String? {
            var trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            while (trimmed.endsWith("/")) {
                trimmed = trimmed.dropLast(1)
            }
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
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
