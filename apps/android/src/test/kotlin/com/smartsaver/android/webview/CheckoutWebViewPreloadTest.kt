package com.smartsaver.android.webview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutWebViewPreloadTest {
    @Test
    fun buildLocalStoragePreloadHtmlInjectsAllEntriesAndReadySignal() {
        val entries = linkedMapOf(
            "location" to """{"coords":{"lat":28.413,"lon":77.0354,"locality":"Sector 48"}}""",
            "cart" to """{"count":1,"items":{"23343":{"product":{"product_id":23343,"unit":"500 g"},"quantity":1}},"cartItems":{}}""",
        )

        val html = CheckoutWebViewActivity.buildLocalStoragePreloadHtml(
            storeName = "Blinkit",
            entries = entries,
        )

        assertTrue(html.contains("window.localStorage.setItem(\"location\""))
        assertTrue(html.contains("window.localStorage.setItem(\"cart\""))
        assertTrue(html.contains("console.log(\"${CheckoutWebViewActivity.PRELOAD_READY_SIGNAL}\")"))
        assertTrue(html.contains("Preparing your Blinkit cart"))
    }

    @Test
    fun buildLocalStoragePreloadHtmlEscapesScriptBreakoutsAndHtml() {
        val entries = mapOf(
            "cart" to """{"note":"</script><img src=x onerror=alert(1)>"}""",
        )

        val html = CheckoutWebViewActivity.buildLocalStoragePreloadHtml(
            storeName = "Store <Test> & \"Co\"",
            entries = entries,
        )

        assertFalse(html.contains("</script><img"))
        assertTrue(html.contains("\\u003c/script\\u003e"))
        assertTrue(html.contains("Store &lt;Test&gt; &amp; &quot;Co&quot;"))
    }
}
