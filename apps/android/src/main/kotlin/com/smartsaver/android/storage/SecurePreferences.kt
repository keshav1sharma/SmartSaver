package com.smartsaver.android.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smartsaver.android.ui.theme.AppThemeMode
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.smartSaverDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "smartsaver_secure_prefs",
)

interface AesGcmCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String?
}

class AndroidKeystoreAesGcmCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : AesGcmCipher {

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return "${encoder.encodeToString(iv)}:${encoder.encodeToString(encrypted)}"
    }

    override fun decrypt(ciphertext: String): String? {
        val parts = ciphertext.split(":", limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(parts[0])
            val payload = decoder.decode(parts[1])
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "smartsaver_prefs_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

class SecurePreferences(
    private val dataStore: DataStore<Preferences>,
    private val cipher: AesGcmCipher = AndroidKeystoreAesGcmCipher(),
) {
    constructor(context: Context) : this(context.smartSaverDataStore, AndroidKeystoreAesGcmCipher())

    suspend fun putEncryptedString(key: String, value: String) {
        val prefKey = stringPreferencesKey(key)
        val encoded = cipher.encrypt(value)
        dataStore.edit { prefs -> prefs[prefKey] = encoded }
    }

    suspend fun getEncryptedString(key: String): String? {
        val prefKey = stringPreferencesKey(key)
        val encoded = dataStore.data.first()[prefKey] ?: return null
        return cipher.decrypt(encoded)
    }

    fun observeEncryptedString(key: String): Flow<String?> {
        val prefKey = stringPreferencesKey(key)
        return dataStore.data.map { prefs -> prefs[prefKey]?.let(cipher::decrypt) }
    }

    suspend fun remove(key: String) {
        val prefKey = stringPreferencesKey(key)
        dataStore.edit { prefs -> prefs.remove(prefKey) }
    }

    suspend fun getSessionGeneration(platformId: PlatformId): Long {
        val prefKey = sessionGenerationKey(platformId)
        return dataStore.data.first()[prefKey] ?: 0L
    }

    suspend fun incrementSessionGeneration(platformId: PlatformId): Long {
        val prefKey = sessionGenerationKey(platformId)
        var next = 0L
        dataStore.edit { prefs ->
            next = (prefs[prefKey] ?: 0L) + 1L
            prefs[prefKey] = next
        }
        return next
    }

    suspend fun getBackendBaseUrl(): String? =
        dataStore.data.first()[BACKEND_BASE_URL_KEY]?.takeIf { it.isNotBlank() }

    suspend fun setBackendBaseUrl(url: String?) {
        val normalized = url?.trim()?.trimEnd('/').orEmpty()
        dataStore.edit { prefs ->
            if (normalized.isEmpty()) {
                prefs.remove(BACKEND_BASE_URL_KEY)
            } else {
                prefs[BACKEND_BASE_URL_KEY] = normalized
            }
        }
    }

    suspend fun getSavedDeliveryPin(): DeliveryPin? {
        val raw = getEncryptedString(SAVED_DELIVERY_PIN_KEY) ?: return null
        return runCatching { pinJson.decodeFromString<DeliveryPin>(raw) }.getOrNull()
    }

    suspend fun setSavedDeliveryPin(pin: DeliveryPin) {
        putEncryptedString(SAVED_DELIVERY_PIN_KEY, pinJson.encodeToString(pin))
    }

    suspend fun getSavedLoginPhoneNumber(): String? =
        getEncryptedString(SAVED_LOGIN_PHONE_KEY)?.let(::normalizeIndianMobile)?.takeIf { it.isNotEmpty() }

    suspend fun setSavedLoginPhoneNumber(phone: String?) {
        val normalized = phone?.let(::normalizeIndianMobile).orEmpty()
        if (normalized.isEmpty()) {
            remove(SAVED_LOGIN_PHONE_KEY)
        } else {
            putEncryptedString(SAVED_LOGIN_PHONE_KEY, normalized)
        }
    }

    suspend fun getThemeMode(): AppThemeMode =
        AppThemeMode.fromWireName(dataStore.data.first()[THEME_MODE_KEY])

    fun observeThemeMode(): Flow<AppThemeMode> =
        dataStore.data.map { prefs -> AppThemeMode.fromWireName(prefs[THEME_MODE_KEY]) }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { prefs -> prefs[THEME_MODE_KEY] = mode.wireName }
    }

    private fun sessionGenerationKey(platformId: PlatformId) =
        longPreferencesKey("session_generation_${platformId.wireName}")

    companion object {
        private val BACKEND_BASE_URL_KEY = stringPreferencesKey("backend_base_url")
        private val THEME_MODE_KEY = stringPreferencesKey("app_theme_mode")
        private const val SAVED_DELIVERY_PIN_KEY = "saved_delivery_pin"
        private const val SAVED_LOGIN_PHONE_KEY = "saved_login_phone_number"
        private val pinJson = Json { ignoreUnknownKeys = true }

        internal fun normalizeIndianMobile(raw: String): String {
            val digits = raw.filter(Char::isDigit)
            return when {
                digits.length == 10 -> digits
                digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
                digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
                digits.length > 10 -> digits.takeLast(10)
                else -> digits
            }
        }
    }
}
