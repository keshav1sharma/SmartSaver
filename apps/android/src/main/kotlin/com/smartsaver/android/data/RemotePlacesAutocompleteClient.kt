package com.smartsaver.android.data

import com.smartsaver.core.connectors.DeliveryPin
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLQueryComponent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

class RemotePlacesAutocompleteClient(
    private val httpClient: HttpClient,
    private val fallback: PlacesAutocompleteClient = LocalPlacesAutocompleteClient(),
    private val backendBaseUrlProvider: () -> String = { "" },
    private val biasLocationProvider: () -> Pair<Double, Double>? = { null },
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : PlacesAutocompleteClient {

    private data class CacheEntry(
        val results: List<PlaceSuggestion>,
        val storedAtMs: Long,
    )

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, CacheEntry>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    @Volatile
    private var backendCooldownUntilMs: Long = 0L

    override suspend fun autocomplete(query: String, sessionToken: String): List<PlaceSuggestion> {
        val normalized = normalizeQuery(query)
        val isPincode = PINCODE_REGEX.matches(normalized)
        if (normalized.length < MIN_QUERY_LENGTH && !isPincode) return emptyList()

        val bias = biasLocationProvider()?.takeIf { (lat, lng) ->
            lat in -90.0..90.0 && lng in -180.0..180.0 && (lat != 0.0 || lng != 0.0)
        }
        val cacheKey = buildCacheKey(normalized, bias)
        getCached(cacheKey)?.let { cached ->
            return cached.map { it.copy(sessionToken = sessionToken) }
        }

        val remote = try {
            val backendResults = if (canUseBackend()) {
                searchBackendPlaces(normalized, sessionToken, bias)
            } else {
                emptyList()
            }
            if (backendResults.isNotEmpty()) {
                backendResults
            } else if (isPincode) {
                searchNominatim(normalized, sessionToken)
            } else {
                searchPhoton(normalized, sessionToken).ifEmpty {
                    searchNominatim(normalized, sessionToken)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }.distinctBy { it.placeId }

        if (remote.isNotEmpty()) {
            putCached(cacheKey, remote)
            return remote
        }
        return fallback.autocomplete(normalized, sessionToken)
    }

    override suspend fun resolveSuggestion(suggestion: PlaceSuggestion): DeliveryPin {
        if (!suggestion.needsDetailsLookup) return suggestion.resolvedPin
        val baseUrl = normalizedBackendBaseUrl() ?: return suggestion.resolvedPin
        if (!canUseBackend()) return suggestion.resolvedPin

        return try {
            val encodedPlaceId = suggestion.placeId.encodeURLQueryComponent()
            val url = "$baseUrl/v1/places/details?place_id=$encodedPlaceId"
            val response = httpClient.get(url) {
                header("X-Correlation-Id", suggestion.sessionToken)
            }
            if (handleBackendStatusFailure(response.status)) {
                return suggestion.resolvedPin
            }
            val body = response.bodyAsText()
            val obj = json.parseToJsonElement(body).jsonObject
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: return suggestion.resolvedPin
            val lng = obj["lng"]?.jsonPrimitive?.doubleOrNull ?: return suggestion.resolvedPin
            val label = obj["label"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: suggestion.resolvedPin.label
            val formatted = obj["formatted_address"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: suggestion.resolvedPin.formattedAddress
            val city = obj["city"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: suggestion.resolvedPin.city
            val pincode = obj["pincode"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .ifBlank { suggestion.resolvedPin.pincode }
            suggestion.resolvedPin.copy(
                label = label,
                lat = lat,
                lng = lng,
                pincode = pincode,
                formattedAddress = formatted,
                city = city,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            suggestion.resolvedPin
        }
    }

    override suspend fun reverseGeocode(lat: Double, lng: Double): DeliveryPin? = try {
        val url = "https://nominatim.openstreetmap.org/reverse?lat=$lat&lon=$lng&format=jsonv2&addressdetails=1&zoom=18"
        val body = httpClient.get(url) {
            header("User-Agent", USER_AGENT)
            header("Accept-Language", "en-IN,en;q=0.9")
        }.bodyAsText()
        parseNominatimItem(json.parseToJsonElement(body).jsonObject, lat, lng)
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    private fun normalizedBackendBaseUrl(): String? {
        val raw = backendBaseUrlProvider().trim().trimEnd('/')
        return raw.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun canUseBackend(): Boolean =
        normalizedBackendBaseUrl() != null && nowMs() >= backendCooldownUntilMs

    private fun handleBackendStatusFailure(status: HttpStatusCode): Boolean {
        return when {
            status == HttpStatusCode.TooManyRequests -> {
                backendCooldownUntilMs = nowMs() + RATE_LIMIT_COOLDOWN_MS
                true
            }
            status.value !in 200..299 -> {
                backendCooldownUntilMs = nowMs() + BACKEND_ERROR_COOLDOWN_MS
                true
            }
            else -> false
        }
    }

    private suspend fun searchBackendPlaces(
        query: String,
        sessionToken: String,
        bias: Pair<Double, Double>?,
    ): List<PlaceSuggestion> {
        val baseUrl = normalizedBackendBaseUrl() ?: return emptyList()
        val encodedQuery = query.encodeURLQueryComponent()
        val locationParams = bias?.let { (lat, lng) ->
            // Send coarse 2-decimal-place bias (~1.1 km) instead of exact GPS coordinates.
            val cLat = String.format(Locale.US, "%.2f", lat)
            val cLng = String.format(Locale.US, "%.2f", lng)
            "&lat=$cLat&lng=$cLng"
        }.orEmpty()
        val url = "$baseUrl/v1/places/autocomplete?q=$encodedQuery$locationParams"
        val response = try {
            httpClient.get(url) {
                header("X-Correlation-Id", sessionToken)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            backendCooldownUntilMs = nowMs() + BACKEND_ERROR_COOLDOWN_MS
            return emptyList()
        }
        if (handleBackendStatusFailure(response.status)) {
            return emptyList()
        }

        val body = response.bodyAsText()
        val root = json.parseToJsonElement(body).jsonObject
        val predictions = root["predictions"] as? JsonArray ?: return emptyList()
        return predictions.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val placeId = obj["place_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val primaryText = obj["primary_text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val secondaryText = obj["secondary_text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val formatted = obj["formatted_address"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: listOf(primaryText, secondaryText).filter { it.isNotBlank() }.joinToString(", ")
            val city = obj["city"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "India"
            val pincode = obj["pincode"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
            val lng = obj["lng"]?.jsonPrimitive?.doubleOrNull
            val needsDetails = obj["needs_details_lookup"]?.jsonPrimitive?.booleanOrNull
                ?: (lat == null || lng == null)
            val label = primaryText.substringBefore(" · ").trim().ifBlank { primaryText }

            val pin = DeliveryPin(
                addressId = placeId,
                label = label,
                lat = lat ?: 0.0,
                lng = lng ?: 0.0,
                pincode = pincode,
                formattedAddress = formatted,
                city = city,
            )
            PlaceSuggestion(
                placeId = placeId,
                primaryText = primaryText,
                secondaryText = secondaryText,
                sessionToken = sessionToken,
                resolvedPin = pin,
                needsDetailsLookup = needsDetails,
            )
        }
    }

    private suspend fun searchPhoton(query: String, sessionToken: String): List<PlaceSuggestion> {
        val encoded = query.encodeURLQueryComponent()
        val url = "https://photon.komoot.io/api/?q=$encoded&limit=8&lat=$INDIA_LAT&lon=$INDIA_LNG&lang=en"
        val body = httpClient.get(url) {
            header("User-Agent", USER_AGENT)
        }.bodyAsText()
        val features = json.parseToJsonElement(body).jsonObject["features"]?.let { it as? JsonArray }
            ?: return emptyList()

        return features.mapNotNull { featureEl ->
            val feature = featureEl as? JsonObject ?: return@mapNotNull null
            val props = feature["properties"] as? JsonObject ?: return@mapNotNull null
            val countryCode = props["countrycode"]?.jsonPrimitive?.contentOrNull
            if (!countryCode.isNullOrBlank() && !countryCode.equals("IN", ignoreCase = true)) {
                return@mapNotNull null
            }
            val coords = (feature["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray
                ?: return@mapNotNull null
            if (coords.size < 2) return@mapNotNull null
            val lng = coords[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
            val lat = coords[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null

            val name = props["name"]?.jsonPrimitive?.contentOrNull
            val street = props["street"]?.jsonPrimitive?.contentOrNull
            val locality = props["locality"]?.jsonPrimitive?.contentOrNull
            val district = props["district"]?.jsonPrimitive?.contentOrNull
            val city = props["city"]?.jsonPrimitive?.contentOrNull
                ?: props["county"]?.jsonPrimitive?.contentOrNull
                ?: props["state"]?.jsonPrimitive?.contentOrNull
                ?: "India"
            val state = props["state"]?.jsonPrimitive?.contentOrNull
            val postcode = props["postcode"]?.jsonPrimitive?.contentOrNull.orEmpty()

            val primary = listOfNotNull(name, locality, district).firstOrNull { !it.isNullOrBlank() } ?: city
            val addressParts = listOfNotNull(name, street, locality, district, city, state, postcode.takeIf { it.isNotBlank() })
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val formatted = addressParts.joinToString(", ")
            val secondary = addressParts.filterNot { it.equals(primary, ignoreCase = true) }.joinToString(", ")
                .ifBlank { formatted }

            val osmId = props["osm_id"]?.jsonPrimitive?.contentOrNull ?: "${lat}_${lng}"
            val pin = DeliveryPin(
                addressId = "osm-$osmId",
                label = primary,
                lat = lat,
                lng = lng,
                pincode = postcode,
                formattedAddress = formatted,
                city = city,
            )
            PlaceSuggestion(
                placeId = pin.addressId,
                primaryText = if (postcode.isNotBlank() && !primary.contains(postcode)) "$primary · $postcode" else primary,
                secondaryText = secondary,
                sessionToken = sessionToken,
                resolvedPin = pin,
            )
        }
    }

    private suspend fun searchNominatim(query: String, sessionToken: String): List<PlaceSuggestion> {
        val encoded = query.encodeURLQueryComponent()
        val url = "https://nominatim.openstreetmap.org/search?q=$encoded&countrycodes=in&format=jsonv2&addressdetails=1&limit=8"
        val body = httpClient.get(url) {
            header("User-Agent", USER_AGENT)
            header("Accept-Language", "en-IN,en;q=0.9")
        }.bodyAsText()
        val items = json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
        return items.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
            val lng = obj["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
            val pin = parseNominatimItem(obj, lat, lng) ?: return@mapNotNull null
            val primary = if (pin.pincode.isNotBlank() && !pin.label.contains(pin.pincode)) {
                "${pin.label} · ${pin.pincode}"
            } else {
                pin.label
            }
            PlaceSuggestion(
                placeId = pin.addressId,
                primaryText = primary,
                secondaryText = pin.formattedAddress,
                sessionToken = sessionToken,
                resolvedPin = pin,
            )
        }
    }

    private fun parseNominatimItem(obj: JsonObject, lat: Double, lng: Double): DeliveryPin? {
        val addr = obj["address"] as? JsonObject
        val displayName = obj["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val suburb = addr?.get("suburb")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("neighbourhood")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("quarter")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("residential")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("village")?.jsonPrimitive?.contentOrNull
        val city = addr?.get("city")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("town")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("city_district")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("county")?.jsonPrimitive?.contentOrNull
            ?: addr?.get("state")?.jsonPrimitive?.contentOrNull
            ?: "India"
        val postcode = addr?.get("postcode")?.jsonPrimitive?.contentOrNull.orEmpty()
        val rawName = obj["name"]?.jsonPrimitive?.contentOrNull
        val label = listOfNotNull(suburb, rawName?.takeIf { !PINCODE_REGEX.matches(it) }, city)
            .firstOrNull { it.isNotBlank() }
            ?: String.format(Locale.US, "%.4f, %.4f", lat, lng)
        val formatted = displayName.ifBlank {
            listOfNotNull(label, city.takeIf { !it.equals(label, ignoreCase = true) }, postcode.takeIf { it.isNotBlank() })
                .joinToString(", ")
        }
        val placeId = obj["place_id"]?.jsonPrimitive?.contentOrNull ?: String.format(Locale.US, "%.5f_%.5f", lat, lng)
        return DeliveryPin(
            addressId = "nom-$placeId",
            label = label,
            lat = lat,
            lng = lng,
            pincode = postcode,
            formattedAddress = formatted,
            city = city,
        )
    }

    private fun normalizeQuery(query: String): String =
        query.trim().replace(WHITESPACE_REGEX, " ")

    private fun buildCacheKey(normalized: String, bias: Pair<Double, Double>?): String {
        val bucket = bias?.let { (lat, lng) ->
            // Round to ~5km buckets so minor GPS jitter still reuses cached suggestions.
            val rLat = (lat * 20.0).toInt()
            val rLng = (lng * 20.0).toInt()
            "$rLat,$rLng"
        } ?: "none"
        return "${normalized.lowercase(Locale.ROOT)}|$bucket"
    }

    private fun getCached(key: String): List<PlaceSuggestion>? = synchronized(cacheLock) {
        val entry = cache[key] ?: return@synchronized null
        if (nowMs() - entry.storedAtMs > CACHE_TTL_MS) {
            cache.remove(key)
            return@synchronized null
        }
        entry.results
    }

    private fun putCached(key: String, results: List<PlaceSuggestion>) {
        synchronized(cacheLock) {
            cache[key] = CacheEntry(results = results, storedAtMs = nowMs())
        }
    }

    companion object {
        const val MIN_QUERY_LENGTH = 3
        private const val MAX_CACHE_ENTRIES = 50
        private const val CACHE_TTL_MS = 10 * 60 * 1000L
        private const val RATE_LIMIT_COOLDOWN_MS = 60 * 1000L
        private const val BACKEND_ERROR_COOLDOWN_MS = 30 * 1000L
        private val PINCODE_REGEX = Regex("^\\d{6}$")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private const val INDIA_LAT = 20.5937
        private const val INDIA_LNG = 78.9629
        private const val USER_AGENT = "SmartSaverAndroid/0.1 (on-device grocery comparison)"
    }
}
