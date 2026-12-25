package com.smartsaver.core.domain

import com.smartsaver.core.config.CompiledAllowlists
import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.model.AppHandoffSupport
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.StoreListingIds

enum class CheckoutHandoffMode {
    MODE_A_WEBVIEW,
    MODE_B_NATIVE_APP,
}

data class WebViewCheckoutPayload(
    val platformId: PlatformId,
    val checkoutUrl: String,
    val localStoragePreload: Map<String, String> = emptyMap(),
    val clearIndexedDbBeforeLoad: Boolean = false,
    val allowedNavigationSchemes: List<String> = emptyList(),
)

data class NativeCheckoutPayload(
    val platformId: PlatformId,
    val appHandoffSupport: AppHandoffSupport,
    val appHandoffNote: String? = null,
    val launchCandidates: List<String> = emptyList(),
    val androidPackages: List<String> = emptyList(),
    val iosUrlSchemes: List<String> = emptyList(),
    val storeListingIds: StoreListingIds = StoreListingIds(),
    val fallbackWebUrl: String? = null,
)

sealed interface CheckoutHandoffResult {
    data class WebViewReady(val payload: WebViewCheckoutPayload) : CheckoutHandoffResult
    data class NativeReady(val payload: NativeCheckoutPayload) : CheckoutHandoffResult
    data class Rejected(val platformId: PlatformId, val reason: String) : CheckoutHandoffResult
}

class CheckoutHandoffCoordinator(
    private val connectors: Map<PlatformId, StoreConnector>,
    private val configsByPlatform: Map<PlatformId, ProviderConfig>,
) {

    fun buildHandoff(
        platformId: PlatformId,
        syncResult: CheckoutSyncResult,
        context: StoreContext,
        mode: CheckoutHandoffMode,
    ): CheckoutHandoffResult {
        val connector = connectors[platformId]
            ?: return CheckoutHandoffResult.Rejected(platformId, "No connector registered for ${platformId.wireName}")
        val config = configsByPlatform[platformId]
            ?: return CheckoutHandoffResult.Rejected(platformId, "No config registered for ${platformId.wireName}")

        val descriptor = connector.buildCheckoutHandoff(syncResult, context)

        return when (mode) {
            CheckoutHandoffMode.MODE_A_WEBVIEW -> buildWebViewHandoff(platformId, config, descriptor)
            CheckoutHandoffMode.MODE_B_NATIVE_APP -> buildNativeHandoff(platformId, config, descriptor)
        }
    }

    private fun buildWebViewHandoff(
        platformId: PlatformId,
        config: ProviderConfig,
        descriptor: com.smartsaver.core.connectors.CheckoutHandoffDescriptor,
    ): CheckoutHandoffResult {
        if (!CompiledAllowlists.isOriginAllowed(platformId, descriptor.checkoutUrl)) {
            return CheckoutHandoffResult.Rejected(
                platformId = platformId,
                reason = "Checkout URL origin is not allowlisted: ${descriptor.checkoutUrl}",
            )
        }

        val allowedSchemes = config.webviewRules.allowNavigationSchemes
            .map(CompiledAllowlists::normalizeScheme)
            .filter(CompiledAllowlists::isNavigationSchemeAllowed)
            .distinct()

        return CheckoutHandoffResult.WebViewReady(
            WebViewCheckoutPayload(
                platformId = platformId,
                checkoutUrl = descriptor.checkoutUrl,
                localStoragePreload = descriptor.localStoragePreload,
                clearIndexedDbBeforeLoad = descriptor.clearIndexedDbBeforeLoad,
                allowedNavigationSchemes = allowedSchemes,
            ),
        )
    }

    private fun buildNativeHandoff(
        platformId: PlatformId,
        config: ProviderConfig,
        descriptor: com.smartsaver.core.connectors.CheckoutHandoffDescriptor,
    ): CheckoutHandoffResult {
        if (config.capabilities.appHandoffSupport == AppHandoffSupport.UNSUPPORTED) {
            return CheckoutHandoffResult.Rejected(
                platformId = platformId,
                reason = config.capabilities.appHandoffNote
                    ?: "Native app handoff is unsupported for ${platformId.wireName}",
            )
        }

        if (!CompiledAllowlists.isOriginAllowed(platformId, descriptor.checkoutUrl)) {
            return CheckoutHandoffResult.Rejected(
                platformId = platformId,
                reason = "Checkout URL origin is not allowlisted: ${descriptor.checkoutUrl}",
            )
        }

        val deepLinks = config.deepLinks
        val fallbackUrl = deepLinks.fallbackWebUrl?.takeIf {
            CompiledAllowlists.isOriginAllowed(platformId, it)
        }
        val candidates = buildList {
            descriptor.shareCartDeeplink?.takeIf { it.isNotBlank() }?.let { shareUrl ->
                val isAllowedShareUrl = CompiledAllowlists.isOriginAllowed(platformId, shareUrl) ||
                    deepLinks.iosUrlSchemes.any { scheme ->
                        shareUrl.startsWith(scheme, ignoreCase = true)
                    }
                if (isAllowedShareUrl) {
                    add(shareUrl)
                }
            }
            deepLinks.checkoutCandidates.forEach { candidate ->
                if (CompiledAllowlists.isOriginAllowed(platformId, candidate)) {
                    add(candidate)
                }
            }
            deepLinks.appHomeUrl?.takeIf {
                CompiledAllowlists.isOriginAllowed(platformId, it)
            }?.let(this::add)
            fallbackUrl?.let(this::add)
        }.distinct()

        return CheckoutHandoffResult.NativeReady(
            NativeCheckoutPayload(
                platformId = platformId,
                appHandoffSupport = config.capabilities.appHandoffSupport,
                appHandoffNote = descriptor.appHandoffNote ?: config.capabilities.appHandoffNote,
                launchCandidates = candidates,
                androidPackages = deepLinks.androidPackages,
                iosUrlSchemes = deepLinks.iosUrlSchemes,
                storeListingIds = deepLinks.storeListingIds,
                fallbackWebUrl = fallbackUrl,
            ),
        )
    }
}
