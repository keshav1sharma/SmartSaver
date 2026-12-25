import { useEffect, useState } from "react";
import { COMPARE_STORE_IDS, STORE_METADATA } from "../data/catalog";
import {
  calculateStoreBasketTotal,
  formatRupees,
  optimizeTwoStoreSplit,
} from "../lib/pricing";
import type {
  BasketItem,
  CompareStoreId,
  LocalityOption,
  StoreConfigSummary,
} from "../types/domain";

const LIVE_BILL_STORES = new Set<CompareStoreId>(["blinkit", "zepto"]);

interface BasketViewProps {
  basket: BasketItem[];
  configsByStore: Record<CompareStoreId, StoreConfigSummary>;
  locality?: LocalityOption;
  onIncrementItem: (productId: string) => void;
  onDecrementItem: (productId: string) => void;
  onRemoveItem: (productId: string) => void;
  onClearBasket: () => void;
  onGoToCompare: () => void;
}

export function BasketView({
  basket,
  configsByStore,
  locality,
  onIncrementItem,
  onDecrementItem,
  onRemoveItem,
  onClearBasket,
  onGoToCompare,
}: BasketViewProps) {
  const [handoffStoreId, setHandoffStoreId] = useState<CompareStoreId | null>(
    null
  );

  useEffect(() => {
    if (!handoffStoreId) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        setHandoffStoreId(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [handoffStoreId]);

  if (basket.length === 0) {
    return (
      <section className="view-section">
        <div className="empty-card">
          <div className="empty-title">Your comparison basket is empty</div>
          <p className="empty-copy">
            Add groceries from Compare &amp; Search to see live fee-slab totals,
            free-delivery gap nudges, and 2-store split savings.
          </p>
          <button
            type="button"
            className="btn-primary"
            onClick={onGoToCompare}
          >
            Browse Groceries
          </button>
        </div>
      </section>
    );
  }

  const breakdowns = COMPARE_STORE_IDS.map((storeId) =>
    calculateStoreBasketTotal(basket, storeId, configsByStore[storeId].feeSlabs)
  ).sort(
    (a, b) => a.missingItemCount - b.missingItemCount || a.totalPaise - b.totalPaise
  );

  const bestSingle = breakdowns[0];
  const pricedTotals = breakdowns
    .filter((b) => b.itemCount > 0)
    .map((b) => b.totalPaise);
  const minTotalPaise =
    pricedTotals.length > 0 ? Math.min(...pricedTotals) : 0;
  const maxTotalPaise =
    pricedTotals.length > 0 ? Math.max(...pricedTotals) : 0;
  const bestSavingsVsHighestPaise = Math.max(0, maxTotalPaise - minTotalPaise);
  const etaDeltaMin = locality?.etaDeltaMin ?? 0;
  const splitPlan = optimizeTwoStoreSplit(basket, configsByStore);
  const handoffConfig = handoffStoreId ? configsByStore[handoffStoreId] : null;

  return (
    <section className="view-section">
      <div className="section-header-row">
        <div>
          <h1 className="page-title">Basket &amp; Split-Cart Optimizer</h1>
          <p className="page-subtitle">
            All store totals include live delivery, small-cart, and handling
            slabs computed in exact integer paise.
          </p>
        </div>
        <button
          type="button"
          className="btn-ghost"
          onClick={onClearBasket}
        >
          Clear Basket
        </button>
      </div>

      <div className="basket-layout">
        <div className="basket-items-panel">
          <h2 className="panel-title">
            Basket Items ({basket.reduce((sum, i) => sum + i.quantity, 0)})
          </h2>
          <div className="basket-list">
            {basket.map(({ product, quantity }) => (
              <div key={product.id} className="basket-item-row">
                <div className="basket-item-info">
                  <div className="basket-item-title">{product.title}</div>
                  <div className="basket-item-pack">{product.packSummary}</div>
                </div>
                <div className="basket-item-actions">
                  <div className="qty-stepper">
                    <button
                      type="button"
                      className="stepper-btn"
                      onClick={() => onDecrementItem(product.id)}
                      aria-label={`Decrease ${product.title}`}
                    >
                      −
                    </button>
                    <span className="stepper-value">{quantity}</span>
                    <button
                      type="button"
                      className="stepper-btn"
                      onClick={() => onIncrementItem(product.id)}
                      aria-label={`Increase ${product.title}`}
                    >
                      +
                    </button>
                  </div>
                  <button
                    type="button"
                    className="btn-remove"
                    onClick={() => onRemoveItem(product.id)}
                  >
                    Remove
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>

        <div className="comparison-panel">
          {splitPlan && (
            <div className="split-card">
              <div className="split-card-head">
                <div>
                  <span className="split-eyebrow">
                    2-Store Split-Cart Optimizer
                  </span>
                  <h2 className="split-title">
                    Save {formatRupees(splitPlan.savingsPaise)} vs{" "}
                    {STORE_METADATA[splitPlan.bestSingleStoreId].displayName}
                  </h2>
                </div>
                <div className="split-total-pill">
                  Combined: {formatRupees(splitPlan.combinedTotalPaise)}
                </div>
              </div>
              <div className="split-legs">
                {[splitPlan.primaryStore, splitPlan.secondaryStore].map(
                  (leg) => (
                    <div key={leg.storeId} className="split-leg">
                      <div className="split-leg-head">
                        <strong>{leg.storeName}</strong>
                        <span>{formatRupees(leg.breakdown.totalPaise)}</span>
                      </div>
                      <ul className="split-leg-items">
                        {leg.items.map((item) => (
                          <li key={item.productId}>
                            <span>
                              {item.quantity}× {item.title}
                            </span>
                            <span>{formatRupees(item.lineTotalPaise)}</span>
                          </li>
                        ))}
                      </ul>
                      <button
                        type="button"
                        className="btn-secondary"
                        onClick={() => setHandoffStoreId(leg.storeId)}
                      >
                        Checkout {leg.storeName}
                      </button>
                    </div>
                  )
                )}
              </div>
            </div>
          )}

          {basket.length >= 2 && !splitPlan && (
            <div className="split-info-banner" role="status">
              Single-store checkout wins here — no 2-store split saves ₹10+
              after extra delivery &amp; handling fees.
            </div>
          )}

          <h2 className="panel-title">Single-Store Total Comparison</h2>
          <div className="store-totals-grid">
            {breakdowns.map((b) => {
              const cfg = configsByStore[b.storeId];
              const isCheapest = b.storeId === bestSingle.storeId;
              const freeThreshold = cfg.feeSlabs.freeDeliveryThresholdPaise;
              const progressPct = Math.min(
                100,
                Math.round((b.subtotalPaise * 100) / Math.max(1, freeThreshold))
              );
              const inStockEtas = basket
                .map((item) => item.product.offers[b.storeId])
                .filter((offer) => offer?.inStock)
                .map((offer) => offer.etaMinutes + etaDeltaMin);
              const storeEtaMin =
                inStockEtas.length > 0 ? Math.max(...inStockEtas) : null;
              const isLiveBill = LIVE_BILL_STORES.has(b.storeId);

              return (
                <div
                  key={b.storeId}
                  className={`store-total-card ${isCheapest ? "is-winner" : ""}`}
                >
                  <div className="store-total-head">
                    <div className="store-name-wrap">
                      <span
                        className="store-dot"
                        style={{ backgroundColor: cfg.accentColor }}
                      />
                      <strong>{b.storeName}</strong>
                      {isCheapest && (
                        <span className="best-badge">Lowest Total</span>
                      )}
                    </div>
                    <span className="store-grand-total">
                      {formatRupees(b.totalPaise)}
                    </span>
                  </div>

                  <div className="store-meta-pills">
                    {storeEtaMin !== null && (
                      <span className="meta-pill">{storeEtaMin} mins</span>
                    )}
                    <span
                      className={`meta-pill ${
                        isLiveBill ? "is-live-bill" : "is-est-fees"
                      }`}
                    >
                      {isLiveBill ? "Live Bill" : "Est. Fees"}
                    </span>
                    {isCheapest && bestSavingsVsHighestPaise > 0 && (
                      <span className="savings-pill">
                        Save {formatRupees(bestSavingsVsHighestPaise)} vs
                        highest
                      </span>
                    )}
                  </div>

                  <div className="fee-lines">
                    <div className="fee-line">
                      <span>Item Subtotal</span>
                      <span>{formatRupees(b.subtotalPaise)}</span>
                    </div>
                    <div className="fee-line">
                      <span>Delivery Fee</span>
                      <span>
                        {b.deliveryFeePaise === 0
                          ? "FREE"
                          : formatRupees(b.deliveryFeePaise)}
                      </span>
                    </div>
                    {b.smallCartFeePaise > 0 && (
                      <div className="fee-line">
                        <span>Small Cart Fee</span>
                        <span>{formatRupees(b.smallCartFeePaise)}</span>
                      </div>
                    )}
                    <div className="fee-line">
                      <span>Handling Fee</span>
                      <span>{formatRupees(b.handlingFeePaise)}</span>
                    </div>
                  </div>

                  <div className="nudge-block">
                    <div className="nudge-bar-track">
                      <div
                        className="nudge-bar-fill"
                        style={{ width: `${progressPct}%` }}
                      />
                    </div>
                    <div className="nudge-text">
                      {b.freeDeliveryGapPaise > 0
                        ? `Add ${formatRupees(b.freeDeliveryGapPaise)} more for free delivery`
                        : "Free delivery unlocked"}
                    </div>
                  </div>

                  <button
                    type="button"
                    className={isCheapest ? "btn-primary" : "btn-secondary"}
                    onClick={() => setHandoffStoreId(b.storeId)}
                  >
                    Checkout Handoff
                  </button>
                </div>
              );
            })}
          </div>
        </div>
      </div>

      {handoffConfig && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="handoff-modal-title"
          onClick={() => setHandoffStoreId(null)}
        >
          <div
            className="modal-card"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="modal-head">
              <h3 id="handoff-modal-title">
                {handoffConfig.displayName} Checkout Handoff
              </h3>
              <button
                type="button"
                className="btn-ghost"
                onClick={() => setHandoffStoreId(null)}
              >
                Close
              </button>
            </div>
            <p className="modal-note">
              {handoffConfig.capabilities.appHandoffNote}
            </p>
            <div className="modal-specs">
              <div className="spec-row">
                <span>Handoff Mode</span>
                <code>{handoffConfig.capabilities.appHandoffSupport}</code>
              </div>
              <div className="spec-row">
                <span>Cart Transfer</span>
                <code>{handoffConfig.capabilities.cartTransferMode}</code>
              </div>
              <div className="spec-row">
                <span>Deep Link Scheme</span>
                <code>{handoffConfig.deepLinks.iosUrlScheme || "https"}</code>
              </div>
              <div className="spec-row">
                <span>Web Cart URL</span>
                <code>{handoffConfig.deepLinks.fallbackWebUrl}</code>
              </div>
            </div>
            <div className="modal-actions">
              <a
                href={handoffConfig.deepLinks.fallbackWebUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="btn-primary"
              >
                Open {handoffConfig.displayName} Cart
              </a>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}
