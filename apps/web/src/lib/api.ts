import {
  Configuration,
  ConfigsApi,
  HealthApi,
  MatchApi,
  type ProviderConfigPayload,
  type RawPlatformItem,
} from "@smartsaver/sdk-ts";
import {
  COMPARE_STORE_IDS,
  FALLBACK_STORE_CONFIGS,
  SAMPLE_CATALOG,
  STORE_METADATA,
} from "../data/catalog";
import type {
  BackendHealthState,
  CatalogProduct,
  ClusteredProduct,
  CompareStoreId,
  StoreConfigSummary,
  StoreId,
} from "../types/domain";

function getApiBasePath(): string {
  const configured = import.meta.env.VITE_API_BASE_URL;
  if (typeof configured === "string" && configured.trim().length > 0) {
    return configured.trim().replace(/\/$/, "");
  }
  return "/api";
}

function createSdkConfig(): Configuration {
  return new Configuration({
    basePath: getApiBasePath(),
  });
}

function toInt(value: unknown, fallback: number): number {
  return typeof value === "number" && Number.isFinite(value)
    ? Math.round(value)
    : fallback;
}

function toStr(value: unknown, fallback: string): string {
  return typeof value === "string" && value.length > 0 ? value : fallback;
}

function toBool(value: unknown, fallback: boolean): boolean {
  return typeof value === "boolean" ? value : fallback;
}

function toSafeHttpsUrl(value: unknown, fallback: string): string {
  if (typeof value !== "string" || value.trim().length === 0) {
    return fallback;
  }
  try {
    const parsed = new URL(value);
    return parsed.protocol === "https:" ? parsed.toString() : fallback;
  } catch {
    return fallback;
  }
}

export function mapProviderConfig(
  payload: ProviderConfigPayload
): StoreConfigSummary | null {
  const id = payload.platform_id as StoreId;
  const meta = STORE_METADATA[id];
  if (!meta) {
    return null;
  }

  const fallback = FALLBACK_STORE_CONFIGS.find((c) => c.platformId === id);
  const feeSlabsObj = payload.fee_slabs as Record<string, unknown>;
  const capsObj = payload.capabilities as Record<string, unknown>;
  const linksObj = payload.deep_links as Record<string, unknown>;

  const androidPackages = Array.isArray(linksObj.android_packages)
    ? linksObj.android_packages
    : [];
  const iosSchemes = Array.isArray(linksObj.ios_url_schemes)
    ? linksObj.ios_url_schemes
    : [];

  return {
    platformId: id,
    displayName: meta.displayName,
    shortLabel: meta.shortLabel,
    accentColor: meta.accentColor,
    enabled: payload.enabled,
    milestone: payload.enabled ? "M1" : "M2",
    feeSlabs: {
      minOrderPaise: toInt(
        feeSlabsObj.min_order_paise,
        fallback?.feeSlabs.minOrderPaise ?? 9900
      ),
      freeDeliveryThresholdPaise: toInt(
        feeSlabsObj.free_delivery_threshold_paise,
        fallback?.feeSlabs.freeDeliveryThresholdPaise ?? 19900
      ),
      baseDeliveryFeePaise: toInt(
        feeSlabsObj.base_delivery_fee_paise,
        fallback?.feeSlabs.baseDeliveryFeePaise ?? 2500
      ),
      smallCartThresholdPaise: toInt(
        feeSlabsObj.small_cart_threshold_paise,
        fallback?.feeSlabs.smallCartThresholdPaise ?? 9900
      ),
      smallCartFeePaise: toInt(
        feeSlabsObj.small_cart_fee_paise,
        fallback?.feeSlabs.smallCartFeePaise ?? 2000
      ),
      handlingFeePaise: toInt(
        feeSlabsObj.handling_fee_paise,
        fallback?.feeSlabs.handlingFeePaise ?? 900
      ),
    },
    capabilities: {
      guestSearch: toBool(
        capsObj.guest_search,
        fallback?.capabilities.guestSearch ?? true
      ),
      warmMode: toStr(
        capsObj.warm_mode,
        fallback?.capabilities.warmMode ?? "none"
      ),
      addressSyncMode: toStr(
        capsObj.address_sync_mode,
        fallback?.capabilities.addressSyncMode ?? "header"
      ),
      cartTransferMode: toStr(
        capsObj.cart_transfer_mode,
        fallback?.capabilities.cartTransferMode ?? "server_rest"
      ),
      appHandoffSupport: toStr(
        capsObj.app_handoff_support,
        fallback?.capabilities.appHandoffSupport ?? "home_with_tip"
      ),
      appHandoffNote: toStr(
        capsObj.app_handoff_note,
        fallback?.capabilities.appHandoffNote ?? ""
      ),
      supportsReadOnlyCartPoll: toBool(
        capsObj.supports_read_only_cart_poll,
        fallback?.capabilities.supportsReadOnlyCartPoll ?? false
      ),
      supportsOrderHistory: toBool(
        capsObj.supports_order_history,
        fallback?.capabilities.supportsOrderHistory ?? false
      ),
    },
    deepLinks: {
      appHomeUrl: toSafeHttpsUrl(
        linksObj.app_home_url,
        fallback?.deepLinks.appHomeUrl ?? "https://smartsaver.app"
      ),
      fallbackWebUrl: toSafeHttpsUrl(
        linksObj.fallback_web_url,
        fallback?.deepLinks.fallbackWebUrl ?? "https://smartsaver.app"
      ),
      iosUrlScheme: toStr(
        iosSchemes[0],
        fallback?.deepLinks.iosUrlScheme ?? ""
      ),
      androidPackage: toStr(
        androidPackages[0],
        fallback?.deepLinks.androidPackage ?? ""
      ),
    },
  };
}

