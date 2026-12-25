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
  LocalityOption,
} from "../types/domain";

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
  const getBasketQty = (productId: string): number =>
    basket.find((item) => item.product.id === productId)?.quantity ?? 0;

  return (
    <section className="view-section">
      <div className="hero-toolbar">
        <div className="toolbar-top">
          <div>
            <h1 className="page-title">Compare Live Store Prices</h1>
            <p className="page-subtitle">
              Normalize pack sizes, compare ₹/100g unit prices, and build a
              multi-store basket in integer paise.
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
            {clusterSource === "backend" ? "Backend Matched" : "Local Fallback"}
          </span>
        </div>

        <div className="chips-row" aria-label="Quick search suggestions">
          {QUICK_SEARCH_CHIPS.map((chip) => {
            const isActive = query.toLowerCase() === chip.toLowerCase();
            return (
              <button
                key={chip}
                type="button"
                className={`chip-btn ${isActive ? "is-active" : ""}`}
                onClick={() => onChangeQuery(isActive ? "" : chip)}
              >
                {chip}
              </button>
            );
          })}
        </div>
      </div>

      {isLoading ? (
        <div className="empty-card">Clustering store offers...</div>
      ) : products.length === 0 ? (
        <div className="empty-card">
          <div className="empty-title">No matching products found</div>
          <p className="empty-copy">
            Try clearing the search filter or picking one of the quick grocery
            chips above.
          </p>
        </div>
      ) : (
        <div className="product-grid">
          {products.map((product) => {
            const bestStore = findBestOfferStore(product.offers);
            const qty = getBasketQty(product.id);
            const inStockPrices = COMPARE_STORE_IDS.map(
              (id) => product.offers[id]
            )
              .filter((offer) => offer.inStock)
              .map((offer) => offer.pricePaise);
            const priceSpreadPaise =
              inStockPrices.length >= 2
                ? Math.max(...inStockPrices) - Math.min(...inStockPrices)
                : 0;

            return (
              <article key={product.id} className="product-card">
                <div className="product-card-head">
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

                  {qty === 0 ? (
                    <button
                      type="button"
                      className="btn-primary"
                      onClick={() => onAddToBasket(product)}
                    >
                      + Add to Basket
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
                    const meta = STORE_METADATA[storeId];
                    const isBest = storeId === bestStore;
                    const eta = offer.etaMinutes + locality.etaDeltaMin;

                    return (
                      <div
                        key={storeId}
                        className={`offer-cell ${isBest ? "is-best" : ""}`}
                      >
                        <div className="offer-store-row">
                          <span className="offer-store-name">
                            <span
                              className="store-dot"
                              style={{ backgroundColor: meta.accentColor }}
                            />
                            {meta.displayName}
                          </span>
                          {isBest && (
                            <span className="best-badge">Best Price</span>
                          )}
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
                          <span className="eta-text">{eta} mins</span>
                        </div>

                        {offer.matchType === "pack_variance" && (
                          <span className="variance-tag">
                            pack_variance ({offer.rawPackText})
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
