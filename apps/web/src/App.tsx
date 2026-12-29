import { useCallback, useEffect, useMemo, useReducer, useState } from "react";
import { BasketView } from "./components/BasketView";
import { CompareView } from "./components/CompareView";
import { ConfigsView } from "./components/ConfigsView";
import { Header, type ActiveTab } from "./components/Header";
import { HomeView } from "./components/HomeView";
import { StoreLogo } from "./components/StoreLogo";
import {
  COMPARE_STORE_IDS,
  FALLBACK_STORE_CONFIGS,
  LOCALITIES,
  SAMPLE_CATALOG,
} from "./data/catalog";
import {
  clusterSearchProducts,
  fetchBackendHealth,
  fetchLiveStoreConfigs,
} from "./lib/api";
import { basketReducer } from "./lib/basketReducer";
import { calculateStoreBasketTotal, formatRupees } from "./lib/pricing";
import type {
  BackendHealthState,
  ClusteredProduct,
  CompareStoreId,
  LocalityOption,
  StoreConfigSummary,
} from "./types/domain";

const INITIAL_PRODUCTS: ClusteredProduct[] = SAMPLE_CATALOG.map((p) => ({
  ...p,
  canonicalSkuId: null,
  matchFreshness: "provisional",
}));

export function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>("home");
  const [theme, setTheme] = useState<"light" | "dark">(() => {
    if (typeof window === "undefined") return "light";
    const saved = window.localStorage.getItem("smartsaver-theme");
    return saved === "dark" ? "dark" : "light";
  });
  const [locality, setLocality] = useState<LocalityOption>(LOCALITIES[0]);
  const [query, setQuery] = useState<string>("");
  const [products, setProducts] = useState<ClusteredProduct[]>(INITIAL_PRODUCTS);
  const [clusterSource, setClusterSource] = useState<
    "backend" | "local_fallback"
  >("local_fallback");
  const [isLoadingSearch, setIsLoadingSearch] = useState<boolean>(false);

  const [basket, dispatchBasket] = useReducer(basketReducer, []);
  const [configs, setConfigs] = useState<StoreConfigSummary[]>(
    FALLBACK_STORE_CONFIGS
  );
  const [configSource, setConfigSource] = useState<"backend" | "fallback">(
    "fallback"
  );
  const [health, setHealth] = useState<BackendHealthState>({
    status: "checking",
    db: "checking",
    checkedAt: null,
  });

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    window.localStorage.setItem("smartsaver-theme", theme);
  }, [theme]);

  const loadControlPlane = useCallback(async () => {
    const [nextHealth, nextConfigs] = await Promise.all([
      fetchBackendHealth(),
      fetchLiveStoreConfigs(),
    ]);
    setHealth(nextHealth);
    setConfigs(nextConfigs.configs);
    setConfigSource(nextConfigs.source);
  }, []);

  useEffect(() => {
    void loadControlPlane();
  }, [loadControlPlane]);

  useEffect(() => {
    let cancelled = false;
    setIsLoadingSearch(true);

    const timer = window.setTimeout(() => {
      void clusterSearchProducts(query).then((outcome) => {
        if (cancelled) return;
        setProducts(outcome.products);
        setClusterSource(outcome.source);
        setIsLoadingSearch(false);
      });
    }, 150);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [query]);

  const configsByStore = useMemo(() => {
    const map = {} as Record<CompareStoreId, StoreConfigSummary>;
    for (const id of COMPARE_STORE_IDS) {
      map[id] =
        configs.find((c) => c.platformId === id) ??
        FALLBACK_STORE_CONFIGS.find((c) => c.platformId === id)!;
    }
    return map;
  }, [configs]);

  const basketCount = basket.reduce((sum, item) => sum + item.quantity, 0);

  const floatingBasketSummary = useMemo(() => {
    if (basket.length === 0) return null;
    const totals = COMPARE_STORE_IDS.map((storeId) =>
      calculateStoreBasketTotal(basket, storeId, configsByStore[storeId].feeSlabs)
    ).sort(
      (a, b) => a.missingItemCount - b.missingItemCount || a.totalPaise - b.totalPaise
    );
    const best = totals[0];
    const highest = Math.max(...totals.map((t) => t.totalPaise));
    return {
      bestStoreId: best.storeId,
      bestTotalPaise: best.totalPaise,
      savingsPaise: Math.max(0, highest - best.totalPaise),
    };
  }, [basket, configsByStore]);

  const handleNavigateToCompare = useCallback((nextQuery: string) => {
    setQuery(nextQuery);
    setActiveTab("compare");
    window.scrollTo({ top: 0, behavior: "smooth" });
  }, []);

  return (
    <div className="app-shell">
      <Header
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        basketCount={basketCount}
        health={health}
        theme={theme}
        onToggleTheme={() =>
          setTheme((prev) => (prev === "light" ? "dark" : "light"))
        }
      />

      <main className="app-main">
        {activeTab === "home" && (
          <HomeView
            locality={locality}
            onChangeLocality={setLocality}
            products={INITIAL_PRODUCTS}
            basket={basket}
            onAddToBasket={(product) =>
              dispatchBasket({ type: "ADD_ITEM", product })
            }
            onIncrementItem={(productId) =>
              dispatchBasket({ type: "INCREMENT_ITEM", productId })
            }
            onDecrementItem={(productId) =>
              dispatchBasket({ type: "DECREMENT_ITEM", productId })
            }
            onNavigateToCompare={handleNavigateToCompare}
          />
        )}

        {activeTab === "compare" && (
          <CompareView
            locality={locality}
            onChangeLocality={setLocality}
            query={query}
            onChangeQuery={setQuery}
            products={products}
            clusterSource={clusterSource}
            isLoading={isLoadingSearch}
            basket={basket}
            onAddToBasket={(product) =>
              dispatchBasket({ type: "ADD_ITEM", product })
            }
            onIncrementItem={(productId) =>
              dispatchBasket({ type: "INCREMENT_ITEM", productId })
            }
            onDecrementItem={(productId) =>
              dispatchBasket({ type: "DECREMENT_ITEM", productId })
            }
          />
        )}

        {activeTab === "basket" && (
          <BasketView
            basket={basket}
            configsByStore={configsByStore}
            locality={locality}
            onIncrementItem={(productId) =>
              dispatchBasket({ type: "INCREMENT_ITEM", productId })
            }
            onDecrementItem={(productId) =>
              dispatchBasket({ type: "DECREMENT_ITEM", productId })
            }
            onRemoveItem={(productId) =>
              dispatchBasket({ type: "REMOVE_ITEM", productId })
            }
            onClearBasket={() => dispatchBasket({ type: "CLEAR_BASKET" })}
            onGoToCompare={() => setActiveTab("home")}
          />
        )}

        {activeTab === "configs" && (
          <ConfigsView
            configs={configs}
            configSource={configSource}
            health={health}
            onRefresh={() => void loadControlPlane()}
          />
        )}
      </main>

      {/* Floating Smart Basket Bar on Home and Compare */}
      {floatingBasketSummary &&
        (activeTab === "home" || activeTab === "compare") && (
          <div className="floating-basket-bar-wrap">
            <button
              type="button"
              className="floating-basket-bar"
              onClick={() => setActiveTab("basket")}
            >
              <span className="floating-basket-left">
                <span className="floating-store-frame">
                  <StoreLogo
                    storeId={floatingBasketSummary.bestStoreId}
                    size={24}
                  />
                </span>
                <span className="floating-basket-meta">
                  <strong>
                    {basketCount} item{basketCount === 1 ? "" : "s"} · Best{" "}
                    {formatRupees(floatingBasketSummary.bestTotalPaise)}
                  </strong>
                  {floatingBasketSummary.savingsPaise > 0 && (
                    <span className="floating-save-badge">
                      Save {formatRupees(floatingBasketSummary.savingsPaise)}
                    </span>
                  )}
                </span>
              </span>
              <span className="floating-basket-cta">View Basket →</span>
            </button>
          </div>
        )}

      <footer className="app-footer">
        <div className="footer-inner">
          <span>
            SmartSaver · Botanical Freshness · On-device privacy · Integer paise
            pricing
          </span>
        </div>
      </footer>
    </div>
  );
}
