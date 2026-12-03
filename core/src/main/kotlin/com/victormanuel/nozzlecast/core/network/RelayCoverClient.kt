package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.model.PrinterIdNormalizer
import com.victormanuel.nozzlecast.core.storage.RelayConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CancellationException

/**
 * Fetches a printer's sliced plate cover image from the user's `nozzlecast-relay`.
 *
 * The relay queries Bambuddy first and, when Bambuddy has none (e.g., HTTPS-dispatched prints or
 * job names containing `/`), reads the job's 3MF directly from the printer over FTPS.
 */
class RelayCoverClient(
    private val httpClient: HttpClient = defaultHttpClient(),
) {
    sealed interface DisplayCover {
        data class Image(val bytes: ByteArray) : DisplayCover {
            override fun equals(other: Any?): Boolean =
                this === other || (other is Image && bytes.contentEquals(other.bytes))

            override fun hashCode(): Int = bytes.contentHashCode()
        }

        data object Unsupported : DisplayCover
        data object Unavailable : DisplayCover
    }

    suspend fun coverImageData(
        config: RelayConfig?,
        printerName: String,
        maxPixelSize: Int? = null,
    ): ByteArray? {
        if (config == null) return null
        val query = if (maxPixelSize != null) {
            val size = maxPixelSize.toString()
            listOf("width" to size, "height" to size)
        } else {
            emptyList()
        }
        val response = fetch(
            config = config,
            pathSegments = listOf("cover", PrinterIdNormalizer.normalizedId(printerName)),
            query = query,
        ) ?: return null
        return if (response.first == 200) response.second else null
    }

    suspend fun archiveCoverData(
        config: RelayConfig?,
        archiveId: Int,
    ): ByteArray? {
        if (config == null) return null
        val response = fetch(
            config = config,
            pathSegments = listOf("cover", "archive", archiveId.toString()),
            query = emptyList(),
        ) ?: return null
        return if (response.first == 200) response.second else null
    }

    suspend fun displayCoverImageData(
        config: RelayConfig?,
        printerName: String,
        widthPx: Int,
        heightPx: Int,
    ): DisplayCover {
        if (config == null) return DisplayCover.Unavailable
        val query = listOf(
            "bg" to "auto",
            "width" to widthPx.toString(),
            "height" to heightPx.toString(),
        )
        val response = fetch(
            config = config,
            pathSegments = listOf("cover", PrinterIdNormalizer.normalizedId(printerName)),
            query = query,
        ) ?: return DisplayCover.Unavailable

        return when (response.first) {
            200 -> DisplayCover.Image(response.second)
            400 -> DisplayCover.Unsupported
            else -> DisplayCover.Unavailable
        }
    }

    private suspend fun fetch(
        config: RelayConfig,
        pathSegments: List<String>,
        query: List<Pair<String, String>>,
    ): Pair<Int, ByteArray>? {
        val url = runCatching {
            URLBuilder(config.url.trimEnd('/')).apply {
                appendPathSegments(pathSegments)
                for ((k, v) in query) parameters.append(k, v)
            }.buildString()
        }.getOrNull() ?: return null

        return try {
            val response = httpClient.get(url) {
                header(HttpHeaders.Authorization, "Bearer ${config.authSecret}")
            }
            response.status.value to response.bodyAsBytes()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }
    }
}
