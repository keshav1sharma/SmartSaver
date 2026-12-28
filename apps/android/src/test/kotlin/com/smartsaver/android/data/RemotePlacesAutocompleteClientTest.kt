package com.smartsaver.android.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemotePlacesAutocompleteClientTest {

    @Test
    fun callsBackendAutocompleteWithCoarseBiasAndParsesPrediction() = runTest {
        var capturedUrl = ""
        var capturedCorrelationId: String? = null

        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedCorrelationId = request.headers["X-Correlation-Id"]
            respond(
                content = BACKEND_SUCCESS_JSON,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = RemotePlacesAutocompleteClient(
            httpClient = HttpClient(engine),
            backendBaseUrlProvider = { "https://api.smartsaver.example" },
            biasLocationProvider = { 28.431234 to 77.042567 },
        )

        val results = client.autocomplete("SR Premium Coliving", "sess-123")

        assertTrue(capturedUrl.startsWith("https://api.smartsaver.example/v1/places/autocomplete?"))
        assertTrue(capturedUrl.contains("q=SR+Premium+Coliving") || capturedUrl.contains("q=SR%20Premium%20Coliving"))
        assertTrue(capturedUrl.contains("lat=28.43"))
        assertTrue(capturedUrl.contains("lng=77.04"))
        assertFalse(capturedUrl.contains("api_key="))
        assertEquals("sess-123", capturedCorrelationId)

        assertEquals(1, results.size)
        val first = results.first()
        assertEquals("ola-platform:sr-prem-48", first.placeId)
        assertEquals("SR Premium CoLiving · 122018", first.primaryText)
        assertEquals("Vipul World, Sector 48, Gurugram, Haryana, 122018, India", first.secondaryText)
        assertEquals("SR Premium CoLiving", first.resolvedPin.label)
        assertEquals(28.4311, first.resolvedPin.lat)
        assertEquals(77.0602, first.resolvedPin.lng)
        assertEquals("122018", first.resolvedPin.pincode)
        assertEquals("Gurugram", first.resolvedPin.city)
        assertFalse(first.needsDetailsLookup)
    }

    @Test
    fun shortQuerySkipsNetworkAndRepeatedQueryHitsCache() = runTest {
        val calls = AtomicInteger(0)
        var currentTimeMs = 1_000L

        val engine = MockEngine {
            calls.incrementAndGet()
            respond(
                content = BACKEND_SUCCESS_JSON,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = RemotePlacesAutocompleteClient(
            httpClient = HttpClient(engine),
            backendBaseUrlProvider = { "https://api.smartsaver.example" },
            nowMs = { currentTimeMs },
        )

        assertTrue(client.autocomplete("sr", "s1").isEmpty())
        assertEquals(0, calls.get())

        val first = client.autocomplete("  SR   Premium ", "s1")
        val second = client.autocomplete("sr premium", "s2")
        assertEquals(1, calls.get())
        assertEquals(first.first().placeId, second.first().placeId)
        assertEquals("s2", second.first().sessionToken)

        currentTimeMs += 11 * 60 * 1000L
        client.autocomplete("sr premium", "s3")
        assertEquals(2, calls.get())
    }

    @Test
    fun rateLimitTriggersCooldownAndFallsBackToPhoton() = runTest {
        val backendCalls = AtomicInteger(0)
        val photonCalls = AtomicInteger(0)
        var currentTimeMs = 10_000L

        val engine = MockEngine { request ->
            if (request.url.host == "api.smartsaver.example") {
                backendCalls.incrementAndGet()
                respond(
                    content = """{"detail":"Rate limit exceeded"}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                photonCalls.incrementAndGet()
                respond(
                    content = PHOTON_SUCCESS_JSON,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }

        val client = RemotePlacesAutocompleteClient(
            httpClient = HttpClient(engine),
            backendBaseUrlProvider = { "https://api.smartsaver.example" },
            nowMs = { currentTimeMs },
        )

        val first = client.autocomplete("Indiranagar", "s1")
        assertEquals(1, backendCalls.get())
        assertEquals(1, first.size)
        assertEquals("osm-101", first.first().placeId)

        // During cooldown, skips backend directly and hits Photon.
        client.autocomplete("Koramangala", "s2")
        assertEquals(1, backendCalls.get())
        assertEquals(2, photonCalls.get())

        // After 60s cooldown, tries backend again.
        currentTimeMs += 61_000L
        client.autocomplete("Whitefield", "s3")
        assertEquals(2, backendCalls.get())
    }

    @Test
    fun resolvesDetailsLazilyWhenPredictionOmitsCoordinates() = runTest {
        val requestedPaths = mutableListOf<String>()
        val engine = MockEngine { request ->
            requestedPaths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/v1/places/autocomplete" -> respond(
                    content = BACKEND_NO_COORDS_JSON,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                "/v1/places/details" -> respond(
                    content = BACKEND_DETAILS_JSON,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                else -> respond(
                    content = "{}",
                    status = HttpStatusCode.NotFound,
                )
            }
        }

        val client = RemotePlacesAutocompleteClient(
            httpClient = HttpClient(engine),
            backendBaseUrlProvider = { "https://api.smartsaver.example" },
        )

        val suggestions = client.autocomplete("Sohna Road", "s1")
        assertEquals(listOf("/v1/places/autocomplete"), requestedPaths)
        assertTrue(suggestions.first().needsDetailsLookup)

        val resolved = client.resolveSuggestion(suggestions.first())
        assertEquals(listOf("/v1/places/autocomplete", "/v1/places/details"), requestedPaths)
        assertEquals(28.419, resolved.lat)
        assertEquals(77.038, resolved.lng)
        assertEquals("122018", resolved.pincode)
        assertEquals("Gurugram", resolved.city)
    }

    companion object {
        private val BACKEND_SUCCESS_JSON = """
            {
              "source": "ola_maps",
              "cached": false,
              "predictions": [
                {
                  "place_id": "ola-platform:sr-prem-48",
                  "primary_text": "SR Premium CoLiving · 122018",
                  "secondary_text": "Vipul World, Sector 48, Gurugram, Haryana, 122018, India",
                  "formatted_address": "SR Premium CoLiving, Vipul World, Sector 48, Gurugram, Haryana, 122018, India",
                  "city": "Gurugram",
                  "pincode": "122018",
                  "lat": 28.4311,
                  "lng": 77.0602,
                  "needs_details_lookup": false
                },
                {
                  "place_id": "ola-platform:sr-prem-48",
                  "primary_text": "Duplicate",
                  "secondary_text": "Sector 48",
                  "formatted_address": "Duplicate",
                  "city": "Gurugram",
                  "pincode": "122018",
                  "lat": 28.4311,
                  "lng": 77.0602,
                  "needs_details_lookup": false
                }
              ]
            }
        """.trimIndent()

        private val BACKEND_NO_COORDS_JSON = """
            {
              "source": "ola_maps",
              "cached": false,
              "predictions": [
                {
                  "place_id": "ola-platform:no-geom-1",
                  "primary_text": "Sohna Road",
                  "secondary_text": "Gurugram, Haryana, India",
                  "formatted_address": "Sohna Road, Gurugram, Haryana, India",
                  "city": "Gurugram",
                  "pincode": "",
                  "lat": null,
                  "lng": null,
                  "needs_details_lookup": true
                }
              ]
            }
        """.trimIndent()

        private val BACKEND_DETAILS_JSON = """
            {
              "place_id": "ola-platform:no-geom-1",
              "label": "Sohna Road",
              "formatted_address": "Sohna Road, Sector 48, Gurugram, Haryana 122018, India",
              "city": "Gurugram",
              "pincode": "122018",
              "lat": 28.419,
              "lng": 77.038
            }
        """.trimIndent()

        private val PHOTON_SUCCESS_JSON = """
            {
              "features": [
                {
                  "geometry": { "coordinates": [77.6408, 12.9784] },
                  "properties": {
                    "osm_id": 101,
                    "name": "Indiranagar",
                    "city": "Bengaluru",
                    "state": "Karnataka",
                    "postcode": "560038",
                    "countrycode": "IN"
                  }
                }
              ]
            }
        """.trimIndent()
    }
}
