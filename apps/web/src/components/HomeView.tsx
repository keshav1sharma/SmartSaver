import { useEffect, useMemo, useState } from "react";
import { COMPARE_STORE_IDS, LOCALITIES, STORE_METADATA } from "../data/catalog";
import { clusterSearchProducts } from "../lib/api";
import { findBestOfferStore, formatRupees } from "../lib/pricing";
import type {
  BasketItem,
  ClusteredProduct,
  LocalityOption,
} from "../types/domain";
import { StoreBadge, StoreLogo } from "./StoreLogo";

interface HomeViewProps {
  locality: LocalityOption;
  onChangeLocality: (locality: LocalityOption) => void;
  products: ClusteredProduct[];
  basket: BasketItem[];
  onAddToBasket: (product: ClusteredProduct) => void;
  onIncrementItem: (productId: string) => void;
  onDecrementItem: (productId: string) => void;
  onNavigateToCompare: (query: string) => void;
}

interface WebCategory {
  id: string;
  title: string;
  aisle: string;
  savings: string;
  image: string;
  subcategories: { id: string; label: string; query: string; glyph: string }[];
}

const ROTATING_HINTS = [
  '"Amul milk"',
  '"Aashirvaad atta"',
  '"Fortune oil"',
  '"Farm Eggs"',
  '"Fresh Paneer"',
];

const QUICK_FILTERS = [
  { id: "all", label: "All", query: "" },
  { id: "steals", label: "Steals", query: "Atta" },
  { id: "dairy", label: "Dairy", query: "Amul" },
  { id: "staples", label: "Staples", query: "Atta" },
  { id: "oil", label: "Oil & Masala", query: "Oil" },
  { id: "eggs", label: "Eggs & Fresh", query: "Eggs" },
];

const HOME_CATEGORIES: WebCategory[] = [
  {
    id: "produce",
    title: "Vegetables & Fruits",
    aisle: "Grocery & Kitchen",
    savings: "Save 24%",
    image: "/categories/cat_produce.jpg",
    subcategories: [
      { id: "all", label: "All", query: "", glyph: "🥬" },
      { id: "veggies", label: "Fresh Veggies", query: "", glyph: "🍅" },
      { id: "fruits", label: "Fresh Fruits", query: "", glyph: "🍌" },
      { id: "herbs", label: "Herbs & Greens", query: "", glyph: "🌿" },
    ],
  },
  {
    id: "dairy",
    title: "Dairy, Bread & Eggs",
    aisle: "Grocery & Kitchen",
    savings: "Save 18%",
    image: "/categories/cat_dairy.jpg",
    subcategories: [
      { id: "all", label: "All", query: "Dairy", glyph: "🥛" },
      { id: "milk", label: "Milk", query: "Amul", glyph: "🥛" },
      { id: "paneer", label: "Paneer", query: "Paneer", glyph: "🧀" },
      { id: "eggs", label: "Eggs", query: "Eggs", glyph: "🥚" },
    ],
  },
  {
    id: "staples",
    title: "Atta, Rice & Dal",
    aisle: "Grocery & Kitchen",
    savings: "Save 22%",
    image: "/categories/cat_staples.jpg",
    subcategories: [
      { id: "all", label: "All", query: "Atta", glyph: "🌾" },
      { id: "atta", label: "Atta & Flour", query: "Aashirvaad", glyph: "🌾" },
      { id: "salt", label: "Salt & Staples", query: "Tata Salt", glyph: "🍚" },
    ],
  },
  {
    id: "oil_masala",
    title: "Oil, Ghee & Masala",
    aisle: "Grocery & Kitchen",
    savings: "Save 16%",
    image: "/categories/cat_oil_masala.jpg",
    subcategories: [
      { id: "all", label: "All", query: "Oil", glyph: "🌻" },
      { id: "oil", label: "Sunflower Oil", query: "Fortune", glyph: "🫗" },
      { id: "salt", label: "Salt & Spices", query: "Salt", glyph: "🌶️" },
    ],
  },
  {
    id: "snacks",
    title: "Munchies & Snacks",
    aisle: "Snacks, Bakery & Drinks",
    savings: "Save 20%",
    image: "/categories/cat_snacks.jpg",
    subcategories: [
      { id: "all", label: "All", query: "", glyph: "🍟" },
      { id: "snacks", label: "Quick Bites", query: "", glyph: "🥨" },
    ],
  },
  {
    id: "beverages",
    title: "Cold Drinks & Tea",
    aisle: "Snacks, Bakery & Drinks",
    savings: "Save 15%",
    image: "/categories/cat_beverages.jpg",
    subcategories: [
      { id: "all", label: "All", query: "", glyph: "☕" },
      { id: "tea", label: "Tea & Coffee", query: "", glyph: "🧃" },
    ],
  },
  {
    id: "dry_fruits",
    title: "Dry Fruits & Cereals",
    aisle: "Grocery & Kitchen",
    savings: "Save 25%",
    image: "/categories/cat_dry_fruits.jpg",
    subcategories: [{ id: "all", label: "All", query: "", glyph: "🥜" }],
  },
  {
    id: "bakery",
    title: "Bakery & Biscuits",
    aisle: "Snacks, Bakery & Drinks",
    savings: "Save 19%",
    image: "/categories/cat_bakery.jpg",
    subcategories: [{ id: "all", label: "All", query: "", glyph: "🥐" }],
  },
];

