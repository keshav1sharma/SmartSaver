package com.smartsaver.android.features.accounts

import com.smartsaver.core.connectors.DeliveryPin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlinkitPreloadTest {
    @Test
    fun buildBlinkitLocationJsonMatchesExpectedCoordsSchema() {
        val pin = DeliveryPin(
            addressId = "addr-1",
            label = "Sector 48, Gurugram",
            lat = 28.4123,
            lng = 77.0412,
            pincode = "122018",
            formattedAddress = "D-68, Sector 48, Gurugram",
            city = "Gurugram",
        )

        val root = Json.parseToJsonElement(buildBlinkitLocationJson(pin)).jsonObject
        val coords = root.getValue("coords").jsonObject

        assertEquals(false, coords.getValue("isDefault").jsonPrimitive.boolean)
        assertEquals(28.4123, coords.getValue("lat").jsonPrimitive.double, 0.0001)
        assertEquals(77.0412, coords.getValue("lon").jsonPrimitive.double, 0.0001)
        assertEquals("Sector 48, Gurugram", coords.getValue("locality").jsonPrimitive.content)
        assertEquals(0, coords.getValue("id").jsonPrimitive.int)
        assertEquals(false, coords.getValue("isTopCity").jsonPrimitive.boolean)
        assertEquals("Gurugram", coords.getValue("cityName").jsonPrimitive.content)
        assertEquals("D-68, Sector 48, Gurugram", coords.getValue("landmark").jsonPrimitive.content)
        assertEquals(JsonNull, coords.getValue("addressId"))
    }

    @Test
    fun buildBlinkitPreloadHtmlInjectsEscapedLocationAndClearsCart() {
        val pin = DeliveryPin(
            addressId = "addr-2",
            label = "O'Brien's <Hub> & Co",
            lat = 12.9716,
            lng = 77.5946,
            pincode = "560038",
            formattedAddress = "Indiranagar \"100ft\", Bengaluru",
            city = "Bengaluru",
        )

        val html = buildBlinkitPreloadHtml(pin, "https://blinkit.com/")

        assertTrue(html.contains("localStorage.removeItem('cart');"))
        assertTrue(html.contains("localStorage.setItem('location',"))
        assertTrue(html.contains("O&#39;Brien&#39;s &lt;Hub&gt; &amp; Co"))
        assertFalse(html.contains("O'Brien's <Hub> & Co"))
        assertTrue(html.contains("Continue on web"))
        assertTrue(html.contains("window.location.replace(\"https://blinkit.com/\");"))
    }

    @Test
    fun buildBlinkitPreloadHtmlWithoutPinClearsCartOnly() {
        val html = buildBlinkitPreloadHtml(null, "https://blinkit.com/")

        assertTrue(html.contains("localStorage.removeItem('cart');"))
        assertFalse(html.contains("localStorage.setItem('location',"))
        assertTrue(html.contains("Choose your delivery location after the store opens."))
    }
}
