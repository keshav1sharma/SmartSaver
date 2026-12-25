package com.smartsaver.core.config

import com.smartsaver.core.model.KnobSpec
import com.smartsaver.core.model.ProviderConfig
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

sealed interface VerificationResult {
    data class Accepted(val config: ProviderConfig) : VerificationResult
    data class Rejected(val reason: String) : VerificationResult
}

object ProviderConfigVerifier {
    const val SUPPORTED_SCHEMA_VERSION = 1

    fun verify(config: ProviderConfig, storedPublishSeq: Long? = null): VerificationResult {
        if (config.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            return VerificationResult.Rejected(
                "Unsupported schema_version=${config.schemaVersion}, expected $SUPPORTED_SCHEMA_VERSION",
            )
        }

        if (config.publishSeq < 1L) {
            return VerificationResult.Rejected(
                "Invalid publish_seq=${config.publishSeq} for ${config.platformId.wireName}: must be >= 1",
            )
        }

        if (storedPublishSeq != null && config.publishSeq <= storedPublishSeq) {
            return VerificationResult.Rejected(
                "Rollback rejected for ${config.platformId.wireName}: publish_seq=${config.publishSeq} <= stored=$storedPublishSeq",
            )
        }

        val fees = config.feeSlabs
        if (fees.minOrderPaise < 0L ||
            fees.freeDeliveryThresholdPaise < 0L ||
            fees.baseDeliveryFeePaise < 0L ||
            fees.smallCartThresholdPaise < 0L ||
            fees.smallCartFeePaise < 0L ||
            fees.handlingFeePaise < 0L
        ) {
            return VerificationResult.Rejected("fee_slabs values must be non-negative")
        }

        if (config.rateLimits.maxConcurrentRequests < 1) {
            return VerificationResult.Rejected("rate_limits.max_concurrent_requests must be >= 1")
        }

        if (config.allowedOrigins.isEmpty()) {
            return VerificationResult.Rejected("allowed_origins must not be empty")
        }

        val effectiveOrigins = mutableSetOf<String>()
        for (rawOrigin in config.allowedOrigins) {
            val origin = CompiledAllowlists.extractHttpsOrigin(rawOrigin)
                ?: return VerificationResult.Rejected("Invalid allowed_origin: $rawOrigin")
            if (!CompiledAllowlists.isOriginAllowed(config.platformId, origin)) {
                return VerificationResult.Rejected(
                    "Origin $origin is not in compiled allowlist for ${config.platformId.wireName}",
                )
            }
            effectiveOrigins += origin
        }

        for (retryOrigin in config.failover.retryOrigins) {
            val origin = CompiledAllowlists.extractHttpsOrigin(retryOrigin)
            if (origin == null ||
                retryOrigin.trim().removeSuffix("/") != origin ||
                !CompiledAllowlists.isOriginAllowed(config.platformId, origin) ||
                origin !in effectiveOrigins
            ) {
                return VerificationResult.Rejected(
                    "Failover retry_origin $retryOrigin must be an allowlisted origin in allowed_origins for ${config.platformId.wireName}",
                )
            }
        }

        for (candidate in config.deepLinks.checkoutCandidates) {
            val origin = CompiledAllowlists.extractHttpsOrigin(candidate)
            if (origin == null ||
                !CompiledAllowlists.isOriginAllowed(config.platformId, origin) ||
                origin !in effectiveOrigins
            ) {
                return VerificationResult.Rejected(
                    "Checkout candidate URL rejected for ${config.platformId.wireName}: $candidate",
                )
            }
        }

        config.deepLinks.fallbackWebUrl?.let { fallbackUrl ->
            val origin = CompiledAllowlists.extractHttpsOrigin(fallbackUrl)
            if (origin == null ||
                !CompiledAllowlists.isOriginAllowed(config.platformId, origin) ||
                origin !in effectiveOrigins
            ) {
                return VerificationResult.Rejected(
                    "Fallback web URL rejected for ${config.platformId.wireName}: $fallbackUrl",
                )
            }
        }

        config.deepLinks.appHomeUrl?.let { homeUrl ->
            val origin = CompiledAllowlists.extractHttpsOrigin(homeUrl)
            if (origin == null ||
                !CompiledAllowlists.isOriginAllowed(config.platformId, origin) ||
                origin !in effectiveOrigins
            ) {
                return VerificationResult.Rejected(
                    "App home URL rejected for ${config.platformId.wireName}: $homeUrl",
                )
            }
        }

        for (scheme in config.webviewRules.allowNavigationSchemes) {
            if (!CompiledAllowlists.isNavigationSchemeAllowed(scheme)) {
                return VerificationResult.Rejected("Disallowed navigation scheme: $scheme")
            }
        }

        val bundledFloors = CompiledAllowlists.MIN_KNOB_FLOORS[config.platformId].orEmpty()
        for ((name, requiredFloor) in bundledFloors) {
            val spec = config.knobs[name]
                ?: return VerificationResult.Rejected(
                    "Missing required knob '$name' with bundled min_floor '$requiredFloor' for ${config.platformId.wireName}",
                )
            val knobError = validateKnob(name, spec, bundledMinFloor = requiredFloor)
            if (knobError != null) {
                return VerificationResult.Rejected(knobError)
            }
        }

        for ((name, spec) in config.knobs) {
            if (name in bundledFloors) continue
            val knobError = validateKnob(name, spec, bundledMinFloor = null)
            if (knobError != null) {
                return VerificationResult.Rejected(knobError)
            }
        }

        return VerificationResult.Accepted(config)
    }

