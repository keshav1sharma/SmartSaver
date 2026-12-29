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
import { StoreBadge, StoreLogo } from "./StoreLogo";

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
          <div className="empty-icon-circle" aria-hidden="true">
            🧺
          </div>
          <div className="empty-title">Your smart basket is empty</div>
          <p className="empty-copy">
            Add groceries from Home or Compare to see exact store totals,
            free-delivery nudges, and 2-store split savings.
          </p>
          <button
            type="button"
            className="btn-primary"
            onClick={onGoToCompare}
          >
            Explore Deals &amp; Categories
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
  const runnerUps = breakdowns.slice(1);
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

  const getStoreEta = (storeId: CompareStoreId): number | null => {
    const inStockEtas = basket
      .map((item) => item.product.offers[storeId])
      .filter((offer) => offer?.inStock)
      .map((offer) => offer.etaMinutes + etaDeltaMin);
    return inStockEtas.length > 0 ? Math.max(...inStockEtas) : null;
  };

  const bestEta = getStoreEta(bestSingle.storeId);
  const bestCfg = configsByStore[bestSingle.storeId];
  const bestProgressPct = Math.min(
    100,
    Math.round(
      (bestSingle.subtotalPaise * 100) /
        Math.max(1, bestCfg.feeSlabs.freeDeliveryThresholdPaise)
    )
  );

  return (
    <section className="view-section">
      <div className="section-header-row">
        <div>
          <h1 className="page-title">Smart Basket</h1>
          <p className="page-subtitle">
            {basket.reduce((sum, i) => sum + i.quantity, 0)} items compared
            across 4 stores
            {locality ? ` · ${locality.area}` : ""} in exact integer paise.
          </p>
        </div>
        <button type="button" className="btn-ghost" onClick={onClearBasket}>
          Clear Basket
        </button>
      </div>

      <div className="basket-layout">
        <div className="comparison-panel">
          {/* Celebratory Best Single-Store Winner Hero Card */}
          <div className="winner-hero-card">
            <div className="winner-hero-top">
              <span className="winner-eyebrow">★ BEST SINGLE STORE</span>
              {bestEta !== null && (
                <span className="winner-eta-pill">⚡ {bestEta} min</span>
              )}
            </div>

            <div className="winner-hero-main">
              <div className="winner-store-pill">
                <StoreLogo storeId={bestSingle.storeId} size={26} />
                <strong>{bestSingle.storeName}</strong>
              </div>
              <div className="winner-total-col">
                <span className="winner-grand-total">
                  {formatRupees(bestSingle.totalPaise)}
                </span>
                {bestSavingsVsHighestPaise > 0 && (
                  <span className="winner-savings-pill">
                    You save {formatRupees(bestSavingsVsHighestPaise)} vs highest
                  </span>
                )}
              </div>
            </div>

            <div className="winner-fee-strip">
              <div>
                <span>Items</span>
                <strong>{formatRupees(bestSingle.subtotalPaise)}</strong>
              </div>
              <div>
                <span>Delivery</span>
                <strong className={bestSingle.deliveryFeePaise === 0 ? "is-free" : ""}>
                  {bestSingle.deliveryFeePaise === 0
                    ? "FREE"
                    : formatRupees(bestSingle.deliveryFeePaise)}
                </strong>
              </div>
              <div>
                <span>Handling</span>
                <strong>
                  {formatRupees(
                    bestSingle.handlingFeePaise + bestSingle.smallCartFeePaise
                  )}
                </strong>
              </div>
            </div>

            {bestSingle.freeDeliveryGapPaise > 0 && (
              <div className="winner-nudge">
                <div className="winner-nudge-track">
                  <div
                    className="winner-nudge-fill"
                    style={{ width: `${bestProgressPct}%` }}
                  />
                </div>
                <span>
                  Add {formatRupees(bestSingle.freeDeliveryGapPaise)} more to
                  unlock free delivery
                </span>
              </div>
            )}

            <button
              type="button"
              className="winner-cta-btn"
              onClick={() => setHandoffStoreId(bestSingle.storeId)}
            >
              <StoreLogo storeId={bestSingle.storeId} size={20} />
              <span>Checkout on {bestSingle.storeName} →</span>
            </button>
          </div>

          {/* 2-Store Split-Cart Optimizer */}
          {splitPlan && (
            <div className="split-card">
              <div className="split-card-head">
                <div>
                  <span className="split-eyebrow">
                    ✨ Split-Cart Optimizer
                  </span>
                  <h2 className="split-title">
                    Save {formatRupees(splitPlan.savingsPaise)} more vs{" "}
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
                        <StoreBadge
                          storeId={leg.storeId}
                          mode="adaptive"
                          logoSize={20}
                          shortName
                        />
                        <span className="split-leg-total">
                          {formatRupees(leg.breakdown.totalPaise)}
                        </span>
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
                        Checkout {leg.storeName} →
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

          {/* Runner-up Ranked Stores */}
          <h2 className="panel-title">All {breakdowns.length} Stores Ranked</h2>
          <div className="store-totals-grid">
            {runnerUps.map((b, idx) => {
              const cfg = configsByStore[b.storeId];
              const deltaPaise = Math.max(0, b.totalPaise - minTotalPaise);
              const barPct =
                maxTotalPaise > 0
                  ? Math.max(25, Math.round((b.totalPaise * 100) / maxTotalPaise))
                  : 50;
              const freeThreshold = cfg.feeSlabs.freeDeliveryThresholdPaise;
              const progressPct = Math.min(
                100,
                Math.round((b.subtotalPaise * 100) / Math.max(1, freeThreshold))
              );
              const storeEtaMin = getStoreEta(b.storeId);
              const isLiveBill = LIVE_BILL_STORES.has(b.storeId);

              return (
                <div key={b.storeId} className="store-total-card">
                  <div className="store-total-head">
                    <div className="store-name-wrap">
                      <span className="rank-chip">#{idx + 2}</span>
                      <StoreBadge
                        storeId={b.storeId}
                        mode="adaptive"
                        logoSize={22}
                        shortName
                      />
                    </div>
                    <div className="store-total-right">
                      <span className="store-grand-total">
                        {formatRupees(b.totalPaise)}
                      </span>
                      {deltaPaise > 0 && (
                        <span className="delta-pill">
                          +{formatRupees(deltaPaise)}
                        </span>
                      )}
                    </div>
                  </div>

                  <div className="compare-meter-track">
                    <div
                      className="compare-meter-fill"
                      style={{ width: `${barPct}%` }}
                    />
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
                    className="btn-secondary"
                    onClick={() => setHandoffStoreId(b.storeId)}
                  >
                    Checkout Handoff
                  </button>
                </div>
              );
            })}
          </div>
        </div>

        <div className="basket-items-panel">
          <h2 className="panel-title">
            Your Basket Items ({basket.reduce((sum, i) => sum + i.quantity, 0)})
          </h2>
          <div className="basket-list">
            {basket.map(({ product, quantity }) => (
              <div key={product.id} className="basket-item-row">
                <div className="basket-item-left">
                  <div className="basket-item-mono" aria-hidden="true">
                    {product.brand.slice(0, 2).toUpperCase()}
                  </div>
                  <div className="basket-item-info">
                    <div className="basket-item-title">{product.title}</div>
                    <div className="basket-item-pack">{product.packSummary}</div>
                  </div>
                </div>
                <div className="basket-item-actions">
                  <div className="qty-stepper is-compact">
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
              <div className="modal-title-wrap">
                <StoreLogo storeId={handoffConfig.platformId} size={28} />
                <h3 id="handoff-modal-title">
                  {handoffConfig.displayName} Checkout Handoff
                </h3>
              </div>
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
                Open {handoffConfig.displayName} Cart →
              </a>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}
