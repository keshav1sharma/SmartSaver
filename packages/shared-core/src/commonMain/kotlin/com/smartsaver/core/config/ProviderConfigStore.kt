package com.smartsaver.core.config

import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ProviderConfigStore(
    private val database: SmartSaverDatabase,
    private val json: Json = DefaultJson,
) {
    fun getStoredPublishSeq(platformId: PlatformId): Long? =
        database.smartSaverQueries
            .selectCachedProviderConfig(platformId.wireName)
            .executeAsOneOrNull()
            ?.publish_seq

    fun saveIfValid(
        config: ProviderConfig,
        etag: String? = null,
        verifiedAtEpochMs: Long = Clock.System.now().toEpochMilliseconds(),
    ): VerificationResult {
        val storedSeq = getStoredPublishSeq(config.platformId)
        val result = ProviderConfigVerifier.verify(config, storedPublishSeq = storedSeq)
        if (result is VerificationResult.Accepted) {
            val encoded = json.encodeToString(result.config)
            database.smartSaverQueries.upsertCachedProviderConfig(
                platform_id = result.config.platformId.wireName,
                schema_version = result.config.schemaVersion.toLong(),
                publish_seq = result.config.publishSeq,
                config_json = encoded,
                etag = etag,
                verified_at = verifiedAtEpochMs,
            )
        }
        return result
    }

    fun saveJsonIfValid(
        rawJson: String,
        etag: String? = null,
        verifiedAtEpochMs: Long = Clock.System.now().toEpochMilliseconds(),
    ): VerificationResult {
        val decoded = runCatching { json.decodeFromString<ProviderConfig>(rawJson) }
            .getOrElse { error ->
                return VerificationResult.Rejected("Invalid ProviderConfig JSON: ${error.message}")
            }
        return saveIfValid(decoded, etag = etag, verifiedAtEpochMs = verifiedAtEpochMs)
    }

    fun get(platformId: PlatformId): ProviderConfig? {
        val row = database.smartSaverQueries
            .selectCachedProviderConfig(platformId.wireName)
            .executeAsOneOrNull()
            ?: return null
        return json.decodeFromString<ProviderConfig>(row.config_json)
    }

    fun getAll(): List<ProviderConfig> =
        database.smartSaverQueries
            .selectAllCachedProviderConfigs()
            .executeAsList()
            .map { row -> json.decodeFromString<ProviderConfig>(row.config_json) }

    companion object {
        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
