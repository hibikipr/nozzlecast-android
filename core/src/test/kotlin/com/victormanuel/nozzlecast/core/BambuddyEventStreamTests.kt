package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyEventStream
import com.victormanuel.nozzlecast.core.network.BambuddyWebSocket
import com.victormanuel.nozzlecast.core.network.BambuddyWsEvent
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class ScriptedWebSocket(
    val url: String,
    messages: List<String>,
    private val waitsForPing: Boolean = false,
) : BambuddyWebSocket {
    private val queue = ArrayDeque(messages)
    val sent = mutableListOf<String>()
    var closed = false
        private set

    override suspend fun receiveText(): String {
        while (waitsForPing && sent.isEmpty() && !closed) {
            yield()
        }
        if (closed || queue.isEmpty()) {
            throw IOException("Connection closed")
        }
        return queue.removeFirst()
    }

    override suspend fun sendText(text: String) {
        sent += text
    }

    override fun close() {
        closed = true
    }
}

class BambuddyEventStreamTests {
    @Test
    fun `every reconnect mints a fresh token and backs off exponentially with reset on frame`() = runTest {
        val tokens = ArrayDeque(listOf("t1", "t2", "t3", "t4"))
        val scripts = ArrayDeque(
            listOf(
                emptyList(),
                emptyList(),
                listOf("""{"type":"pong"}"""),
                emptyList(),
            ),
        )
        val sockets = mutableListOf<ScriptedWebSocket>()
        val sleeps = mutableListOf<Long>()
        var tokenFetches = 0

        val stream = BambuddyEventStream(
            baseUrl = "http://bambuddy.local:8000",
            fetchToken = {
                tokenFetches++
                tokens.removeFirst()
            },
            connectSocket = { url ->
                ScriptedWebSocket(url = url, messages = scripts.removeFirst()).also { sockets += it }
            },
            sleep = { ms ->
                sleeps += ms
                if (sleeps.size >= 4) throw CancellationException("stop test")
            },
            pingIntervalMs = 3_600_000L,
        )

        stream.run()

        assertEquals(4, tokenFetches)
        assertEquals(
            listOf(
                "ws://bambuddy.local:8000/api/v1/ws?token=t1",
                "ws://bambuddy.local:8000/api/v1/ws?token=t2",
                "ws://bambuddy.local:8000/api/v1/ws?token=t3",
                "ws://bambuddy.local:8000/api/v1/ws?token=t4",
            ),
            sockets.map { it.url },
        )
        // 1s, 2s, then reset back to 1s after pong on attempt 3, then 2s
        assertEquals(listOf(1_000L, 2_000L, 1_000L, 2_000L), sleeps)
        assertTrue(sockets.all { it.closed })
        val retrying = assertIs<BambuddyEventStream.State.Retrying>(stream.state.value)
        assertEquals(2, retrying.attempt)
    }

    @Test
    fun `token fetch failure retries without opening a socket`() = runTest {
        var fetches = 0
        val sockets = mutableListOf<ScriptedWebSocket>()
        val sleeps = mutableListOf<Long>()

        val stream = BambuddyEventStream(
            baseUrl = "http://bambuddy.local:8000",
            fetchToken = {
                fetches++
                if (fetches == 1) throw IOException("Refused")
                "t2"
            },
            connectSocket = { url ->
                ScriptedWebSocket(url = url, messages = emptyList()).also { sockets += it }
            },
            sleep = { ms ->
                sleeps += ms
                if (sleeps.size >= 2) throw CancellationException("stop")
            },
            pingIntervalMs = 3_600_000L,
        )

        stream.run()

        assertEquals(2, fetches)
        assertEquals(1, sockets.size)
        assertEquals("ws://bambuddy.local:8000/api/v1/ws?token=t2", sockets.single().url)
    }

    @Test
    fun `connects without token when server has auth disabled or predates ws-token`() = runTest {
        val sockets = mutableListOf<ScriptedWebSocket>()
        val stream = BambuddyEventStream(
            baseUrl = "https://bambuddy.example.com",
            fetchToken = { null },
            connectSocket = { url ->
                ScriptedWebSocket(url = url, messages = emptyList()).also { sockets += it }
            },
            sleep = { throw CancellationException("stop") },
        )

        stream.run()

        assertEquals("wss://bambuddy.example.com/api/v1/ws", sockets.single().url)
    }

