import { describe, expect, it } from "vitest";
import {
  COMPARE_STORE_IDS,
  FALLBACK_STORE_CONFIGS,
  SAMPLE_CATALOG,
} from "../data/catalog";
import {
  calculateStoreFeeBreakdown,
  calculateUnitPricePaise,
  findBestOfferStore,
  formatRupees,
  optimizeTwoStoreSplit,
} from "./pricing";
import type {
  BasketItem,
  ClusteredProduct,
  CompareStoreId,
  StoreConfigSummary,
} from "../types/domain";

function buildConfigsMap(): Record<CompareStoreId, StoreConfigSummary> {
  const map = {} as Record<CompareStoreId, StoreConfigSummary>;
  for (const id of COMPARE_STORE_IDS) {
    map[id] = FALLBACK_STORE_CONFIGS.find((c) => c.platformId === id)!;
  }
  return map;
}

function asClustered(index: number): ClusteredProduct {
  return {
    ...SAMPLE_CATALOG[index],
    canonicalSkuId: null,
    matchFreshness: "provisional",
  };
}

describe("integer-paise fee slab and unit pricing", () => {
  const blinkitSlabs = FALLBACK_STORE_CONFIGS[0].feeSlabs;

  it("formats paise to INR cleanly", () => {
    expect(formatRupees(2700)).toBe("₹27");
    expect(formatRupees(990)).toBe("₹9.90");
    expect(formatRupees(24950)).toBe("₹249.50");
  });

  it("applies small-cart, delivery, and handling fees below thresholds", () => {
    const breakdown = calculateStoreFeeBreakdown(
      5400,
      blinkitSlabs,
      "blinkit",
      1,
      0
    );
    expect(breakdown.belowMinOrder).toBe(true);
    expect(breakdown.smallCartFeePaise).toBe(2000);
    expect(breakdown.deliveryFeePaise).toBe(2500);
    expect(breakdown.handlingFeePaise).toBe(900);
    expect(breakdown.totalPaise).toBe(5400 + 2000 + 2500 + 900);
    expect(breakdown.freeDeliveryGapPaise).toBe(19900 - 5400);
  });

  it("waives small-cart fee at ₹99 and waives delivery fee at ₹199", () => {
    const mid = calculateStoreFeeBreakdown(12000, blinkitSlabs, "blinkit", 2, 0);
    expect(mid.belowMinOrder).toBe(false);
    expect(mid.smallCartFeePaise).toBe(0);
    expect(mid.deliveryFeePaise).toBe(2500);
    expect(mid.freeDeliveryGapPaise).toBe(7900);

    const free = calculateStoreFeeBreakdown(
      24900,
      blinkitSlabs,
      "blinkit",
      1,
      0
    );
    expect(free.smallCartFeePaise).toBe(0);
    expect(free.deliveryFeePaise).toBe(0);
    expect(free.freeDeliveryGapPaise).toBe(0);
    expect(free.totalPaise).toBe(24900 + 900);
  });

  it("normalizes unit price for pack_variance offers", () => {
    const oil = SAMPLE_CATALOG[2];
    expect(calculateUnitPricePaise(oil.offers.bbnow)).toBe(1350);
    expect(calculateUnitPricePaise(oil.offers.instamart)).toBe(1560);
    expect(findBestOfferStore(oil.offers)).toBe("bbnow");
  });
});