export function HomeView({
  locality,
  onChangeLocality,
  products,
  basket,
  onAddToBasket,
  onIncrementItem,
  onDecrementItem,
  onNavigateToCompare,
}: HomeViewProps) {
  const [selectedFilter, setSelectedFilter] = useState("all");
  const [hintIndex, setHintIndex] = useState(0);
  const [heroQuery, setHeroQuery] = useState("");
  const [liveDeals, setLiveDeals] = useState<ClusteredProduct[]>(products);
  const [dealsSource, setDealsSource] = useState<"backend" | "local_fallback">("local_fallback");
  const [activeCategory, setActiveCategory] = useState<WebCategory | null>(null);
  const [activeSubId, setActiveSubId] = useState<string>("all");
  const [categoryItems, setCategoryItems] = useState<ClusteredProduct[]>([]);
  const [isLoadingCategory, setIsLoadingCategory] = useState(false);

  useEffect(() => {
    const interval = window.setInterval(() => {
      setHintIndex((prev) => (prev + 1) % ROTATING_HINTS.length);
    }, 2800);
    return () => window.clearInterval(interval);
  }, []);

  // Load live matched home deals from backend when available
  useEffect(() => {
    let cancelled = false;
    const filter = QUICK_FILTERS.find((f) => f.id === selectedFilter);
    void clusterSearchProducts(filter?.query ?? "").then((outcome) => {
      if (cancelled) return;
      if (outcome.products.length > 0) {
        setLiveDeals(outcome.products);
        setDealsSource(outcome.source);
      } else {
        setLiveDeals(products);
      }
    });
    return () => {
      cancelled = true;
    };
  }, [selectedFilter, products]);

  // Load category items when a category / subcategory is active
  useEffect(() => {
    if (!activeCategory) return;
    let cancelled = false;
    setIsLoadingCategory(true);
    const sub =
      activeCategory.subcategories.find((s) => s.id === activeSubId) ??
      activeCategory.subcategories[0];
    void clusterSearchProducts(sub.query).then((outcome) => {
      if (cancelled) return;
      setCategoryItems(outcome.products.length > 0 ? outcome.products : products);
      setIsLoadingCategory(false);
    });
    return () => {
      cancelled = true;
    };
  }, [activeCategory, activeSubId, products]);

  const getBasketQty = (productId: string): number =>
    basket.find((item) => item.product.id === productId)?.quantity ?? 0;

  const dealProducts = useMemo(() => {
    return [...liveDeals].sort((a, b) => {
      const savingsA = Math.max(
        0,
        Math.max(...COMPARE_STORE_IDS.map((s) => a.offers[s].mrpPaise)) -
          Math.min(...COMPARE_STORE_IDS.map((s) => a.offers[s].pricePaise))
      );
      const savingsB = Math.max(
        0,
        Math.max(...COMPARE_STORE_IDS.map((s) => b.offers[s].mrpPaise)) -
          Math.min(...COMPARE_STORE_IDS.map((s) => b.offers[s].pricePaise))
      );
      return savingsB - savingsA;
    });
  }, [liveDeals]);

  const totalMaxSavingsPaise = useMemo(
    () =>
      dealProducts.reduce((sum, product) => {
        const minPrice = Math.min(
          ...COMPARE_STORE_IDS.map((id) => product.offers[id].pricePaise)
        );
        const maxMrp = Math.max(
          ...COMPARE_STORE_IDS.map((id) => product.offers[id].mrpPaise)
        );
        return sum + Math.max(0, maxMrp - minPrice);
      }, 0),
    [dealProducts]
  );

  const fastestEta = useMemo(() => {
    const baseMin = Math.min(
      ...products.flatMap((p) =>
        COMPARE_STORE_IDS.map((s) => p.offers[s].etaMinutes)
      )
    );
    return (Number.isFinite(baseMin) ? baseMin : 9) + locality.etaDeltaMin;
  }, [products, locality.etaDeltaMin]);

  const handleSearchSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    onNavigateToCompare(heroQuery.trim());
  };

  // Dedicated Category Detail view (left subcategory rail + right product grid)
  if (activeCategory) {
    const activeSub =
      activeCategory.subcategories.find((s) => s.id === activeSubId) ??
      activeCategory.subcategories[0];

    return (
      <section className="view-section">
        <div className="cat-detail-header">
          <div className="cat-detail-head-left">
            <button
              type="button"
              className="btn-ghost"
              onClick={() => {
                setActiveCategory(null);
                setActiveSubId("all");
              }}
            >
              ← Back
            </button>
            <div>
              <div className="cat-detail-crumb">{activeCategory.aisle}</div>
              <h1 className="page-title">
                {activeCategory.title} · {activeSub.label}
              </h1>
            </div>
          </div>
          <button
            type="button"
            className="btn-secondary"
            onClick={() => onNavigateToCompare(activeSub.query)}
          >
            Full Matrix Compare →
          </button>
        </div>

        <div className="cat-split-layout">
          <aside className="cat-sub-rail" aria-label="Subcategories">
            {activeCategory.subcategories.map((sub) => {
              const selected = sub.id === activeSub.id;
              return (
                <button
                  key={sub.id}
                  type="button"
                  className={`cat-sub-btn ${selected ? "is-active" : ""}`}
                  onClick={() => setActiveSubId(sub.id)}
                >
                  <span className="cat-sub-thumb">
                    {sub.id === "all" ? (
                      <img src={activeCategory.image} alt="" />
                    ) : (
                      <span className="cat-sub-glyph" aria-hidden="true">{sub.glyph}</span>
                    )}
                  </span>
                  <span className="cat-sub-label">{sub.label}</span>
                </button>
              );
            })}
          </aside>

          <div className="cat-grid-area">
            {isLoadingCategory ? (
              <div className="deals-grid">
                {[0, 1, 2, 3].map((idx) => (
                  <div key={idx} className="skeleton-card" />
                ))}
              </div>
            ) : (
              <div className="deals-grid">
                {categoryItems.map((product) => {
                  const bestStore = findBestOfferStore(product.offers);
                  const bestOffer = product.offers[bestStore];
                  const mrp = bestOffer.mrpPaise;
                  const pctOff =
                    mrp > bestOffer.pricePaise && mrp > 0
                      ? Math.round(((mrp - bestOffer.pricePaise) * 100) / mrp)
                      : 0;
                  const qty = getBasketQty(product.id);
                  const eta = bestOffer.etaMinutes + locality.etaDeltaMin;

                  return (
                    <article key={product.id} className="deal-card">
                      <div
                        className="deal-card-podium"
                        onClick={() => onNavigateToCompare(product.brand)}
                      >
                        {pctOff >= 5 && (
                          <span className="deal-save-tag is-solid">
                            {pctOff}% OFF
                          </span>
                        )}
                        <div className="deal-monogram">
                          {product.brand.slice(0, 2).toUpperCase()}
                        </div>
                        <div className="deal-logo-stack">
                          {COMPARE_STORE_IDS.filter(
                            (id) => product.offers[id].inStock
                          ).map((id) => (
                            <StoreLogo key={id} storeId={id} size={18} />
                          ))}
                        </div>
                      </div>

                      <div className="deal-card-body">
                        <h3
                          className="deal-card-title"
                          onClick={() => onNavigateToCompare(product.brand)}
                        >
                          {product.title}
                        </h3>
                        <div className="deal-card-pack">
                          {product.packSummary}
                        </div>
                        <div className="deal-store-row">
                          <StoreBadge
                            storeId={bestStore}
                            mode="adaptive"
                            logoSize={18}
                            shortName
                          />
                          <span className="deal-eta">{eta}m</span>
                        </div>
                        <div className="deal-card-footer">
                          <div className="deal-price-col">
                            <span className="deal-price">
                              {formatRupees(bestOffer.pricePaise)}
                            </span>
                            {mrp > bestOffer.pricePaise && (
                              <span className="deal-mrp">
                                {formatRupees(mrp)}
                              </span>
                            )}
                          </div>
                          {qty === 0 ? (
                            <button
                              type="button"
                              className="btn-add-pill"
                              onClick={() => onAddToBasket(product)}
                            >
                              + Add
                            </button>
                          ) : (
                            <div className="qty-stepper is-compact">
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
                      </div>
                    </article>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      </section>
    );
  }

  return (
    <section className="view-section home-view">
      {/* Botanical Hero Banner */}
      <div className="home-hero">
        <div className="home-hero-leaf" aria-hidden="true" />
        <div className="home-hero-top">
          <div className="home-hero-headline">
            <div className="home-eta-pill">
              <span className="live-dot-pulse" />
              <span>
                Fastest {fastestEta} min · Comparing 4 stores live
              </span>
              <span className="home-eta-logos">
                {COMPARE_STORE_IDS.map((storeId) => (
                  <StoreLogo key={storeId} storeId={storeId} size={16} />
                ))}
              </span>
            </div>
            <h1 className="home-hero-title">
              Fresh groceries, lowest cart total — every single time.
            </h1>
            <p className="home-hero-copy">
              Compare real pack-normalized prices, delivery fees, and 2-store
              split savings across your favorite quick-commerce apps in one tap.
            </p>
          </div>

          <div className="home-locality-card">
            <label htmlFor="home-locality-select" className="home-locality-label">
              Delivering to
            </label>
            <select
              id="home-locality-select"
              className="home-locality-select"
              value={locality.id}
              onChange={(e) => {
                const next = LOCALITIES.find((l) => l.id === e.target.value);
                if (next) onChangeLocality(next);
              }}
            >
              {LOCALITIES.map((loc) => (
                <option key={loc.id} value={loc.id}>
                  {loc.area}, {loc.city} ({loc.pincode})
                </option>
              ))}
            </select>
          </div>
        </div>

        <form className="home-search-form" onSubmit={handleSearchSubmit}>
          <span className="home-search-icon" aria-hidden="true">
            ⌕
          </span>
          <input
            type="search"
            className="home-search-input"
            value={heroQuery}
            onChange={(e) => setHeroQuery(e.target.value)}
            placeholder={`Search ${ROTATING_HINTS[hintIndex]} across 4 stores...`}
            aria-label="Search groceries across stores"
          />
          <button type="submit" className="home-search-submit">
            Compare
          </button>
        </form>

        <div className="home-filter-strip" role="tablist" aria-label="Home categories filter">
          {QUICK_FILTERS.map((f) => (
            <button
              key={f.id}
              type="button"
              role="tab"
              aria-selected={selectedFilter === f.id}
              className={`home-filter-pill ${selectedFilter === f.id ? "is-active" : ""}`}
              onClick={() => setSelectedFilter(f.id)}
            >
              <span>{f.label}</span>
            </button>
          ))}
        </div>
      </div>

      {/* Live Price Drops Spotlight */}
      <div
        className="spotlight-card"
        role="button"
        tabIndex={0}
        onClick={() => {
          setActiveCategory(HOME_CATEGORIES[2]);
          setActiveSubId("all");
        }}
        onKeyDown={(e) => {
          if (e.key === "Enter" || e.key === " ") {
            setActiveCategory(HOME_CATEGORIES[2]);
            setActiveSubId("all");
          }
        }}
      >
        <div className="spotlight-copy">
          <span className="spotlight-eyebrow">LIVE PRICE DROPS</span>
          <h2 className="spotlight-title">
            Save up to {formatRupees(totalMaxSavingsPaise)} on today&apos;s essentials
          </h2>
          <p className="spotlight-subtitle">
            Instant arbitrage across Blinkit, Zepto, Swiggy Instamart, and BB Now.
          </p>
          <span className="spotlight-cta">Explore Steals →</span>
        </div>
        <div className="spotlight-badge-col">
          <div className="spotlight-percent-badge">
            <span>UP TO</span>
            <strong>32% OFF</strong>
          </div>
          <div className="spotlight-store-logos">
            {COMPARE_STORE_IDS.map((id) => (
              <StoreLogo key={id} storeId={id} size={24} />
            ))}
          </div>
        </div>
      </div>

      {/* Shop by Category — Studio Product Photography Grid */}
      <div className="home-section">
        <div className="home-section-head">
          <div>
            <h2 className="home-section-title">Shop by Category</h2>
            <p className="home-section-sub">
              Tap any visual aisle to browse subcategories and live multi-store prices
            </p>
          </div>
          <button
            type="button"
            className="link-action"
            onClick={() => onNavigateToCompare("")}
          >
            Compare All →
          </button>
        </div>

        <div className="category-photo-grid">
          {HOME_CATEGORIES.map((cat) => (
            <button
              key={cat.id}
              type="button"
              className="category-bento-card"
              onClick={() => {
                setActiveCategory(cat);
                setActiveSubId("all");
                window.scrollTo({ top: 0, behavior: "smooth" });
              }}
            >
              <div className="category-photo-frame">
                <img
                  src={cat.image}
                  alt={cat.title}
                  loading="lazy"
                  className="category-photo-img"
                />
                <span className="category-save-chip is-overlay">
                  {cat.savings}
                </span>
              </div>
              <span className="category-bento-title">{cat.title}</span>
            </button>
          ))}
        </div>
      </div>

      {/* Biggest Savings Near You */}
      <div className="home-section">
        <div className="home-section-head">
          <div>
            <div className="home-title-with-pill">
              <h2 className="home-section-title">Biggest Savings Near You</h2>
              {dealsSource === "backend" && (
                <span className="live-pill-tag">
                  <span className="live-dot-pulse is-sm" /> LIVE
                </span>
              )}
            </div>
            <p className="home-section-sub">
              Add straight to your smart basket to optimize single or split checkout
            </p>
          </div>
          <button
            type="button"
            className="link-action"
            onClick={() => onNavigateToCompare("")}
          >
            Compare All →
          </button>
        </div>

        <div className="deals-grid">
          {dealProducts.map((product) => {
            const bestStore = findBestOfferStore(product.offers);
            const bestOffer = product.offers[bestStore];
            const mrp = bestOffer.mrpPaise;
            const savings = Math.max(0, mrp - bestOffer.pricePaise);
            const qty = getBasketQty(product.id);
            const eta = bestOffer.etaMinutes + locality.etaDeltaMin;

            return (
              <article key={product.id} className="deal-card">
                <div
                  className="deal-card-podium"
                  onClick={() => onNavigateToCompare(product.brand)}
                >
                  {savings > 0 && (
                    <span className="deal-save-tag">
                      SAVE {formatRupees(savings)}
                    </span>
                  )}
                  <div className="deal-monogram">
                    {product.brand.slice(0, 2).toUpperCase()}
                  </div>
                  <div className="deal-logo-stack">
                    {COMPARE_STORE_IDS.filter(
                      (id) => product.offers[id].inStock
                    ).map((id) => (
                      <StoreLogo key={id} storeId={id} size={18} />
                    ))}
                  </div>
                </div>

                <div className="deal-card-body">
                  <div className="deal-card-cat">{product.category}</div>
                  <h3
                    className="deal-card-title"
                    onClick={() => onNavigateToCompare(product.brand)}
                  >
                    {product.title}
                  </h3>
                  <div className="deal-card-pack">{product.packSummary}</div>

                  <div className="deal-store-row">
                    <StoreBadge
                      storeId={bestStore}
                      mode="adaptive"
                      logoSize={18}
                      shortName
                    />
                    <span className="deal-eta">{eta}m</span>
                  </div>

                  <div className="deal-card-footer">
                    <div className="deal-price-col">
                      <span className="deal-price">
                        {formatRupees(bestOffer.pricePaise)}
                      </span>
                      {mrp > bestOffer.pricePaise && (
                        <span className="deal-mrp">{formatRupees(mrp)}</span>
                      )}
                    </div>

                    {qty === 0 ? (
                      <button
                        type="button"
                        className="btn-add-pill"
                        onClick={() => onAddToBasket(product)}
                      >
                        + Add
                      </button>
                    ) : (
                      <div className="qty-stepper is-compact">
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
                </div>
              </article>
            );
          })}
        </div>
      </div>

      {/* Live Store Coverage Strip */}
      <div className="home-section">
        <div className="home-section-head">
          <h2 className="home-section-title">
            Live Stores in {locality.area}
          </h2>
        </div>
        <div className="live-stores-grid">
          {COMPARE_STORE_IDS.map((storeId, idx) => {
            const meta = STORE_METADATA[storeId];
            const eta = [9, 11, 13, 15][idx] + locality.etaDeltaMin;
            return (
              <button
                key={storeId}
                type="button"
                className="live-store-tile"
                onClick={() => onNavigateToCompare("")}
              >
                <StoreLogo storeId={storeId} size={32} />
                <div className="live-store-info">
                  <strong>{meta.displayName}</strong>
                  <span>⚡ {eta} mins · Live pricing</span>
                </div>
              </button>
            );
          })}
        </div>
      </div>
    </section>
  );
}
