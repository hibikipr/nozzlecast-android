package com.victormanuel.nozzlecast.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Streams MJPEG camera frames directly over OkHttp, bypassing Android WebView limitations with
 * `multipart/x-mixed-replace` on opaque origins and mixed-content restrictions.
 */
class MjpegStreamClient(
    private val clientFactory: () -> OkHttpClient = { defaultOkHttpClient() },
) {
    private val sharedClient: OkHttpClient by lazy { clientFactory() }

    suspend fun stream(
        url: String,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        withContext(Dispatchers.IO) {
            try {
                streamWithClient(sharedClient, url, onFrame)
            } catch (retry: Http421RetryException) {
                retry.closeQuietly()
                val fresh = clientFactory()
                try {
                    streamWithClient(fresh, url, onFrame)
                } finally {
                    if (fresh !== sharedClient) {
                        fresh.dispatcher.executorService.shutdown()
                        fresh.connectionPool.evictAll()
                    }
                }
            }
        }
    }

    private suspend fun streamWithClient(
        client: OkHttpClient,
        url: String,
        onFrame: suspend (ByteArray) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "multipart/x-mixed-replace, image/jpeg, */*")
            .header("Cache-Control", "no-cache")
            .build()

        val call = client.newCall(request)
        val completionHandle = currentCoroutineContext().job.invokeOnCompletion {
            call.cancel()
        }

        var response: Response? = null
        try {
            response = call.execute()
            currentCoroutineContext().ensureActive()

            val code = response.code
            if (code == 421) {
                val res = response
                response = null
                throw Http421RetryException(res)
            }

            if (!response.isSuccessful) {
                val bodySnippet = runCatching {
                    response.body?.charStream()?.use { reader ->
                        val buf = CharArray(512)
                        val count = reader.read(buf)
                        if (count > 0) String(buf, 0, count) else ""
                    }.orEmpty()
                }.getOrDefault("")
                throw BambuddyApiException.Http(code, bodySnippet)
            }

            val body = response.body
                ?: throw IOException("Camera stream returned an empty response body")
            val contentType = response.header("Content-Type")
            MjpegStreamParser.readFrames(
                input = body.byteStream(),
                contentType = contentType,
                onFrame = onFrame,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Http421RetryException) {
            throw e
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            throw t
        } finally {
            completionHandle.dispose()
            response?.close()
            call.cancel()
        }
    }

    private class Http421RetryException(private val response: Response) : RuntimeException() {
        fun closeQuietly() {
            runCatching { response.close() }
        }
    }

    companion object {
        private val TOKEN_QUERY_REGEX = Regex("([?&]token=)[^&]*", RegexOption.IGNORE_CASE)

        fun defaultOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun redactUrlForLogging(url: String): String =
            TOKEN_QUERY_REGEX.replace(url, "$1REDACTED")
    }
}