    @Test
    fun `sends initial ping and decodes all Bambuddy WebSocket event types`() = runTest {
        val events = mutableListOf<BambuddyWsEvent>()
        val sockets = mutableListOf<ScriptedWebSocket>()
        val messages = listOf(
            """{"type":"pong"}""",
            """{"type":"printer_status","printer_id":1,"data":{"connected":true,"state":"IDLE"}}""",
            """{"type":"printer_status","printer_id":2,"data":{"connected":true,"state":"RUNNING","subtask_name":"Benchy.3mf","progress":42.5,"remaining_time":30,"layer_num":10,"total_layers":100,"temperatures":{"nozzle":220,"nozzle_target":220,"bed":60,"bed_target":60,"chamber":36},"hms_errors":[{"severity":2,"full_code":"0500060000020005","description":"Runout"}]}}""",
            """{"type":"print_start","printer_id":2}""",
            """{"type":"print_complete","printer_id":2}""",
            """{"type":"archive_created","data":{"printer_id":2}}""",
            """{"type":"archive_updated","printer_id":2,"data":{"printer_id":2}}""",
            """{"type":"inventory_changed"}""",
            """{"type":"spoolbuddy_weight","device_id":"sb-1","grams":900}""",
            """not valid json""",
        )

        val stream = BambuddyEventStream(
            baseUrl = "http://10.0.0.5:8000",
            fetchToken = { "tok" },
            connectSocket = { url ->
                ScriptedWebSocket(url = url, messages = messages, waitsForPing = true).also { sockets += it }
            },
            sleep = { throw CancellationException("stop") },
            pingIntervalMs = 3_600_000L,
            onEvent = { events += it },
        )

        stream.run()

        assertEquals("""{"type":"ping"}""", sockets.single().sent.first())
        assertEquals(9, events.size)
        assertIs<BambuddyWsEvent.Pong>(events[0])

        val idle = assertIs<BambuddyWsEvent.PrinterStatus>(events[1])
        assertEquals(1, idle.printerId)
        assertEquals("", idle.status.name)
        assertEquals("IDLE", idle.status.state)

        val running = assertIs<BambuddyWsEvent.PrinterStatus>(events[2])
        assertEquals(2, running.printerId)
        assertEquals("Benchy.3mf", running.status.subtaskName)
        assertEquals(42.5, running.status.progress)
        assertEquals("0500060000020005", running.status.hmsErrors?.single()?.fullCode)

        assertEquals(BambuddyWsEvent.PrintStart(2), events[3])
        assertEquals(BambuddyWsEvent.PrintComplete(2), events[4])
        assertEquals(BambuddyWsEvent.ArchiveChanged(2), events[5])
        assertEquals(BambuddyWsEvent.ArchiveChanged(2), events[6])
        assertEquals(BambuddyWsEvent.InventoryChanged, events[7])
        assertEquals(BambuddyWsEvent.Other("spoolbuddy_weight"), events[8])
    }

    @Test
    fun `stop cancels active loop and resets state to Idle`() = runTest {
        val blocker = kotlinx.coroutines.CompletableDeferred<String>()
        val socket = object : BambuddyWebSocket {
            var closed = false
            override suspend fun receiveText(): String = blocker.await()
            override suspend fun sendText(text: String) = Unit
            override fun close() {
                closed = true
                blocker.cancel()
            }
        }
        val stream = BambuddyEventStream(
            baseUrl = "http://bambuddy.local:8000",
            fetchToken = { "t1" },
            connectSocket = { socket },
            pingIntervalMs = 3_600_000L,
        )

        val job = launch {
            stream.start(this)
            while (!socket.closed && stream.state.value != BambuddyEventStream.State.Connecting) {
                yield()
            }
            yield()
            stream.stop()
        }
        job.join()

        assertEquals(BambuddyEventStream.State.Idle, stream.state.value)
        assertTrue(socket.closed)
    }

    @Test
    fun `webSocketUrl and backoffMillis handle schemes path prefixes and cap`() {
        assertEquals(
            "ws://10.0.0.5:8000/api/v1/ws?token=abc",
            BambuddyEventStream.webSocketUrl("http://10.0.0.5:8000", "abc"),
        )
        assertEquals(
            "ws://10.0.0.5:8000/api/v1/ws?token=abc",
            BambuddyEventStream.webSocketUrl("http://10.0.0.5:8000/", "abc"),
        )
        assertEquals(
            "wss://bambuddy.example.com/api/v1/ws?token=abc",
            BambuddyEventStream.webSocketUrl("https://bambuddy.example.com", "abc"),
        )
        assertEquals(
            "wss://example.com/bambuddy/api/v1/ws?token=abc",
            BambuddyEventStream.webSocketUrl("https://example.com/bambuddy", "abc"),
        )
        assertEquals(
            "wss://example.com/bambuddy/api/v1/ws",
            BambuddyEventStream.webSocketUrl("https://example.com/bambuddy/", null),
        )
        assertNull(BambuddyEventStream.webSocketUrl("ftp://example.com", "abc"))
        assertNull(BambuddyEventStream.webSocketUrl("", "abc"))

        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L),
            (1..8).map(BambuddyEventStream::backoffMillis),
        )
    }

    @Test
    fun `BambuddyApiClient webSocketToken decodes token and handles 404`() = runTest {
        val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val client200 = BambuddyApiClient(
            baseUrl = "https://bambuddy.local",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine { req ->
                    assertEquals(HttpMethod.Post, req.method)
                    assertEquals("/api/v1/auth/ws-token", req.url.encodedPath)
                    respond("""{"token":"ws-tok-123"}""", HttpStatusCode.OK, jsonHeaders)
                },
            ),
        )
        assertEquals("ws-tok-123", client200.webSocketToken())

        val client404 = BambuddyApiClient(
            baseUrl = "https://bambuddy.local",
            apiKey = "secret",
            httpClient = HttpClient(
                MockEngine {
                    respond("Not Found", HttpStatusCode.NotFound, jsonHeaders)
                },
            ),
        )
        assertNull(client404.webSocketToken())
    }
}
