import { describe, expect, it } from "vitest";
import { QUICK_SEARCH_CHIPS, SAMPLE_CATALOG } from "../data/catalog";
import { clusterSearchProducts } from "./api";
import { basketReducer } from "./basketReducer";
import type { ClusteredProduct } from "../types/domain";

const sampleClustered: ClusteredProduct = {
  ...SAMPLE_CATALOG[0],
  canonicalSkuId: null,
  matchFreshness: "provisional",
};

describe("match clustering with live backend and offline fallback", () => {
  it("uses backend match cluster response when API succeeds", async () => {
    const fakeMatchApi = {
      matchClusterV1MatchClusterPost: async () => ({
        match_freshness: "canonical" as const,
        clusters: [
          {
            canonical_sku_id: "11111111-1111-1111-1111-111111111111",
            display_title: "Amul Taaza Toned Fresh Milk",
            pack_summary: "500 ml",
            offers: [
              {
                platform_id: "blinkit",
                catalog_id: SAMPLE_CATALOG[0].offers.blinkit.catalogId,
                match_type: "exact" as const,
              },
              {
                platform_id: "bbnow",
                catalog_id: SAMPLE_CATALOG[0].offers.bbnow.catalogId,
                match_type: "pack_variance" as const,
              },
            ],
          },
        ],
      }),
    };

    const outcome = await clusterSearchProducts("Amul Taaza", fakeMatchApi);
    expect(outcome.source).toBe("backend");
    expect(outcome.matchFreshness).toBe("canonical");
    expect(outcome.products).toHaveLength(1);
    expect(outcome.products[0].canonicalSkuId).toBe(
      "11111111-1111-1111-1111-111111111111"
    );
    expect(outcome.products[0].offers.bbnow.matchType).toBe("pack_variance");
  });

  it("degrades gracefully to local_fallback when backend is unreachable", async () => {
    const failingMatchApi = {
      matchClusterV1MatchClusterPost: async () => {
        throw new Error("Network unreachable");
      },
    };

    const outcome = await clusterSearchProducts("Tata Salt", failingMatchApi);
    expect(outcome.source).toBe("local_fallback");
    expect(outcome.matchFreshness).toBe("provisional");
    expect(outcome.products).toHaveLength(1);
    expect(outcome.products[0].id).toBe("tata-salt-1kg");
  });

  it("matches at least 1 catalog product for every quick-search chip", async () => {
    const failingMatchApi = {
      matchClusterV1MatchClusterPost: async () => {
        throw new Error("Offline");
      },
    };

    for (const chip of QUICK_SEARCH_CHIPS) {
      const outcome = await clusterSearchProducts(chip, failingMatchApi);
      expect(outcome.products.length, `Chip "${chip}" should match >= 1 product`).toBeGreaterThanOrEqual(1);
    }
  });
});

describe("basketReducer", () => {
  it("adds, increments, decrements, removes, and clears items", () => {
    let state = basketReducer([], {
      type: "ADD_ITEM",
      product: sampleClustered,
    });
    expect(state).toHaveLength(1);
    expect(state[0].quantity).toBe(1);

    state = basketReducer(state, {
      type: "INCREMENT_ITEM",
      productId: sampleClustered.id,
    });
    expect(state[0].quantity).toBe(2);

    state = basketReducer(state, {
      type: "DECREMENT_ITEM",
      productId: sampleClustered.id,
    });
    expect(state[0].quantity).toBe(1);

    state = basketReducer(state, {
      type: "DECREMENT_ITEM",
      productId: sampleClustered.id,
    });
    expect(state).toHaveLength(0);

    state = basketReducer(state, {
      type: "ADD_ITEM",
      product: sampleClustered,
    });
    state = basketReducer(state, {
      type: "REMOVE_ITEM",
      productId: sampleClustered.id,
    });
    expect(state).toHaveLength(0);

    state = basketReducer(
      [{ product: sampleClustered, quantity: 3 }],
      { type: "CLEAR_BASKET" }
    );
    expect(state).toHaveLength(0);
  });
});
