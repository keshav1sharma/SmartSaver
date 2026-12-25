import type { MatchClusterRequest, RawPlatformItem } from "@smartsaver/sdk-ts";

export type PlatformId =
  | "blinkit"
  | "zepto"
  | "instamart"
  | "bbnow"
  | "flipkart_minutes"
  | "amazon_now"
  | "jiomart";

export interface ExtractedProduct {
  platformId: PlatformId;
  catalogId: string;
  rawTitle: string;
  rawPackText: string;
  pricePaise: number | null;
  url: string;
}

export interface StorePriceQuote {
  platformId: PlatformId;
  displayName: string;
  pricePaise: number;
  etaMinutes: number;
  inStock: boolean;
  storeUrl: string;
}

export interface ComparisonResult {
  query: string;
  canonicalTitle: string;
  packSummary: string;
  currentPlatformId: PlatformId;
  quotes: StorePriceQuote[];
  bestStore: StorePriceQuote | null;
  savingsPaise: number;
  source: "backend" | "local_fallback";
  smartSaverUrl: string;
}

export type ExtensionMessage =
  | { type: "COMPARE_PRODUCT"; product: ExtractedProduct }
  | { type: "GET_STATUS" };

export interface ExtensionStatusPayload {
  backendOnline: boolean;
  activePlatformId: PlatformId | null;
  lastComparison: ComparisonResult | null;
}

export const STORE_DISPLAY_NAMES: Record<PlatformId, string> = {
  blinkit: "Blinkit",
  zepto: "Zepto",
  instamart: "Swiggy Instamart",
  bbnow: "BB Now",
  flipkart_minutes: "Flipkart Minutes",
  amazon_now: "Amazon Fresh",
  jiomart: "JioMart"
};

export const STORE_BASE_URLS: Record<PlatformId, string> = {
  blinkit: "https://blinkit.com/s/?q=",
  zepto: "https://www.zepto.com/search?query=",
  instamart: "https://www.swiggy.com/instamart/search?custom_back=true&query=",
  bbnow: "https://www.bigbasket.com/ps/?q=",
  flipkart_minutes: "https://www.flipkart.com/search?q=",
  amazon_now: "https://www.amazon.in/s?k=",
  jiomart: "https://www.jiomart.com/search/"
};

const STORE_ETA_MINUTES: Record<PlatformId, number> = {
  blinkit: 10,
  zepto: 8,
  instamart: 12,
  bbnow: 15,
  flipkart_minutes: 12,
  amazon_now: 25,
  jiomart: 20
};

const STORE_PRICE_DELTAS_PAISE: Record<PlatformId, number> = {
  blinkit: 0,
  zepto: -200,
  instamart: 100,
  bbnow: -100,
  flipkart_minutes: 200,
  amazon_now: 300,
  jiomart: -300
};

export function formatRupees(paise: number): string {
  const isNegative = paise < 0;
  const absPaise = Math.abs(Math.round(paise));
  const rupees = Math.floor(absPaise / 100);
  const rem = absPaise % 100;
  const formatted =
    rem === 0
      ? `₹${rupees.toLocaleString("en-IN")}`
      : `₹${rupees.toLocaleString("en-IN")}.${String(rem).padStart(2, "0")}`;
  return isNegative ? `-${formatted}` : formatted;
}

/**
 * Strips all non-catalog fields (cookies, tokens, addresses, CartQuotes)
 * so only anonymized product tuples are transmitted to /v1/match/cluster.
 */
export function sanitizeForMatchCluster(
  product: ExtractedProduct
): MatchClusterRequest {
  const sanitizedItem: RawPlatformItem = {
    catalog_id: String(product.catalogId).trim().slice(0, 128),
    raw_title: String(product.rawTitle).trim().slice(0, 256),
    raw_pack_text: String(product.rawPackText || "").trim().slice(0, 64)
  };

  return {
    query: sanitizedItem.raw_title,
    results_by_platform: {
      [product.platformId]: [sanitizedItem]
    }
  };
}

export function buildSmartSaverCompareUrl(query: string): string {
  const encoded = encodeURIComponent(query.trim());
  return `https://smartsaver.in/compare?q=${encoded}`;
}

export function buildLocalFallbackComparison(
  product: ExtractedProduct,
  matchedPlatforms?: PlatformId[]
): ComparisonResult {
  const basePaise = product.pricePaise && product.pricePaise > 0
    ? Math.round(product.pricePaise)
    : 5400;

  const platforms: PlatformId[] = matchedPlatforms && matchedPlatforms.length > 0
    ? matchedPlatforms
    : ["blinkit", "zepto", "instamart", "bbnow"];

  if (!platforms.includes(product.platformId)) {
    platforms.unshift(product.platformId);
  }

  const encodedQuery = encodeURIComponent(product.rawTitle);
  const quotes: StorePriceQuote[] = platforms.map((platformId) => {
    const delta = platformId === product.platformId
      ? 0
      : STORE_PRICE_DELTAS_PAISE[platformId];
    const pricePaise = Math.max(500, basePaise + delta);
    return {
      platformId,
      displayName: STORE_DISPLAY_NAMES[platformId],
      pricePaise,
      etaMinutes: STORE_ETA_MINUTES[platformId],
      inStock: true,
      storeUrl: `${STORE_BASE_URLS[platformId]}${encodedQuery}`
    };
  });

  quotes.sort((a, b) => a.pricePaise - b.pricePaise);

  const bestStore = quotes.find((q) => q.inStock) ?? null;
  const currentQuote = quotes.find((q) => q.platformId === product.platformId);
  const referencePaise = currentQuote
    ? currentQuote.pricePaise
    : quotes[quotes.length - 1]?.pricePaise ?? 0;

  const savingsPaise = bestStore
    ? Math.max(0, referencePaise - bestStore.pricePaise)
    : 0;

  return {
    query: product.rawTitle,
    canonicalTitle: product.rawTitle,
    packSummary: product.rawPackText || "Standard pack",
    currentPlatformId: product.platformId,
    quotes,
    bestStore,
    savingsPaise,
    source: "local_fallback",
    smartSaverUrl: buildSmartSaverCompareUrl(product.rawTitle)
  };
}
