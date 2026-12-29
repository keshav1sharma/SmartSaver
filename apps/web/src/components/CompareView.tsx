import { useMemo, useState } from "react";
import {
  COMPARE_STORE_IDS,
  LOCALITIES,
  QUICK_SEARCH_CHIPS,
  STORE_METADATA,
} from "../data/catalog";
import {
  findBestOfferStore,
  formatRupees,
  formatUnitPrice,
} from "../lib/pricing";
import type {
  BasketItem,
  ClusteredProduct,
  CompareStoreId,
  LocalityOption,
} from "../types/domain";
import { StoreBadge, StoreLogo } from "./StoreLogo";

interface CompareViewProps {
  locality: LocalityOption;
  onChangeLocality: (locality: LocalityOption) => void;
  query: string;
  onChangeQuery: (query: string) => void;
  products: ClusteredProduct[];
  clusterSource: "backend" | "local_fallback";
  isLoading: boolean;
  basket: BasketItem[];
  onAddToBasket: (product: ClusteredProduct) => void;
  onIncrementItem: (productId: string) => void;
  onDecrementItem: (productId: string) => void;
}

export function CompareView({
  locality,
  onChangeLocality,
  query,
  onChangeQuery,
  products,
  clusterSource,
  isLoading,
  basket,
  onAddToBasket,
  onIncrementItem,
  onDecrementItem,
}: CompareViewProps) {
  const [selectedStore, setSelectedStore] = useState<CompareStoreId | null>(null);
  const [sortBy, setSortBy] = useState<"best_price" | "savings" | "fastest">("best_price");

  const getBasketQty = (productId: string): number =>
    basket.find((item) => item.product.id === productId)?.quantity ?? 0;

  const visibleProducts = useMemo(() => {
    const base = selectedStore
      ? products.filter((p) => p.offers[selectedStore]?.inStock)
      : products;

    return [...base].sort((a, b) => {
      if (sortBy === "savings") {
        const spread = (p: ClusteredProduct) => {
          const vals = COMPARE_STORE_IDS.map((id) => p.offers[id].pricePaise);
          return Math.max(...vals) - Math.min(...vals);
        };
        return spread(b) - spread(a);
      }
      if (sortBy === "fastest") {
        const minEta = (p: ClusteredProduct) =>
          Math.min(...COMPARE_STORE_IDS.map((id) => p.offers[id].etaMinutes));
        return minEta(a) - minEta(b);
      }
      const bestA = Math.min(...COMPARE_STORE_IDS.map((id) => a.offers[id].pricePaise));
      const bestB = Math.min(...COMPARE_STORE_IDS.map((id) => b.offers[id].pricePaise));
      return bestA - bestB;
    });
  }, [products, selectedStore, sortBy]);

  return (
    <section className="view-section">
      <div className="hero-toolbar">
        <div className="toolbar-top">
          <div>
            <h1 className="page-title">Compare Live Store Prices</h1>
            <p className="page-subtitle">
              Pack-normalized comparison across 4 stores with instant ₹/100g
              unit pricing in exact integer paise.
            </p>
          </div>
          <div className="locality-picker">
            <label htmlFor="locality-select" className="field-label">
              Delivery Locality
            </label>
            <select
              id="locality-select"
              className="select-input"
              value={locality.id}
              onChange={(e) => {
                const next = LOCALITIES.find((l) => l.id === e.target.value);
                if (next) onChangeLocality(next);
              }}
            >
              {LOCALITIES.map((loc) => (
                <option key={loc.id} value={loc.id}>
                  {loc.city} — {loc.area} ({loc.pincode})
                </option>
              ))}
            </select>
          </div>
        </div>

        <div className="search-row">
          <div className="search-input-wrap">
            <input
              type="search"
              className="search-input"
              placeholder="Search Indian groceries (e.g. Amul Taaza, Atta, Eggs, Paneer)..."
              value={query}
              onChange={(e) => onChangeQuery(e.target.value)}
              aria-label="Search groceries"
            />
            {query && (
              <button
                type="button"
                className="clear-btn"
                onClick={() => onChangeQuery("")}
              >
                Clear
              </button>
            )}
          </div>
          <span
            className={`source-badge ${
              clusterSource === "backend" ? "is-backend" : "is-fallback"
            }`}
          >
            <span className="live-dot-pulse is-sm" />
            {clusterSource === "backend" ? "Backend Matched" : "Live Catalog"}
          </span>
        </div>

        {/* Store logo filter & sort pills */}
        <div className="filter-pills-row" aria-label="Sort and store filters">
          <button
            type="button"
            className={`chip-btn ${sortBy === "best_price" ? "is-active" : ""}`}
            onClick={() => setSortBy("best_price")}
          >
            Best Price
          </button>
          <button
            type="button"
            className={`chip-btn ${sortBy === "savings" ? "is-active" : ""}`}
            onClick={() => setSortBy("savings")}
          >
            Biggest Savings
          </button>
          <button
            type="button"
            className={`chip-btn ${sortBy === "fastest" ? "is-active" : ""}`}
            onClick={() => setSortBy("fastest")}
          >
            Fastest ETA
          </button>

          <span className="pill-divider" aria-hidden="true" />

          {COMPARE_STORE_IDS.map((storeId) => {
            const active = selectedStore === storeId;
            return (
              <button
                key={storeId}
                type="button"
                className={`chip-btn store-filter-chip ${active ? "is-active" : ""}`}
                onClick={() => setSelectedStore(active ? null : storeId)}
                title={`Filter by ${STORE_METADATA[storeId].displayName}`}
              >
                <StoreLogo storeId={storeId} size={18} />
                <span className="store-filter-label">
                  {storeId === "instamart"
                    ? "Instamart"
                    : STORE_METADATA[storeId].displayName}
                </span>
              </button>
            );
          })}
        </div>

        <div className="chips-row" aria-label="Quick search suggestions">
          {QUICK_SEARCH_CHIPS.map((chip) => {
            const isActive = query.toLowerCase() === chip.toLowerCase();
            return (
              <button
                key={chip}
                type="button"
                className={`chip-btn is-subtle ${isActive ? "is-active" : ""}`}
                onClick={() => onChangeQuery(isActive ? "" : chip)}
              >
                {chip}
              </button>
            );
          })}
        </div>
      </div>

      {isLoading ? (
        <div className="product-grid">
          {[0, 1, 2].map((idx) => (
            <div key={idx} className="skeleton-card" aria-hidden="true" />
          ))}
        </div>
      ) : visibleProducts.length === 0 ? (
        <div className="empty-card">
          <div className="empty-title">No matching products found</div>
          <p className="empty-copy">
            Try clearing the search filter or picking one of the quick grocery
            chips above.
          </p>
        </div>
      ) : (
        <div className="product-grid">
          {visibleProducts.map((product) => {
            const bestStore = findBestOfferStore(product.offers);
            const qty = getBasketQty(product.id);
            const inStockOffers = COMPARE_STORE_IDS.map(
              (id) => product.offers[id]
            ).filter((offer) => offer.inStock);
            const inStockPrices = inStockOffers.map((offer) => offer.pricePaise);
            const fastestStoreId = inStockOffers.reduce<CompareStoreId | null>(
              (fastest, curr) => {
                if (!fastest) return curr.storeId;
                return curr.etaMinutes < product.offers[fastest].etaMinutes
                  ? curr.storeId
                  : fastest;
              },
              null
            );
            const priceSpreadPaise =
              inStockPrices.length >= 2
                ? Math.max(...inStockPrices) - Math.min(...inStockPrices)
                : 0;

            return (
              <article key={product.id} className="product-card">
                <div className="product-card-head">
                  <div className="product-head-left">
                    <div className="product-monogram" aria-hidden="true">
                      {product.brand.slice(0, 2).toUpperCase()}
                    </div>
                    <div>
                      <div className="product-meta-row">
                        <span className="category-tag">{product.category}</span>
                        <span className="pack-tag">{product.packSummary}</span>
                        {priceSpreadPaise > 0 && (
                          <span className="savings-pill">
                            Save {formatRupees(priceSpreadPaise)} across stores
                          </span>
                        )}
                      </div>
                      <h2 className="product-title">{product.title}</h2>
                    </div>
                  </div>

                  {qty === 0 ? (
                    <button
                      type="button"
                      className="btn-primary"
                      onClick={() => onAddToBasket(product)}
                    >
                      + Add
                    </button>
                  ) : (
                    <div className="qty-stepper" aria-label="Quantity stepper">
                      <button
                        type="button"
                        className="stepper-btn"
                        onClick={() => onDecrementItem(product.id)}
                        aria-label={`Decrease ${product.title}`}
                      >
                        −
                      </button>
                      <span className="stepper-value">{qty}</span>
                      <button
                        type="button"
                        className="stepper-btn"
                        onClick={() => onIncrementItem(product.id)}
                        aria-label={`Increase ${product.title}`}
                      >
                        +
                      </button>
                    </div>
                  )}
                </div>

                <div className="offer-matrix">
                  {COMPARE_STORE_IDS.map((storeId) => {
                    const offer = product.offers[storeId];
                    const isBest = storeId === bestStore;
                    const isFastest =
                      storeId === fastestStoreId && storeId !== bestStore;
                    const eta = offer.etaMinutes + locality.etaDeltaMin;

                    return (
                      <div
                        key={storeId}
                        className={`offer-cell ${isBest ? "is-best" : ""}`}
                      >
                        <div className="offer-store-row">
                          <StoreBadge
                            storeId={storeId}
                            mode="adaptive"
                            logoSize={20}
                            shortName
                          />
                          {isBest ? (
                            <span className="best-badge">BEST</span>
                          ) : isFastest ? (
                            <span className="fast-badge">⚡ Fast</span>
                          ) : null}
                        </div>

                        <div className="offer-price-row">
                          <span className="offer-price">
                            {formatRupees(offer.pricePaise)}
                          </span>
                          {offer.mrpPaise > offer.pricePaise && (
                            <span className="offer-mrp">
                              {formatRupees(offer.mrpPaise)}
                            </span>
                          )}
                        </div>

                        <div className="offer-foot-row">
                          <span className="unit-price">
                            {formatUnitPrice(offer)}
                          </span>
                          <span className="eta-text">{eta}m</span>
                        </div>

                        {offer.matchType === "pack_variance" && (
                          <span className="variance-tag">
                            Pack: {offer.rawPackText}
                          </span>
                        )}
                      </div>
                    );
                  })}
                </div>
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
}
