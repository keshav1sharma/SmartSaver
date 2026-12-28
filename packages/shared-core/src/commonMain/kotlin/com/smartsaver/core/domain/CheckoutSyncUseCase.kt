package com.smartsaver.core.domain

import com.smartsaver.core.connectors.CheckoutSyncResult
import com.smartsaver.core.connectors.DeliveryPin
import com.smartsaver.core.connectors.DesiredCartItem
import com.smartsaver.core.connectors.PreExistingCartItem
import com.smartsaver.core.connectors.StoreConnector
import com.smartsaver.core.connectors.StoreContext
import com.smartsaver.core.db.SmartSaverDatabase
import com.smartsaver.core.model.CartTransferMode
import com.smartsaver.core.model.PlatformId
import com.smartsaver.core.model.PreExistingCartPolicy
import com.smartsaver.core.model.ProviderConfig
import com.smartsaver.core.model.ShadowCartLedger
import com.smartsaver.core.model.ShadowCartState
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface ShadowCartLedgerStore {
    fun save(ledger: ShadowCartLedger)
    fun get(basketId: String, platformId: PlatformId): ShadowCartLedger?
    fun getPendingReverts(): List<ShadowCartLedger>
}

class SqlDelightShadowCartLedgerStore(
    private val database: SmartSaverDatabase,
) : ShadowCartLedgerStore {

    override fun save(ledger: ShadowCartLedger) {
        database.smartSaverQueries.transaction {
            if (database.smartSaverQueries.selectBasket(ledger.basketId).executeAsOneOrNull() == null) {
                database.smartSaverQueries.upsertBasket(
                    basket_id = ledger.basketId,
                    source_platform = ledger.platformId.wireName,
                    source_cart_hash = null,
                    prior_assignment_snapshot_json = null,
                )
            }
            database.smartSaverQueries.upsertShadowCartLedger(
                basket_id = ledger.basketId,
                platform_id = ledger.platformId.wireName,
                pre_existing_cart_policy = ledger.preExistingCartPolicy.wireName(),
                pre_existing_items_snapshot = ledger.preExistingItemsSnapshot,
                mirrored_mutations = ledger.mirroredMutations,
                state = ledger.state.wireName(),
            )
        }
    }

    override fun get(basketId: String, platformId: PlatformId): ShadowCartLedger? {
        val row = database.smartSaverQueries
            .selectShadowCartLedger(basketId, platformId.wireName)
            .executeAsOneOrNull()
            ?: return null
        return row.toModel()
    }

    override fun getPendingReverts(): List<ShadowCartLedger> =
        database.smartSaverQueries
            .selectPendingShadowCartLedgers()
            .executeAsList()
            .mapNotNull { it.toModel() }

    private fun com.smartsaver.core.db.Shadow_cart_ledger.toModel(): ShadowCartLedger? {
        val platform = PlatformId.fromWireName(platform_id) ?: return null
        val policy = PreExistingCartPolicy.entries.firstOrNull {
            it.wireName() == pre_existing_cart_policy
        } ?: PreExistingCartPolicy.UNTOUCHED
        val parsedState = ShadowCartState.entries.firstOrNull {
            it.wireName() == state
        } ?: ShadowCartState.PENDING_REVERT
        return ShadowCartLedger(
            basketId = basket_id,
            platformId = platform,
            preExistingCartPolicy = policy,
            preExistingItemsSnapshot = pre_existing_items_snapshot,
            mirroredMutations = mirrored_mutations,
            state = parsedState,
        )
    }

    private fun PreExistingCartPolicy.wireName(): String = name.lowercase()
    private fun ShadowCartState.wireName(): String = name.lowercase()
}

sealed interface CheckoutSyncOutcome {
    data object RefusedEmptyLane : CheckoutSyncOutcome
    data class ExistingCartConflict(
        val platformId: PlatformId,
        val existingItems: List<PreExistingCartItem>,
    ) : CheckoutSyncOutcome
    data class Synced(
        val result: CheckoutSyncResult,
        val ledger: ShadowCartLedger? = null,
    ) : CheckoutSyncOutcome
    data class Cancelled(val platformId: PlatformId) : CheckoutSyncOutcome
    data class Failed(val platformId: PlatformId, val reason: String) : CheckoutSyncOutcome
}

data class RecoveryReport(
    val revertedLedgers: List<ShadowCartLedger>,
    val failedLedgers: Map<String, String>,
)

