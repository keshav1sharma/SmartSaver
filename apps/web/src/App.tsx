import { useCallback, useEffect, useMemo, useReducer, useState } from "react";
import { BasketView } from "./components/BasketView";
import { CompareView } from "./components/CompareView";
import { ConfigsView } from "./components/ConfigsView";
import { Header, type ActiveTab } from "./components/Header";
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
  const [activeTab, setActiveTab] = useState<ActiveTab>("compare");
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

  return (
    <div className="app-shell">
      <Header
        activeTab={activeTab}
        onSelectTab={setActiveTab}
        basketCount={basketCount}
        health={health}
      />

      <main className="app-main">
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
            onGoToCompare={() => setActiveTab("compare")}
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
    </div>
  );
}

export default App;