describe("2-store split-cart optimizer", () => {
  it("returns null when fewer than 2 distinct items are in the basket", () => {
    const basket: BasketItem[] = [{ product: asClustered(0), quantity: 2 }];
    expect(optimizeTwoStoreSplit(basket, buildConfigsMap())).toBeNull();
  });

  it("returns null when split savings do not meet the ₹10 (1000 paise) floor", () => {
    const productA: ClusteredProduct = {
      ...asClustered(0),
      id: "item-a",
      offers: {
        ...asClustered(0).offers,
        blinkit: { ...asClustered(0).offers.blinkit, pricePaise: 20000 },
        zepto: { ...asClustered(0).offers.zepto, pricePaise: 20500 },
        instamart: { ...asClustered(0).offers.instamart, pricePaise: 21000 },
        bbnow: { ...asClustered(0).offers.bbnow, pricePaise: 21000 },
      },
    };
    const productB: ClusteredProduct = {
      ...asClustered(1),
      id: "item-b",
      offers: {
        ...asClustered(1).offers,
        blinkit: { ...asClustered(1).offers.blinkit, pricePaise: 20500 },
        zepto: { ...asClustered(1).offers.zepto, pricePaise: 20000 },
        instamart: { ...asClustered(1).offers.instamart, pricePaise: 21000 },
        bbnow: { ...asClustered(1).offers.bbnow, pricePaise: 21000 },
      },
    };
    const basket: BasketItem[] = [
      { product: productA, quantity: 1 },
      { product: productB, quantity: 1 },
    ];
    expect(optimizeTwoStoreSplit(basket, buildConfigsMap())).toBeNull();
  });

  it("returns optimal 2-store split when net savings >= ₹10", () => {
    const productA: ClusteredProduct = {
      ...asClustered(1),
      id: "atta-split",
      offers: {
        ...asClustered(1).offers,
        blinkit: { ...asClustered(1).offers.blinkit, pricePaise: 20000 },
        zepto: { ...asClustered(1).offers.zepto, pricePaise: 26000 },
        instamart: { ...asClustered(1).offers.instamart, pricePaise: 27000 },
        bbnow: { ...asClustered(1).offers.bbnow, pricePaise: 27000 },
      },
    };
    const productB: ClusteredProduct = {
      ...asClustered(2),
      id: "oil-split",
      offers: {
        ...asClustered(2).offers,
        blinkit: { ...asClustered(2).offers.blinkit, pricePaise: 26000 },
        zepto: { ...asClustered(2).offers.zepto, pricePaise: 20000 },
        instamart: { ...asClustered(2).offers.instamart, pricePaise: 27000 },
        bbnow: { ...asClustered(2).offers.bbnow, pricePaise: 27000 },
      },
    };
    const basket: BasketItem[] = [
      { product: productA, quantity: 1 },
      { product: productB, quantity: 1 },
    ];

    const plan = optimizeTwoStoreSplit(basket, buildConfigsMap());
    expect(plan).not.toBeNull();
    expect(plan!.savingsPaise).toBeGreaterThanOrEqual(1000);
    expect(plan!.combinedTotalPaise).toBeLessThan(plan!.bestSingleStoreTotalPaise);
  });

  it("skips store pairs where an item is OOS on both legs", () => {
    const productA: ClusteredProduct = {
      ...asClustered(1),
      id: "oos-pair-a",
      offers: {
        ...asClustered(1).offers,
        blinkit: { ...asClustered(1).offers.blinkit, pricePaise: 20000, inStock: false },
        zepto: { ...asClustered(1).offers.zepto, pricePaise: 20000, inStock: false },
        instamart: { ...asClustered(1).offers.instamart, pricePaise: 26000, inStock: true },
        bbnow: { ...asClustered(1).offers.bbnow, pricePaise: 26000, inStock: true },
      },
    };
    const productB: ClusteredProduct = {
      ...asClustered(2),
      id: "oos-pair-b",
      offers: {
        ...asClustered(2).offers,
        blinkit: { ...asClustered(2).offers.blinkit, pricePaise: 20000, inStock: true },
        zepto: { ...asClustered(2).offers.zepto, pricePaise: 20000, inStock: true },
        instamart: { ...asClustered(2).offers.instamart, pricePaise: 20000, inStock: true },
        bbnow: { ...asClustered(2).offers.bbnow, pricePaise: 20000, inStock: true },
      },
    };
    const basket: BasketItem[] = [
      { product: productA, quantity: 1 },
      { product: productB, quantity: 1 },
    ];
    const plan = optimizeTwoStoreSplit(basket, buildConfigsMap());
    expect(plan).toBeNull();
  });
});
