package com.smartsaver.android.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.smartsaver.android.ui.theme.AppThemeMode
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

private class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

private class JvmAesGcmCipher : AesGcmCipher {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return "${encoder.encodeToString(cipher.iv)}:${encoder.encodeToString(encrypted)}"
    }

    override fun decrypt(ciphertext: String): String? {
        val parts = ciphertext.split(":", limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val decoder = Base64.getDecoder()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, decoder.decode(parts[0])))
            String(cipher.doFinal(decoder.decode(parts[1])), Charsets.UTF_8)
        }.getOrNull()
    }
}

class SecurePreferencesTest {
    @Test
    fun encryptedStringRoundTripPreservesValueAndNeverStoresPlaintext() = runTest {
        val store = InMemoryPreferencesDataStore()
        val prefs = SecurePreferences(store, JvmAesGcmCipher())

        prefs.putEncryptedString("smart_token", "jwt-secret-value")

        assertEquals("jwt-secret-value", prefs.getEncryptedString("smart_token"))
        var rawStored: String? = null
        store.updateData { current ->
            rawStored = current.asMap().values.firstOrNull()?.toString()
            current
        }
        assertNotEquals("jwt-secret-value", rawStored)
    }

    @Test
    fun decryptReturnsNullForMalformedCiphertext() = runTest {
        val cipher = JvmAesGcmCipher()
        assertNull(cipher.decrypt("not-valid-ciphertext"))
        assertNull(cipher.decrypt("abc:def"))
    }

    @Test
    fun sessionGenerationIncrementsMonotonicallyPerPlatform() = runTest {
        val prefs = SecurePreferences(InMemoryPreferencesDataStore(), JvmAesGcmCipher())

        assertEquals(0L, prefs.getSessionGeneration(PlatformId.BLINKIT))
        assertEquals(1L, prefs.incrementSessionGeneration(PlatformId.BLINKIT))
        assertEquals(2L, prefs.incrementSessionGeneration(PlatformId.BLINKIT))
        assertEquals(0L, prefs.getSessionGeneration(PlatformId.ZEPTO))
        assertEquals(1L, prefs.incrementSessionGeneration(PlatformId.ZEPTO))
    }

    @Test
    fun themeModeDefaultsToSystemAndRoundTripsAllOptions() = runTest {
        val prefs = SecurePreferences(InMemoryPreferencesDataStore(), JvmAesGcmCipher())

        assertEquals(AppThemeMode.SYSTEM, prefs.getThemeMode())
        assertEquals(AppThemeMode.SYSTEM, prefs.observeThemeMode().first())

        prefs.setThemeMode(AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, prefs.getThemeMode())
        assertEquals(AppThemeMode.DARK, prefs.observeThemeMode().first())

        prefs.setThemeMode(AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, prefs.getThemeMode())

        prefs.setThemeMode(AppThemeMode.SYSTEM)
        assertEquals(AppThemeMode.SYSTEM, prefs.getThemeMode())

        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromWireName("unexpected"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromWireName("DARK"))
    }

    @Test
    fun savedLoginPhoneNumberNormalizesAndEncryptsAtRest() = runTest {
        val store = InMemoryPreferencesDataStore()
        val prefs = SecurePreferences(store, JvmAesGcmCipher())

        assertNull(prefs.getSavedLoginPhoneNumber())

        prefs.setSavedLoginPhoneNumber("+91 98765-43210")
        assertEquals("9876543210", prefs.getSavedLoginPhoneNumber())

        var rawStored: String? = null
        store.updateData { current ->
            rawStored = current.asMap().values.firstOrNull()?.toString()
            current
        }
        assertNotEquals("9876543210", rawStored)

        prefs.setSavedLoginPhoneNumber(null)
        assertNull(prefs.getSavedLoginPhoneNumber())
    }
}
