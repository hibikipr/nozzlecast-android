package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.ThreeDFPFilamentDto
import com.victormanuel.nozzlecast.core.network.ThreeDFPLookupIssue
import com.victormanuel.nozzlecast.core.network.ThreeDFPMapper
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThreeDFPLookupTests {
    private val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun openDatabases() = FilamentLookupService(
        OfdClient(HttpClient(MockEngine { respond("{}", HttpStatusCode.OK, json) }), InMemoryLookupCacheStorage()),
        SpoolmanDbCommunityClient(HttpClient(MockEngine { respond("[]", HttpStatusCode.OK, json) }), InMemoryLookupCacheStorage()),
    )

    private fun bambuddy(handler: (String) -> Pair<HttpStatusCode, String>) = BambuddyApiClient(
        "https://bambuddy.test",
        "key",
        httpClient = HttpClient(
            MockEngine { request ->
                val (status, body) = handler(request.url.encodedPath + (request.url.parameters["q"]?.let { "?q=$it" } ?: ""))
                respond(body, status, json)
            },
        ),
    )

    @Test
    fun aBarcodeNoOpenDatabaseKnowsIsLookedUpThroughBambuddy() = runTest {
        val paths = mutableListOf<String>()
        val client = bambuddy { path ->
            paths += path
            when {
                path.startsWith("/api/v1/threedfp/lookup") -> HttpStatusCode.OK to
                    """{"results":[{"id":7,"brand_name":"Acme","material":"PLA","color":"Red","discontinued":true},
                        {"id":9,"brand_name":"Acme","material":"PLA","material_type":"Matte","color":"Red","rgb":"#ff0000"}]}"""
                else -> HttpStatusCode.OK to
                    """{"id":9,"brand_name":"Acme","material":"PLA","material_type":"Matte","color":"Red","rgb":"#ff0000","nominal_weight":750.0,"temp_min":190,"temp_max":230}"""
            }
        }
        val outcome = openDatabases().lookup("6938936716785", client)
        assertTrue(outcome.found)
        assertEquals("3dfp", outcome.source)
        assertEquals(listOf("/api/v1/threedfp/lookup?q=6938936716785", "/api/v1/threedfp/filaments/9"), paths)
        with(outcome.result) {
            assertEquals("Acme", brand)
            assertEquals("Matte", subtype)
            assertEquals("#FF0000", colorHex)
            assertEquals(750, netWeightGrams)
            assertEquals(190, nozzleTempMin)
            assertEquals("6938936716785", barcode)
            assertNotNull(alsoMatches)
        }
    }

    @Test
    fun noBambuddyClientMeansNoLookup() = runTest {
        val outcome = openDatabases().lookup("6938936716785")
        assertFalse(outcome.found)
        assertEquals("none", outcome.source)
        assertNull(outcome.lookupError)
    }

    @Test
    fun errorsAreExplainedAndANotFoundIsSilent() = runTest {
        suspend fun run(status: HttpStatusCode) =
            openDatabases().lookup("6938936716785", bambuddy { status to "{}" })
        assertNull(run(HttpStatusCode.NotFound).lookupError)
        assertEquals(ThreeDFPLookupIssue.NOT_CONNECTED.message, run(HttpStatusCode.Conflict).lookupError)
        assertEquals(ThreeDFPLookupIssue.NEEDS_CLOUD_SCOPE.message, run(HttpStatusCode.Forbidden).lookupError)
        assertEquals(ThreeDFPLookupIssue.RATE_LIMITED.message, run(HttpStatusCode.TooManyRequests).lookupError)
        assertEquals(ThreeDFPLookupIssue.UNAVAILABLE.message, run(HttpStatusCode.BadGateway).lookupError)
    }

    @Test
    fun anEmptyResultIsNotFound() = runTest {
        val outcome = openDatabases().lookup("6938936716785", bambuddy { HttpStatusCode.OK to """{"results":[]}""" })
        assertFalse(outcome.found)
        assertNull(outcome.lookupError)
    }

    @Test
    fun aCurrentProductBeatsADiscontinuedOne() {
        val old = ThreeDFPFilamentDto(id = 1, discontinued = true)
        val current = ThreeDFPFilamentDto(id = 2)
        assertEquals(2, ThreeDFPMapper.preferred(listOf(old, current))?.id)
        assertEquals(1, ThreeDFPMapper.preferred(listOf(old))?.id)
    }
}
