package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.storage.RelayConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

class RelayAlertClient(
    private val httpClient: HttpClient = defaultHttpClient(),
) {
    data class Delivery(
        val active: Boolean,
        val pushes: Boolean,
    )

    @Serializable
    private data class StatusResponse(
        val active: Boolean,
        val pushes: Boolean? = null,
    )

    @Serializable
    data class FeedItem(
        val id: Int,
        val receivedAt: String,
        val title: String,
        val body: String,
        val event: String? = null,
        val printer: String? = null,
        val photoID: String? = null,
        val timeSensitive: Boolean? = null,
    )

    @Serializable
    data class Feed(
        val items: List<FeedItem>,
        val latestId: Int,
    )

    @Serializable
    data class MutedAlert(
        val title: String,
        val body: String,
    )

    @Serializable
    private data class SyncMutesBody(
        val token: String,
        val alerts: List<MutedAlert>,
    )

    @Serializable
    private data class UnifiedPushRegisterBody(
        val endpoint: String,
        val deviceKey: String,
        val p256dh: String? = null,
        val auth: String? = null,
    )

    @Serializable
    private data class UnifiedPushUnregisterBody(
        val deviceKey: String,
    )

    suspend fun delivery(config: RelayConfig?): Delivery? {
        if (config == null) return Delivery(active = false, pushes = true)
        val url = buildUrl(config, listOf("alerts", "status")) ?: return null
        return try {
            val response = httpClient.get(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                header(HttpHeaders.CacheControl, "no-cache")
            }
            when (response.status.value) {
                200 -> {
                    val status = runCatching {
                        NozzleCastJson.decodeFromString<StatusResponse>(response.bodyAsText())
                    }.getOrNull() ?: return null
                    Delivery(active = status.active, pushes = status.pushes ?: true)
                }

                404 -> Delivery(active = false, pushes = true)
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun fetchAlerts(
        config: RelayConfig?,
        deviceKey: String,
        after: Int? = null,
    ): Feed {
        if (config == null) throw BambuddyApiException.NotConfigured()
        val query = buildList {
            add("device" to deviceKey)
            if (after != null) add("after" to after.toString())
        }
        val url = buildUrl(config, listOf("alerts"), query) ?: throw BambuddyApiException.NotConfigured()
        val response = httpClient.get(url) {
            header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
            header(HttpHeaders.CacheControl, "no-cache")
        }
        val status = response.status.value
        val body = response.bodyAsText()
        if (status != 200) throw BambuddyApiException.Http(status, body)
        return try {
            NozzleCastJson.decodeFromString<Feed>(body)
        } catch (e: Throwable) {
            throw BambuddyApiException.Decoding(e)
        }
    }

    suspend fun photo(config: RelayConfig?, id: String): ByteArray? {
        if (config == null) return null
        val url = buildUrl(config, listOf("alert-photo", id)) ?: return null
        return try {
            val response = httpClient.get(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
            }
            if (response.status.value == 200) response.bodyAsBytes() else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun syncMutes(
        config: RelayConfig?,
        deviceKey: String,
        mutedAlerts: List<MutedAlert>,
    ): Boolean {
        if (config == null) return false
        val url = buildUrl(config, listOf("muted-alerts")) ?: return false
        return try {
            val response = httpClient.put(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                contentType(ContentType.Application.Json)
                setBody(NozzleCastJson.encodeToString(SyncMutesBody(token = deviceKey, alerts = mutedAlerts)))
            }
            response.status.value == 200
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun registerUnifiedPush(
        config: RelayConfig?,
        endpoint: String,
        deviceKey: String,
        p256dh: String? = null,
        auth: String? = null,
    ): Boolean {
        if (config == null || endpoint.isBlank() || deviceKey.isBlank()) return false
        val url = buildUrl(config, listOf("unifiedpush", "register")) ?: return false
        return try {
            val response = httpClient.post(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                contentType(ContentType.Application.Json)
                setBody(
                    NozzleCastJson.encodeToString(
                        UnifiedPushRegisterBody(
                            endpoint = endpoint,
                            deviceKey = deviceKey,
                            p256dh = p256dh,
                            auth = auth,
                        ),
                    ),
                )
            }
            response.status.value in 200..299
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun unregisterUnifiedPush(
        config: RelayConfig?,
        deviceKey: String,
    ): Boolean {
        if (config == null || deviceKey.isBlank()) return false
        val url = buildUrl(config, listOf("unifiedpush", "register")) ?: return false
        return try {
            val response = httpClient.delete(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
                contentType(ContentType.Application.Json)
                setBody(
                    NozzleCastJson.encodeToString(
                        UnifiedPushUnregisterBody(deviceKey = deviceKey),
                    ),
                )
            }
            response.status.value in 200..299 || response.status.value == 404
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun buildUrl(
        config: RelayConfig,
        pathSegments: List<String>,
        query: List<Pair<String, String>> = emptyList(),
    ): String? = runCatching {
        URLBuilder(config.url.trimEnd('/')).apply {
            appendPathSegments(pathSegments)
            for ((k, v) in query) parameters.append(k, v)
        }.buildString()
    }.getOrNull()

    companion object {
        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
        }
    }
}
