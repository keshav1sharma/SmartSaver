package com.smartsaver.android

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SentryBootstrapTest {
    @Test
    fun skipsInitializationWhenDsnIsNullOrBlank() {
        var initialized = false

        assertFalse(SentryBootstrap.shouldInitialize(null))
        assertFalse(SentryBootstrap.shouldInitialize(""))
        assertFalse(SentryBootstrap.shouldInitialize("   "))

        assertFalse(SentryBootstrap.initIfConfigured(null) { initialized = true })
        assertFalse(SentryBootstrap.initIfConfigured("") { initialized = true })
        assertFalse(SentryBootstrap.initIfConfigured(" \t\n ") { initialized = true })
        assertFalse(initialized)
    }

    @Test
    fun initializesWithTrimmedDsnWhenConfigured() {
        var capturedDsn: String? = null
        val dsn = "https://public@example.ingest.sentry.io/123"

        assertTrue(SentryBootstrap.shouldInitialize(dsn))
        assertTrue(SentryBootstrap.initIfConfigured("  $dsn  ") { capturedDsn = it })
        assertEquals(dsn, capturedDsn)
    }
}
