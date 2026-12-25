export type StoreId =
  | "blinkit"
  | "zepto"
  | "instamart"
  | "bbnow"
  | "flipkart_minutes"
  | "amazon_now"
  | "jiomart";

export type CompareStoreId = "blinkit" | "zepto" | "instamart" | "bbnow";

export interface LocalityOption {
  id: string;
  city: string;
  area: string;
  pincode: string;
  etaDeltaMin: number;
}

export interface FeeSlabs {
  minOrderPaise: number;
  freeDeliveryThresholdPaise: number;
  baseDeliveryFeePaise: number;
  smallCartThresholdPaise: number;
  smallCartFeePaise: number;
  handlingFeePaise: number;
}

export interface StoreCapabilities {
  guestSearch: boolean;
  warmMode: string;
  addressSyncMode: string;
  cartTransferMode: string;
  appHandoffSupport: string;
  appHandoffNote: string;
  supportsReadOnlyCartPoll: boolean;
  supportsOrderHistory: boolean;
}

export interface StoreDeepLinks {
  appHomeUrl: string;
  fallbackWebUrl: string;
  iosUrlScheme: string;
  androidPackage: string;
}

export interface StoreConfigSummary {
  platformId: StoreId;
  displayName: string;
  shortLabel: string;
  accentColor: string;
  enabled: boolean;
  milestone: "M1" | "M2";
  feeSlabs: FeeSlabs;
  capabilities: StoreCapabilities;
  deepLinks: StoreDeepLinks;
}

export type MatchType = "exact" | "pack_variance";

export interface StoreOffer {
  storeId: CompareStoreId;
  catalogId: string;
  rawTitle: string;
  rawPackText: string;
  pricePaise: number;
  mrpPaise: number;
  packGramsOrMl: number;
  unitKind: "g" | "ml" | "pc";
  etaMinutes: number;
  inStock: boolean;
  matchType: MatchType;
}

export interface CatalogProduct {
  id: string;
  title: string;
  brand: string;
  category: string;
  packSummary: string;
  unitLabel: string;
  offers: Record<CompareStoreId, StoreOffer>;
}

export interface ClusteredProduct extends CatalogProduct {
  canonicalSkuId: string | null;
  matchFreshness: "canonical" | "provisional";
}

export interface BasketItem {
  product: ClusteredProduct;
  quantity: number;
}

export interface StoreBasketBreakdown {
  storeId: CompareStoreId;
  storeName: string;
  subtotalPaise: number;
  deliveryFeePaise: number;
  smallCartFeePaise: number;
  handlingFeePaise: number;
  totalPaise: number;
  freeDeliveryGapPaise: number;
  belowMinOrder: boolean;
  missingItemCount: number;
  itemCount: number;
}

export interface SplitStoreLeg {
  storeId: CompareStoreId;
  storeName: string;
  items: Array<{
    productId: string;
    title: string;
    quantity: number;
    unitPricePaise: number;
    lineTotalPaise: number;
  }>;
  breakdown: StoreBasketBreakdown;
}

export interface SplitCartPlan {
  primaryStore: SplitStoreLeg;
  secondaryStore: SplitStoreLeg;
  combinedTotalPaise: number;
  bestSingleStoreId: CompareStoreId;
  bestSingleStoreTotalPaise: number;
  savingsPaise: number;
}

export interface BackendHealthState {
  status: "online" | "offline" | "checking";
  db: string;
  checkedAt: string | null;
}
