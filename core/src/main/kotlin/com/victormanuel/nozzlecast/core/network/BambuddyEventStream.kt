package com.victormanuel.nozzlecast.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.appendPathSegments
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import java.io.EOFException
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

sealed interface BambuddyWsEvent {
    data object Pong : BambuddyWsEvent
    data class PrinterStatus(val printerId: Int, val status: BambuddyStatusDto) : BambuddyWsEvent
    data class PrintStart(val printerId: Int) : BambuddyWsEvent
    data class PrintComplete(val printerId: Int) : BambuddyWsEvent
    data class ArchiveChanged(val printerId: Int?) : BambuddyWsEvent
    data object InventoryChanged : BambuddyWsEvent
    data class Other(val type: String) : BambuddyWsEvent

    companion object {
        fun decode(text: String): BambuddyWsEvent? {
            val root = runCatching {
                NozzleCastJson.parseToJsonElement(text) as? JsonObject
            }.getOrNull() ?: return null

            val type = (root["type"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.takeIf { it.isNotEmpty() }
                ?: return null

            val envelopePrinterId = (root["printer_id"] as? JsonPrimitive)?.intOrNull
            val dataObj = root["data"] as? JsonObject

            return when (type) {
                "pong" -> Pong
                "printer_status" -> {
                    val printerId = envelopePrinterId ?: return null
                    val payload = dataObj ?: return null
                    val dto = runCatching {
                        NozzleCastJson.decodeFromJsonElement<BambuddyStatusDto>(payload)
                    }.getOrNull() ?: return null
                    PrinterStatus(printerId = printerId, status = dto.copy(id = printerId))
                }

                "print_start" -> {
                    val printerId = envelopePrinterId ?: return Other(type)
                    PrintStart(printerId)
                }

                "print_complete" -> {
                    val printerId = envelopePrinterId ?: return Other(type)
                    PrintComplete(printerId)
                }

                "archive_created", "archive_updated" -> {
                    val nestedPrinterId = (dataObj?.get("printer_id") as? JsonPrimitive)?.intOrNull
                    ArchiveChanged(printerId = envelopePrinterId ?: nestedPrinterId)
                }

                "inventory_changed" -> InventoryChanged
                else -> Other(type)
            }
        }
    }
}

interface BambuddyWebSocket {
    suspend fun receiveText(): String
    suspend fun sendText(text: String)
    fun close()
}

private class KtorBambuddyWebSocket(
    private val client: HttpClient,
    private val session: DefaultClientWebSocketSession,
) : BambuddyWebSocket {
    override suspend fun receiveText(): String {
        for (frame in session.incoming) {
            when (frame) {
                is Frame.Text -> return frame.readText()
                is Frame.Close -> throw EOFException("WebSocket closed")
                else -> Unit
            }
        }
        throw EOFException("WebSocket closed")
    }

    override suspend fun sendText(text: String) {
        session.send(Frame.Text(text))
    }

    override fun close() {
        runCatching { client.close() }
    }

    companion object {
        suspend fun connect(url: String): BambuddyWebSocket {
            val client = HttpClient(OkHttp) {
                install(HttpTimeout) {
                    connectTimeoutMillis = 15_000
                }
                install(WebSockets)
            }
            return try {
                val session = client.webSocketSession(urlString = url)
                KtorBambuddyWebSocket(client = client, session = session)
            } catch (e: CancellationException) {
                runCatching { client.close() }
                throw e
            } catch (t: Throwable) {
                runCatching { client.close() }
                throw t
            }
        }
    }
}

/**
 * Bambuddy's live WebSocket event stream (`/api/v1/ws`), kept open with exponential backoff
 * while the app is in the foreground. Every connect attempt mints a fresh short-lived token so an
 * expired token never loops forever.
 */
class BambuddyEventStream(
    private val baseUrl: String,
    private val fetchToken: suspend () -> String?,
    private val connectSocket: suspend (String) -> BambuddyWebSocket = { KtorBambuddyWebSocket.connect(it) },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val pingIntervalMs: Long = 25_000L,
    private val onEvent: suspend (BambuddyWsEvent) -> Unit = {},
) {
    constructor(
        client: BambuddyApiClient,
        onEvent: suspend (BambuddyWsEvent) -> Unit = {},
    ) : this(
        baseUrl = client.baseUrl,
        fetchToken = { client.webSocketToken() },
        onEvent = onEvent,
    )

    sealed interface State {
        data object Idle : State
        data object Connecting : State
        data object Connected : State
        data class Retrying(val attempt: Int, val reason: String?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val lock = Any()
    private var runJob: Job? = null
    private var activeSocket: BambuddyWebSocket? = null
    private var runGeneration: Long = 0L

    fun start(scope: CoroutineScope) {
        synchronized(lock) {
            if (runJob?.isActive == true) return
            val generation = ++runGeneration
            runJob = scope.launch {
                try {
                    run()
                } finally {
                    synchronized(lock) {
                        if (runGeneration == generation) {
                            runJob = null
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        val jobToCancel: Job?
        val socketToClose: BambuddyWebSocket?
        synchronized(lock) {
            runGeneration++
            jobToCancel = runJob
            runJob = null
            socketToClose = activeSocket
            activeSocket = null
        }
        jobToCancel?.cancel()
        socketToClose?.close()
        _state.value = State.Idle
    }

    suspend fun run() {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            if (failures == 0) {
                _state.value = State.Connecting
            }
            var socket: BambuddyWebSocket? = null
            var failureReason: String? = null
            try {
                val token = fetchToken()
                val url = webSocketUrl(baseUrl, token)
                    ?: throw BambuddyApiException.NotConfigured()
                if (!currentCoroutineContext().isActive) break

                val connected = connectSocket(url)
                socket = connected
                val stillActive = currentCoroutineContext().isActive
                val stoppedBeforeAssign = synchronized(lock) {
                    if (stillActive) {
                        activeSocket = connected
                        false
                    } else {
                        true
                    }
                }
                if (stoppedBeforeAssign) {
                    connected.close()
                    break
                }

                coroutineScope {
                    val pinger = launch {
                        while (isActive) {
                            runCatching { connected.sendText("""{"type":"ping"}""") }
                            delay(pingIntervalMs)
                        }
                    }
                    try {
                        while (isActive) {
                            val text = connected.receiveText()
                            if (_state.value != State.Connected) {
                                failures = 0
                                _state.value = State.Connected
                            }
                            BambuddyWsEvent.decode(text)?.let { event ->
                                onEvent(event)
                            }
                        }
                    } finally {
                        pinger.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                failureReason = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName
            } finally {
                synchronized(lock) {
                    if (activeSocket === socket) {
                        activeSocket = null
                    }
                }
                socket?.close()
            }

            if (!currentCoroutineContext().isActive) break
            failures++
            _state.value = State.Retrying(attempt = failures, reason = failureReason)
            try {
                sleep(backoffMillis(failures))
            } catch (_: CancellationException) {
                break
            }
        }
    }

    companion object {
        /** 1, 2, 4, 8, 16, then 30 seconds between attempts. */
        fun backoffMillis(attempt: Int): Long {
            val shift = min(max(attempt - 1, 0), 5)
            return min(30L, 1L shl shift) * 1_000L
        }

        fun webSocketUrl(baseUrl: String, token: String?): String? {
            val trimmed = baseUrl.trim()
            if (trimmed.isEmpty()) return null
            val builder = try {
                URLBuilder(trimmed)
            } catch (_: Throwable) {
                return null
            }
            builder.protocol = when (builder.protocol.name.lowercase(Locale.ROOT)) {
                "https" -> URLProtocol.WSS
                "http" -> URLProtocol.WS
                else -> return null
            }
            builder.appendPathSegments("api", "v1", "ws")
            if (!token.isNullOrEmpty()) {
                builder.parameters.append("token", token)
            }
            return builder.buildString()
        }
    }
}