export async function fetchBackendHealth(): Promise<BackendHealthState> {
  try {
    const api = new HealthApi(createSdkConfig());
    const res = await api.healthzHealthzGet();
    return {
      status: res.status === "ok" ? "online" : "offline",
      db: res.db,
      checkedAt: new Date().toLocaleTimeString("en-IN", {
        hour: "2-digit",
        minute: "2-digit",
      }),
    };
  } catch {
    return {
      status: "offline",
      db: "unreachable",
      checkedAt: new Date().toLocaleTimeString("en-IN", {
        hour: "2-digit",
        minute: "2-digit",
      }),
    };
  }
}

export async function fetchLiveStoreConfigs(): Promise<{
  configs: StoreConfigSummary[];
  source: "backend" | "fallback";
}> {
  try {
    const api = new ConfigsApi(createSdkConfig());
    const response = await api.listConfigsV1ConfigsGet({});
    const mapped = response.configs
      .map(mapProviderConfig)
      .filter((c): c is StoreConfigSummary => c !== null);

    if (mapped.length > 0) {
      return { configs: mapped, source: "backend" };
    }
  } catch {
    return { configs: FALLBACK_STORE_CONFIGS, source: "fallback" };
  }
  return { configs: FALLBACK_STORE_CONFIGS, source: "fallback" };
}

export interface ClusterSearchOutcome {
  products: ClusteredProduct[];
  source: "backend" | "local_fallback";
  matchFreshness: "canonical" | "provisional";
}

function normalizeSearchText(text: string): string {
  return text
    .toLowerCase()
    .replace(/(\d+)\s*(pieces?|pcs?)\b/g, "$1pc")
    .replace(/(\d+)\s*(kg|g|ml|l)\b/g, "$1$2");
}

function filterCatalogByQuery(
  catalog: CatalogProduct[],
  query: string
): CatalogProduct[] {
  const normalizedQuery = normalizeSearchText(query.trim());
  if (!normalizedQuery) {
    return catalog;
  }
  const tokens = normalizedQuery.split(/\s+/).filter(Boolean);
  return catalog.filter((item) => {
    const haystack = normalizeSearchText(
      `${item.title} ${item.brand} ${item.category} ${item.packSummary}`
    );
    return tokens.every((token) => haystack.includes(token));
  });
}

export async function clusterSearchProducts(
  query: string,
  matchApi?: Pick<MatchApi, "matchClusterV1MatchClusterPost">
): Promise<ClusterSearchOutcome> {
  const filtered = filterCatalogByQuery(SAMPLE_CATALOG, query);
  if (filtered.length === 0) {
    return {
      products: [],
      source: "local_fallback",
      matchFreshness: "provisional",
    };
  }

  const resultsByPlatform: Record<string, RawPlatformItem[]> = {};
  for (const storeId of COMPARE_STORE_IDS) {
    resultsByPlatform[storeId] = filtered.map((product) => {
      const offer = product.offers[storeId];
      return {
        catalog_id: offer.catalogId,
        raw_title: offer.rawTitle,
        raw_pack_text: offer.rawPackText,
        brand: product.brand,
      };
    });
  }

  try {
    const api = matchApi ?? new MatchApi(createSdkConfig());
    const response = await api.matchClusterV1MatchClusterPost({
      matchClusterRequest: {
        query: query.trim() || "indian grocery staples",
        results_by_platform: resultsByPlatform,
      },
    });

    const clusterByCatalogId = new Map<
      string,
      { canonicalSkuId: string | null; matchTypeMap: Partial<Record<CompareStoreId, "exact" | "pack_variance">> }
    >();

    for (const cluster of response.clusters) {
      const matchTypeMap: Partial<Record<CompareStoreId, "exact" | "pack_variance">> = {};
      for (const offer of cluster.offers) {
        const sId = offer.platform_id as CompareStoreId;
        matchTypeMap[sId] = offer.match_type;
      }
      for (const offer of cluster.offers) {
        clusterByCatalogId.set(`${offer.platform_id}:${offer.catalog_id}`, {
          canonicalSkuId: cluster.canonical_sku_id ?? null,
          matchTypeMap,
        });
      }
    }

    const clustered: ClusteredProduct[] = filtered.map((product) => {
      const blinkitKey = `blinkit:${product.offers.blinkit.catalogId}`;
      const matchInfo = clusterByCatalogId.get(blinkitKey);
      const updatedOffers = { ...product.offers };

      if (matchInfo) {
        for (const storeId of COMPARE_STORE_IDS) {
          const updatedMatchType = matchInfo.matchTypeMap[storeId];
          if (updatedMatchType) {
            updatedOffers[storeId] = {
              ...updatedOffers[storeId],
              matchType: updatedMatchType,
            };
          }
        }
      }

      return {
        ...product,
        offers: updatedOffers,
        canonicalSkuId: matchInfo?.canonicalSkuId ?? null,
        matchFreshness: response.match_freshness,
      };
    });

    return {
      products: clustered,
      source: "backend",
      matchFreshness: response.match_freshness,
    };
  } catch {
    return {
      products: filtered.map((product) => ({
        ...product,
        canonicalSkuId: null,
        matchFreshness: "provisional",
      })),
      source: "local_fallback",
      matchFreshness: "provisional",
    };
  }
}
