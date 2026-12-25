package com.smartsaver.android.features.accounts

import com.smartsaver.android.data.StoreCatalog
import com.smartsaver.core.connectors.AccountPreferences
import com.smartsaver.core.model.PlatformId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StoreAccountState(
    val platformId: PlatformId,
    val isConnected: Boolean = false,
    val sessionGeneration: Long = 0L,
    val membershipTier: String = "None",
    val includeWalletCredit: Boolean = false,
    val lastSyncedLabel: String = "Guest mode",
) {
    fun toAccountPreferences(): AccountPreferences = AccountPreferences(
        isSignedIn = isConnected,
        manualMembershipTier = membershipTier.takeIf { it != "None" },
        includeWalletCredit = includeWalletCredit,
    )
}

data class AccountsUiState(
    val accounts: Map<PlatformId, StoreAccountState> = StoreCatalog.activeM1Platforms.associateWith {
        StoreAccountState(platformId = it)
    },
    val coachingStore: PlatformId? = null,
    val signInStore: PlatformId? = null,
) {
    fun sessionGenerations(): Map<PlatformId, Long> =
        accounts.mapValues { (_, state) -> state.sessionGeneration }

    fun preferencesByPlatform(): Map<PlatformId, AccountPreferences> =
        accounts.mapValues { (_, state) -> state.toAccountPreferences() }
}

interface AccountSessionStore {
    suspend fun getSessionGeneration(platformId: PlatformId): Long = 0L
    suspend fun incrementSessionGeneration(platformId: PlatformId): Long
    suspend fun clearCookies(platformId: PlatformId)
}

object NoOpAccountSessionStore : AccountSessionStore {
    private val counters = mutableMapOf<PlatformId, Long>()
    override suspend fun getSessionGeneration(platformId: PlatformId): Long =
        counters[platformId] ?: 0L
    override suspend fun incrementSessionGeneration(platformId: PlatformId): Long {
        val next = (counters[platformId] ?: 0L) + 1L
        counters[platformId] = next
        return next
    }
    override suspend fun clearCookies(platformId: PlatformId) = Unit
}

class AccountsViewModel(
    private val sessionStore: AccountSessionStore = NoOpAccountSessionStore,
    private val scope: CoroutineScope,
) {
    private val _uiState = MutableStateFlow(AccountsUiState())
    val uiState: StateFlow<AccountsUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            val hydrated = StoreCatalog.activeM1Platforms.associateWith { platformId ->
                val gen = runCatching { sessionStore.getSessionGeneration(platformId) }.getOrDefault(0L)
                StoreAccountState(platformId = platformId, sessionGeneration = gen)
            }
            _uiState.update { state ->
                val merged = hydrated.mapValues { (platformId, base) ->
                    val existing = state.accounts[platformId] ?: base
                    existing.copy(sessionGeneration = maxOf(existing.sessionGeneration, base.sessionGeneration))
                }
                state.copy(accounts = merged)
            }
        }
    }

    fun openCoachingSheet(platformId: PlatformId) {
        _uiState.update { it.copy(coachingStore = platformId) }
    }

    fun dismissCoachingSheet() {
        _uiState.update { it.copy(coachingStore = null) }
    }

    fun proceedToWebViewSignIn() {
        _uiState.update { it.copy(signInStore = it.coachingStore, coachingStore = null) }
    }

    fun dismissSignInSheet() {
        _uiState.update { it.copy(signInStore = null) }
    }

    fun confirmSignedIn(platformId: PlatformId) {
        _uiState.update { state ->
            val current = state.accounts[platformId] ?: StoreAccountState(platformId)
            val updated = current.copy(
                isConnected = true,
                lastSyncedLabel = "Connected on device",
            )
            state.copy(
                accounts = state.accounts + (platformId to updated),
                signInStore = null,
            )
        }
    }

    fun disconnect(platformId: PlatformId, onCompleted: () -> Unit = {}) {
        scope.launch {
            val nextGeneration = sessionStore.incrementSessionGeneration(platformId)
            sessionStore.clearCookies(platformId)
            _uiState.update { state ->
                val current = state.accounts[platformId] ?: StoreAccountState(platformId)
                val updated = current.copy(
                    isConnected = false,
                    sessionGeneration = maxOf(current.sessionGeneration + 1L, nextGeneration),
                    includeWalletCredit = false,
                    lastSyncedLabel = "Guest mode",
                )
                state.copy(accounts = state.accounts + (platformId to updated))
            }
            onCompleted()
        }
    }

    fun setMembershipTier(platformId: PlatformId, tier: String) {
        _uiState.update { state ->
            val current = state.accounts[platformId] ?: StoreAccountState(platformId)
            state.copy(accounts = state.accounts + (platformId to current.copy(membershipTier = tier)))
        }
    }

    fun toggleWalletCredit(platformId: PlatformId, enabled: Boolean) {
        _uiState.update { state ->
            val current = state.accounts[platformId] ?: StoreAccountState(platformId)
            state.copy(accounts = state.accounts + (platformId to current.copy(includeWalletCredit = enabled)))
        }
    }
}