    private fun validateKnob(name: String, spec: KnobSpec, bundledMinFloor: String?): String? {
        val primitive = spec.value as? JsonPrimitive
            ?: return "Knob '$name' must be a scalar primitive"

        return when (spec.type) {
            "int" -> {
                if (primitive.isString) return "Knob '$name' must be an integer, got string"
                val content = primitive.content
                if (content == "true" || content == "false" || content.contains('.')) {
                    return "Knob '$name' must be an integer, got $content"
                }
                val intVal = primitive.longOrNull
                    ?: return "Knob '$name' is not a valid integer: $content"
                if (spec.min != null && intVal < spec.min) {
                    return "Knob '$name' value $intVal is below min ${spec.min}"
                }
                if (spec.max != null && intVal > spec.max) {
                    return "Knob '$name' value $intVal exceeds max ${spec.max}"
                }
                null
            }

            "regex" -> {
                if (!primitive.isString) return "Knob '$name' must be a string"
                val strVal = primitive.content
                spec.pattern?.let { pattern ->
                    val regex = runCatching { Regex(pattern) }.getOrNull()
                        ?: return "Knob '$name' has invalid regex pattern: $pattern"
                    if (!regex.matches(strVal)) {
                        return "Knob '$name' value '$strVal' does not match pattern '$pattern'"
                    }
                }
                val effectiveFloor = listOfNotNull(bundledMinFloor, spec.minFloor)
                    .reduceOrNull { acc, candidate ->
                        val cmp = compareSemver(acc, candidate)
                            ?: return "Knob '$name' has invalid min_floor '$candidate'"
                        if (cmp >= 0) acc else candidate
                    }
                effectiveFloor?.let { floor ->
                    val cmp = compareSemver(strVal, floor)
                        ?: return "Knob '$name' value '$strVal' cannot be compared to min_floor '$floor'"
                    if (cmp < 0) {
                        return "Knob '$name' value '$strVal' is below min_floor '$floor'"
                    }
                }
                null
            }

            else -> "Knob '$name' has unsupported type '${spec.type}'"
        }
    }

    internal fun compareSemver(left: String, right: String): Int? {
        val leftParts = parseSemverParts(left) ?: return null
        val rightParts = parseSemverParts(right) ?: return null
        val maxLen = maxOf(leftParts.size, rightParts.size)
        for (i in 0 until maxLen) {
            val l = leftParts.getOrElse(i) { 0 }
            val r = rightParts.getOrElse(i) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun parseSemverParts(version: String): List<Int>? {
        val parts = version.trim().split('.')
        if (parts.isEmpty()) return null
        return parts.map { part ->
            if (part.isEmpty() || !part.all(Char::isDigit)) return null
            part.toIntOrNull() ?: return null
        }
    }
}
