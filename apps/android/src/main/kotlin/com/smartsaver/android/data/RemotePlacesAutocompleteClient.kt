package com.smartsaver.android.data

import com.smartsaver.core.connectors.DeliveryPin
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLQueryComponent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

class RemotePlacesAutocompleteClient(
    private val httpClient: HttpClient,
    private val fallback: PlacesAutocompleteClient = LocalPlacesAutocompleteClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) : PlacesAutocompleteClient {

    override suspend fun autocomplete(query: String, sessionToken: String): List<PlaceSuggestion> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()

        val remote = try {
            if (PINCODE_REGEX.matches(trimmed)) {
                searchNominatim(trimmed, sessionToken)
            } else {
                searchPhoton(trimmed, sessionToken).ifEmpty {
                    searchNominatim(trimmed, sessionToken)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }

        if (remote.isNotEmpty()) return remote
        return fallback.autocomplete(trimmed, sessionToken)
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

    companion object {
        private val PINCODE_REGEX = Regex("^\\d{6}$")
        private const val INDIA_LAT = 20.5937
        private const val INDIA_LNG = 78.9629
        private const val USER_AGENT = "SmartSaverAndroid/0.1 (on-device grocery comparison)"
    }
}
