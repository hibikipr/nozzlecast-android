package com.victormanuel.nozzlecast.core

import com.victormanuel.nozzlecast.core.model.AlertFeedState
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyNotificationLogDto
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
import com.victormanuel.nozzlecast.core.storage.InMemoryAlertPersistence
import com.victormanuel.nozzlecast.core.storage.RelayConfig
import com.victormanuel.nozzlecast.core.store.AlertSyncEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertSyncEngineTests {
    private val relayConfig = RelayConfig(url = "https://relay.example.com", authSecret = "relay-secret")
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun `bambuddy log dedupes 60s duplicates, seeds first run as read, handles resets and 403`() = runTest {
        var responseStatus = HttpStatusCode.OK
        var logRows = listOf(
            BambuddyNotificationLogDto(
                id = 10,
                eventType = "print_complete",
                title = "Print finished",
                message = "Gridfinity finished cleanly",
                success = true,
                printerId = 1,
                printerName = "Lab H3C",
                createdAt = "2026-11-01T10:00:00Z",
            ),
            BambuddyNotificationLogDto(
                id = 9,
                eventType = "print_complete",
                title = "Print finished",
                message = "Gridfinity finished cleanly",
                success = true,
                printerId = 1,
                printerName = "Lab H3C",
                createdAt = "2026-11-01T09:59:45Z",
            ),
            BambuddyNotificationLogDto(
                id = 8,
                eventType = "hms_warning",
                title = "HMS warning",
                message = "Extruder filament tangle",
                success = true,
                printerId = 2,
                printerName = "Loft P3C",
                createdAt = "2026-11-01T09:00:00Z",
            ),
        )

        val persistence = InMemoryAlertPersistence()
        val bambuddyClient = BambuddyApiClient(
            baseUrl = "https://bambuddy.example.com",
            apiKey = "test-key",
            httpClient = HttpClient(
                MockEngine { request ->
                    if (request.url.encodedPath == "/api/v1/notifications/logs") {
                        if (responseStatus == HttpStatusCode.OK) {
                            respond(NozzleCastJson.encodeToString(logRows), HttpStatusCode.OK, jsonHeaders)
                        } else {
                            respond("""{"detail":"Forbidden"}""", responseStatus, jsonHeaders)
                        }
                    } else {
                        respond("not found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        val engine = AlertSyncEngine(
            persistence = persistence,
            relayAlertClient = RelayAlertClient(HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) })),
            relayCoverClient = RelayCoverClient(HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) })),
            nowMs = { 1_700_000_000_000L },
        )

        // First run seeds read history and returns 0 new alerts
        val initial = engine.checkBambuddyLog(bambuddyClient, "https://bambuddy.example.com")
        assertNull(initial.error)
        assertTrue(initial.newAlerts.isEmpty())
        val afterSeed = engine.currentState()
        assertEquals(2, afterSeed.history.size) // id 9 deduped against id 10
        assertTrue(afterSeed.history.all { it.isRead })
        assertEquals(10, afterSeed.bambuddyCursor?.lastId)

        // New alert arrives (id 11) + duplicate provider row (id 12 within 10s)
        logRows = listOf(
            BambuddyNotificationLogDto(
                id = 12,
                eventType = "print_failed",
                title = "Print failed",
                message = "Spaghetti detected",
                success = true,
                printerId = 1,
                printerName = "Lab H3C",
                createdAt = "2026-11-01T10:15:10Z",
            ),
            BambuddyNotificationLogDto(
                id = 11,
                eventType = "print_failed",
                title = "Print failed",
                message = "Spaghetti detected",
                success = true,
                printerId = 1,
                printerName = "Lab H3C",
                createdAt = "2026-11-01T10:15:00Z",
            ),
        ) + logRows

        val incremental = engine.checkBambuddyLog(bambuddyClient, "https://bambuddy.example.com")
        assertEquals(1, incremental.newAlerts.size)
        assertEquals("bblog-12", incremental.newAlerts.first().id)
        assertFalse(incremental.newAlerts.first().isRead)
        assertEquals(12, engine.currentState().bambuddyCursor?.lastId)

        // DB reset (newest id drops below cursor)
        logRows = listOf(
            BambuddyNotificationLogDto(
                id = 2,
                eventType = "print_started",
                title = "Print started",
                message = "New DB",
                success = true,
                printerId = 1,
                printerName = "Lab H3C",
                createdAt = "2026-11-01T11:00:00Z",
            ),
        )
        val resetResult = engine.checkBambuddyLog(bambuddyClient, "https://bambuddy.example.com")
        assertTrue(resetResult.newAlerts.isEmpty())
        assertEquals(2, engine.currentState().bambuddyCursor?.lastId)

        // HTTP 403 surfaces notifications:read guidance
        responseStatus = HttpStatusCode.Forbidden
        val forbiddenResult = engine.checkBambuddyLog(bambuddyClient, "https://bambuddy.example.com")
        assertTrue(forbiddenResult.error?.contains("notifications:read") == true)
    }

    @Test
    fun `relay feed syncs alerts with photos and mute unmute pushes to relay`() = runTest {
        val photoBytes = byteArrayOf(11, 22, 33, 44)
        var latestId = 5
        var feedItems = emptyList<RelayAlertClient.FeedItem>()
        val syncedMutes = mutableListOf<List<RelayAlertClient.MutedAlert>>()

        val persistence = InMemoryAlertPersistence(
            initialState = AlertFeedState(deviceKey = "android-dev-1"),
        )
        val relayAlertClient = RelayAlertClient(
            HttpClient(
                MockEngine { request ->
                    when (request.url.encodedPath) {
                        "/alerts" -> {
                            val body = RelayAlertClient.Feed(items = feedItems, latestId = latestId)
                            respond(NozzleCastJson.encodeToString(body), HttpStatusCode.OK, jsonHeaders)
                        }

                        "/alert-photo/photo-6" -> respond(photoBytes, HttpStatusCode.OK)
                        "/muted-alerts" -> {
                            assertEquals(HttpMethod.Put, request.method)
                            val text = (request.body as TextContent).text
                            val root = NozzleCastJson.parseToJsonElement(text).jsonObject
                            assertEquals("android-dev-1", root["token"]?.jsonPrimitive?.content)
                            val body = NozzleCastJson.decodeFromString<List<RelayAlertClient.MutedAlert>>(
                                root["alerts"].toString(),
                            )
                            syncedMutes.add(body)
                            respond("""{"ok":true}""", HttpStatusCode.OK, jsonHeaders)
                        }

                        else -> respond("not found", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        val engine = AlertSyncEngine(
            persistence = persistence,
            relayAlertClient = relayAlertClient,
            relayCoverClient = RelayCoverClient(HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) })),
        )

        // First call initializes cursor without replaying
        val first = engine.checkRelayFeed(relayConfig)
        assertTrue(first.newAlerts.isEmpty())
        assertEquals(5, engine.currentState().relayCursor?.lastId)

        // Mute "Noisy warning" before fetching incremental feed
        engine.mute("Noisy warning", "MQTT Command verification failed", relayConfig)
        assertEquals(1, syncedMutes.last().size)

        // Feed advances with one muted item and one real alert with photo
        latestId = 7
        feedItems = listOf(
            RelayAlertClient.FeedItem(
                id = 6,
                receivedAt = "2026-11-01T12:00:00Z",
                title = "Print failed",
                body = "Nozzle clogged",
                printer = "Lab H3C",
                photoID = "photo-6",
                timeSensitive = true,
            ),
            RelayAlertClient.FeedItem(
                id = 7,
                receivedAt = "2026-11-01T12:01:00Z",
                title = "Noisy warning",
                body = "MQTT Command verification failed",
            ),
        )
        val incremental = engine.checkRelayFeed(relayConfig)
        assertNull(incremental.error)
        assertEquals(1, incremental.newAlerts.size)
        val entry = incremental.newAlerts.first()
        assertEquals("relayfeed-6", entry.id)
        assertTrue(entry.hasPhoto)
        assertTrue(entry.timeSensitive)
        assertContentEquals(photoBytes, engine.loadPhoto("relayfeed-6"))
        assertEquals(7, engine.currentState().relayCursor?.lastId)

        // Unmute and confirm relay sync clears mute
        engine.unmute(RelayAlertClient.MutedAlert("Noisy warning", "MQTT Command verification failed"), relayConfig)
        assertTrue(syncedMutes.last().isEmpty())
    }

    @Test
    fun `push payload handles alert, muted alert, print_update with cover, and print_end`() = runTest {
        val coverBytes = byteArrayOf(42, 43, 44)
        val alertPhoto = byteArrayOf(7, 8, 9)
        val persistence = InMemoryAlertPersistence(
            initialState = AlertFeedState(
                deviceKey = "android-dev-1",
                mutedAlerts = listOf(RelayAlertClient.MutedAlert("Muted", "Ignore this")),
            ),
        )
        val relayAlertClient = RelayAlertClient(
            HttpClient(
                MockEngine { request ->
                    if (request.url.encodedPath == "/alert-photo/p-99") {
                        respond(alertPhoto, HttpStatusCode.OK)
                    } else {
                        respond("", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        val relayCoverClient = RelayCoverClient(
            HttpClient(
                MockEngine { request ->
                    if (request.url.encodedPath == "/cover/labh3c") {
                        respond(coverBytes, HttpStatusCode.OK)
                    } else {
                        respond("", HttpStatusCode.NotFound)
                    }
                },
            ),
        )
        val engine = AlertSyncEngine(
            persistence = persistence,
            relayAlertClient = relayAlertClient,
            relayCoverClient = relayCoverClient,
            nowMs = { 1_700_000_000_000L },
        )

        // Muted alert is ignored
        val mutedResult = engine.handlePushPayload(
            """{"type":"alert","title":"Muted","body":"Ignore this"}""",
            relayConfig,
        )
        assertEquals(AlertSyncEngine.PushHandleResult.Ignored, mutedResult)

        // Active alert saves photo + appends unread history
        val alertResult = engine.handlePushPayload(
            """{"type":"alert","id":"push-1","title":"HMS Error","body":"Bed temp fault","printer":"Lab H3C","photoID":"p-99","timeSensitive":true}""",
            relayConfig,
        )
        assertTrue(alertResult is AlertSyncEngine.PushHandleResult.Alert)
        assertEquals("push-1", alertResult.entry.id)
        assertContentEquals(alertPhoto, alertResult.photoBytes)
        assertEquals(1, engine.currentState().history.size)

        // print_update fetches sliced plate cover and maps LivePrintNotificationData
        val updateResult = engine.handlePushPayload(
            """{"type":"print_update","printerId":"bb-1","printerName":"Lab H3C","state":"PRINTING","jobName":"Bracket","progress":64,"currentLayer":80,"totalLayers":125,"remainingMinutes":24,"coverAvailable":true}""",
            relayConfig,
        )
        assertTrue(updateResult is AlertSyncEngine.PushHandleResult.PrintUpdate)
        assertEquals("bb-1", updateResult.data.printerId)
        assertEquals(64, updateResult.data.progressPercent)
        assertContentEquals(coverBytes, updateResult.data.coverImageBytes)

        // print_end signals dismissal/completion
        val endResult = engine.handlePushPayload(
            """{"type":"print_end","printerId":"bb-1","printerName":"Lab H3C","state":"FINISHED","jobName":"Bracket"}""",
            relayConfig,
        )
        assertEquals(
            AlertSyncEngine.PushHandleResult.PrintEnd("bb-1", "Lab H3C", "FINISHED", "Bracket"),
            endResult,
        )
    }

    @Test
    fun `RelayAlertClient registers and unregisters UnifiedPush endpoint gracefully on 200 and 404`() = runTest {
        var return404 = false
        val client = RelayAlertClient(
            HttpClient(
                MockEngine { request ->
                    assertEquals("Bearer relay-secret", request.headers[HttpHeaders.Authorization])
                    assertEquals("/unifiedpush/register", request.url.encodedPath)
                    if (return404) {
                        respond("""{"error":"not found"}""", HttpStatusCode.NotFound)
                    } else {
                        val payload = (request.body as TextContent).text
                        val obj = NozzleCastJson.parseToJsonElement(payload).jsonObject
                        assertNotNull(obj["deviceKey"])
                        respond("""{"ok":true}""", HttpStatusCode.OK)
                    }
                },
            ),
        )

        assertTrue(client.registerUnifiedPush(relayConfig, "https://ntfy.sh/up-topic", "dev-1"))
        assertTrue(client.unregisterUnifiedPush(relayConfig, "dev-1"))

        return404 = true
        assertFalse(client.registerUnifiedPush(relayConfig, "https://ntfy.sh/up-topic", "dev-1"))
        assertTrue(client.unregisterUnifiedPush(relayConfig, "dev-1"))
    }
}
