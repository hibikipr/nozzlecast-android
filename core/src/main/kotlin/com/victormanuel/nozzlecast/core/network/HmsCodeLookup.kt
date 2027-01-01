package com.victormanuel.nozzlecast.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

class HmsCodeLookup(
    private val httpClient: HttpClient = defaultHttpClient(),
) {
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, String?>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<FetchOutcome>>()

    private data class FetchOutcome(
        val description: String?,
        val shouldCache: Boolean,
    )

    suspend fun description(dashedCode: String): String? {
        val existingDeferred: CompletableDeferred<FetchOutcome>?
        val ownedDeferred: CompletableDeferred<FetchOutcome>?

        mutex.withLock {
            if (cache.containsKey(dashedCode)) return cache[dashedCode]
            val running = inFlight[dashedCode]
            if (running != null) {
                existingDeferred = running
                ownedDeferred = null
            } else {
                val created = CompletableDeferred<FetchOutcome>()
                inFlight[dashedCode] = created
                existingDeferred = null
                ownedDeferred = created
            }
        }

        if (existingDeferred != null) {
            return existingDeferred.await().description
        }

        val outcome = try {
            fetchDescription(dashedCode)
        } catch (e: CancellationException) {
            mutex.withLock { inFlight.remove(dashedCode) }
            ownedDeferred!!.cancel(e)
            throw e
        }

        mutex.withLock {
            inFlight.remove(dashedCode)
            if (outcome.shouldCache) {
                cache[dashedCode] = outcome.description
            }
        }
        ownedDeferred!!.complete(outcome)
        return outcome.description
    }

    private suspend fun fetchDescription(code: String): FetchOutcome {
        val url = wikiUrl(code)
        val response = try {
            httpClient.get(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return FetchOutcome(description = null, shouldCache = false)
        }

        val status = response.status.value
        if (status == 404 || status == 410) {
            return FetchOutcome(description = null, shouldCache = true)
        }
        if (status !in 200..299) {
            return FetchOutcome(description = null, shouldCache = false)
        }

        val html = response.bodyAsText()
        val description = extractTitle(html)?.let { stripWikiTitleChrome(it, code) }
        return FetchOutcome(description = description, shouldCache = true)
    }

    companion object {
        private val TITLE_OPEN_REGEX = Regex("""<title[^>]*>""", RegexOption.IGNORE_CASE)
        private val ENTITY_REGEX = Regex("""&(?:amp|lt|gt|quot|apos|nbsp|#39|#x27);""", RegexOption.IGNORE_CASE)
        private val CODE_404_REGEX = Regex("""\b404\b""")
        private val ENTITIES = mapOf(
            "&amp;" to "&",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&#39;" to "'",
            "&#x27;" to "'",
            "&nbsp;" to " ",
        )

        private val SEPARATED_CODE_REGEX = Regex(
            """(?:HMS[_ :-]?|\b)([0-9A-Fa-f]{4})[-_]([0-9A-Fa-f]{4})[-_]([0-9A-Fa-f]{4})[-_]([0-9A-Fa-f]{4})\b""",
            RegexOption.IGNORE_CASE,
        )
        private val COMPACT_CODE_REGEX = Regex("""\bHMS[_ :-]?([0-9A-Fa-f]{16})\b""", RegexOption.IGNORE_CASE)

        /** Normalized uppercase `XXXX-XXXX-XXXX-XXXX` HMS codes found in notification text, deduplicated in reading order. */
        fun extractCodes(text: String): List<String> {
            val found = mutableListOf<Pair<Int, String>>()
            SEPARATED_CODE_REGEX.findAll(text).forEach { m ->
                found += m.range.first to m.groupValues.drop(1).joinToString("-") { it.uppercase() }
            }
            COMPACT_CODE_REGEX.findAll(text).forEach { m ->
                found += m.range.first to m.groupValues[1].uppercase().chunked(4).joinToString("-")
            }
            return found.sortedBy { it.first }.map { it.second }.distinct()
        }

        fun wikiUrl(dashedCode: String): String =
            "https://wiki.bambulab.com/en/x1/troubleshooting/hmscode/${dashedCode.replace('-', '_')}"

        fun extractTitle(html: String): String? {
            val open = TITLE_OPEN_REGEX.find(html) ?: return null
            val start = open.range.last + 1
            val closeIdx = html.indexOf("</title>", startIndex = start, ignoreCase = true)
            if (closeIdx < start) return null
            return decodeHtmlEntities(html.substring(start, closeIdx))
        }

        private fun decodeHtmlEntities(text: String): String =
            ENTITY_REGEX.replace(text) { match ->
                ENTITIES[match.value.lowercase(Locale.ROOT)] ?: match.value
            }

        fun stripWikiTitleChrome(title: String, code: String): String? {
            var text = title
            val colonIdx = text.indexOf(": ")
            if (colonIdx >= 0) {
                text = text.substring(colonIdx + 2)
            }
            val pipeIdx = text.indexOf(" | ")
            if (pipeIdx >= 0) {
                text = text.substring(0, pipeIdx)
            }
            val trimmed = text.trim()
            val underscored = code.replace('-', '_')
            val lower = trimmed.lowercase(Locale.ROOT)
            if (trimmed.isEmpty() ||
                trimmed.contains(code, ignoreCase = true) ||
                trimmed.contains(underscored, ignoreCase = true) ||
                lower.contains("page not found") ||
                CODE_404_REGEX.containsMatchIn(lower) ||
                lower == "bambu lab wiki"
            ) {
                return null
            }
            return trimmed
        }

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 15_000
            }
        }
    }
}