class CheckoutSyncUseCase(
    private val connectors: Map<PlatformId, StoreConnector>,
    private val configsByPlatform: Map<PlatformId, ProviderConfig>,
    private val ledgerStore: ShadowCartLedgerStore,
    private val json: Json = DefaultJson,
) {

    suspend fun syncSingleLane(
        basketId: String,
        platformId: PlatformId,
        items: List<DesiredCartItem>,
        context: StoreContext,
        pin: DeliveryPin,
        policy: PreExistingCartPolicy? = null,
    ): CheckoutSyncOutcome {
        if (items.isEmpty()) {
            return CheckoutSyncOutcome.RefusedEmptyLane
        }
        if (policy == PreExistingCartPolicy.SKIPPED) {
            return CheckoutSyncOutcome.Cancelled(platformId)
        }

        val connector = connectors[platformId]
            ?: return CheckoutSyncOutcome.Failed(platformId, "No connector registered for ${platformId.wireName}")
        val config = configsByPlatform[platformId]
            ?: return CheckoutSyncOutcome.Failed(platformId, "No config registered for ${platformId.wireName}")

        return when (config.capabilities.cartTransferMode) {
            CartTransferMode.SERVER_REST -> syncServerRestLane(
                basketId = basketId,
                platformId = platformId,
                connector = connector,
                items = items,
                context = context,
                pin = pin,
                requestedPolicy = policy,
            )

            CartTransferMode.LOCAL_STORAGE_PRELOAD,
            CartTransferMode.SHARE_CART_DEEPLINK,
            -> syncStatelessLane(
                platformId = platformId,
                connector = connector,
                items = items,
                context = context,
                pin = pin,
                policy = policy ?: PreExistingCartPolicy.UNTOUCHED,
            )
        }
    }

    private suspend fun syncServerRestLane(
        basketId: String,
        platformId: PlatformId,
        connector: StoreConnector,
        items: List<DesiredCartItem>,
        context: StoreContext,
        pin: DeliveryPin,
        requestedPolicy: PreExistingCartPolicy?,
    ): CheckoutSyncOutcome {
        val existingItems = connector.readExistingCart(context, pin)
        if (existingItems.isNotEmpty() && requestedPolicy == null) {
            return CheckoutSyncOutcome.ExistingCartConflict(
                platformId = platformId,
                existingItems = existingItems,
            )
        }

        val effectivePolicy = requestedPolicy ?: PreExistingCartPolicy.UNTOUCHED
        val snapshotJson = json.encodeToString(existingItems)
        val syncingLedger = ShadowCartLedger(
            basketId = basketId,
            platformId = platformId,
            preExistingCartPolicy = effectivePolicy,
            preExistingItemsSnapshot = snapshotJson,
            state = ShadowCartState.SYNCING,
        )
        ledgerStore.save(syncingLedger)

        return try {
            val result = connector.syncCheckoutCart(
                items = items,
                policy = effectivePolicy,
                ledger = syncingLedger,
                context = context,
                pin = pin,
            )
            if (result.synced) {
                val persisted = (result.updatedLedger ?: syncingLedger).copy(
                    state = ShadowCartState.SYNCED,
                )
                ledgerStore.save(persisted)
                CheckoutSyncOutcome.Synced(result = result, ledger = persisted)
            } else {
                val pending = (result.updatedLedger ?: syncingLedger).copy(
                    state = ShadowCartState.PENDING_REVERT,
                )
                ledgerStore.save(pending)
                CheckoutSyncOutcome.Failed(
                    platformId = platformId,
                    reason = result.errorMessage ?: "Cart sync failed",
                )
            }
        } catch (ce: CancellationException) {
            ledgerStore.save(syncingLedger.copy(state = ShadowCartState.PENDING_REVERT))
            throw ce
        } catch (t: Throwable) {
            ledgerStore.save(syncingLedger.copy(state = ShadowCartState.PENDING_REVERT))
            CheckoutSyncOutcome.Failed(
                platformId = platformId,
                reason = t.message ?: "Cart sync failed",
            )
        }
    }

    private suspend fun syncStatelessLane(
        platformId: PlatformId,
        connector: StoreConnector,
        items: List<DesiredCartItem>,
        context: StoreContext,
        pin: DeliveryPin,
        policy: PreExistingCartPolicy,
    ): CheckoutSyncOutcome {
        return try {
            val result = connector.syncCheckoutCart(
                items = items,
                policy = policy,
                ledger = null,
                context = context,
                pin = pin,
            )
            if (result.synced) {
                CheckoutSyncOutcome.Synced(result = result, ledger = null)
            } else {
                CheckoutSyncOutcome.Failed(
                    platformId = platformId,
                    reason = result.errorMessage ?: "Cart sync failed",
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            CheckoutSyncOutcome.Failed(
                platformId = platformId,
                reason = t.message ?: "Cart sync failed",
            )
        }
    }

    suspend fun revertShadowCart(
        basketId: String,
        platformId: PlatformId,
        context: StoreContext,
        pin: DeliveryPin,
    ): Boolean {
        val ledger = ledgerStore.get(basketId, platformId) ?: return true
        val connector = connectors[platformId] ?: return false

        val pending = ledger.copy(state = ShadowCartState.PENDING_REVERT)
        ledgerStore.save(pending)

        val reverted = try {
            connector.revertShadowCart(pending, context, pin)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }

        if (reverted) {
            ledgerStore.save(pending.copy(state = ShadowCartState.REVERTED))
        }
        return reverted
    }

    suspend fun recoverPendingReverts(
        contexts: Map<PlatformId, StoreContext>,
        pin: DeliveryPin,
    ): RecoveryReport {
        val pendingLedgers = ledgerStore.getPendingReverts()
        val revertedLedgers = mutableListOf<ShadowCartLedger>()
        val failedLedgers = mutableMapOf<String, String>()

        for (ledger in pendingLedgers) {
            val key = "${ledger.basketId}:${ledger.platformId.wireName}"
            val connector = connectors[ledger.platformId]
            val context = contexts[ledger.platformId]
            if (connector == null || context == null) {
                failedLedgers[key] = "Missing connector or store context"
                continue
            }

            val reverted = try {
                connector.revertShadowCart(ledger, context, pin)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                failedLedgers[key] = t.message ?: "Revert failed"
                continue
            }

            if (reverted) {
                val updated = ledger.copy(state = ShadowCartState.REVERTED)
                ledgerStore.save(updated)
                revertedLedgers.add(updated)
            } else {
                failedLedgers[key] = "Connector returned false on revert"
            }
        }

        return RecoveryReport(
            revertedLedgers = revertedLedgers,
            failedLedgers = failedLedgers,
        )
    }

    companion object {
        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
