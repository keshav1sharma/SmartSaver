package com.smartsaver.android.data

import com.smartsaver.core.connectors.DeliveryPin

object IndianLocalities {
    val presets: List<DeliveryPin> = listOf(
        DeliveryPin(
            addressId = "blr-indiranagar-560038",
            label = "Indiranagar",
            lat = 12.9784,
            lng = 77.6408,
            pincode = "560038",
            formattedAddress = "100 Feet Road, Indiranagar, Bengaluru 560038",
            city = "Bengaluru",
        ),
        DeliveryPin(
            addressId = "blr-koramangala-560034",
            label = "Koramangala",
            lat = 12.9352,
            lng = 77.6245,
            pincode = "560034",
            formattedAddress = "4th Block, Koramangala, Bengaluru 560034",
            city = "Bengaluru",
        ),
        DeliveryPin(
            addressId = "mum-bandra-400050",
            label = "Bandra West",
            lat = 19.0596,
            lng = 72.8295,
            pincode = "400050",
            formattedAddress = "Linking Road, Bandra West, Mumbai 400050",
            city = "Mumbai",
        ),
        DeliveryPin(
            addressId = "del-saket-110017",
            label = "Saket",
            lat = 28.5245,
            lng = 77.2066,
            pincode = "110017",
            formattedAddress = "Press Enclave Marg, Saket, New Delhi 110017",
            city = "New Delhi",
        ),
        DeliveryPin(
            addressId = "ggn-dlf4-122009",
            label = "DLF Phase 4",
            lat = 28.4675,
            lng = 77.0811,
            pincode = "122009",
            formattedAddress = "Galleria Market, DLF Phase 4, Gurugram 122009",
            city = "Gurugram",
        ),
    )

    val defaultPin: DeliveryPin = presets.first()
}

data class PlaceSuggestion(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val sessionToken: String,
    val resolvedPin: DeliveryPin,
    val needsDetailsLookup: Boolean = false,
)

interface PlacesAutocompleteClient {
    suspend fun autocomplete(query: String, sessionToken: String): List<PlaceSuggestion>
    suspend fun reverseGeocode(lat: Double, lng: Double): DeliveryPin? = null
    suspend fun resolveSuggestion(suggestion: PlaceSuggestion): DeliveryPin = suggestion.resolvedPin
}

class LocalPlacesAutocompleteClient : PlacesAutocompleteClient {
    override suspend fun autocomplete(query: String, sessionToken: String): List<PlaceSuggestion> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return IndianLocalities.presets
            .filter { pin ->
                pin.label.lowercase().contains(needle) ||
                    pin.city.lowercase().contains(needle) ||
                    pin.pincode.contains(needle) ||
                    pin.formattedAddress.lowercase().contains(needle)
            }
            .map { pin ->
                PlaceSuggestion(
                    placeId = pin.addressId,
                    primaryText = "${pin.label}, ${pin.city}",
                    secondaryText = "${pin.formattedAddress}",
                    sessionToken = sessionToken,
                    resolvedPin = pin,
                )
            }
    }
}
