import { describe, expect, it } from "vitest";
import manifest from "../../manifest.json";
import dnrRules from "../../rules/dnr_session_headers.json";
import {
  buildLocalFallbackComparison,
  formatRupees,
  sanitizeForMatchCluster,
  type ExtractedProduct
} from "./compare";

describe("sanitizeForMatchCluster", () => {
  it("strips all cookies, tokens, addresses, and CartQuote fields", () => {
    const dirtyProduct = {
      platformId: "blinkit",
      catalogId: "19512",
      rawTitle: "Amul Taaza Toned Milk",
      rawPackText: "500 ml",
      pricePaise: 2800,
      url: "https://blinkit.com/prn/amul/prid/19512",
      cookies: "session=secret-cookie",
      authToken: "Bearer secret-jwt",
      deliveryAddress: "123 MG Road, Bengaluru",
      cartQuote: { totalPaise: 2800 }
    } as unknown as ExtractedProduct;

    const payload = sanitizeForMatchCluster(dirtyProduct);
    const serialized = JSON.stringify(payload);

    expect(serialized).not.toContain("secret-cookie");
    expect(serialized).not.toContain("secret-jwt");
    expect(serialized).not.toContain("MG Road");
    expect(serialized).not.toContain("cartQuote");
    expect(serialized).not.toContain("pricePaise");

    expect(payload).toEqual({
      query: "Amul Taaza Toned Milk",
      results_by_platform: {
        blinkit: [
          {
            catalog_id: "19512",
            raw_title: "Amul Taaza Toned Milk",
            raw_pack_text: "500 ml"
          }
        ]
      }
    });
  });

  it("formats paise and builds deterministic local fallback comparison", () => {
    expect(formatRupees(5200)).toBe("₹52");
    expect(formatRupees(5250)).toBe("₹52.50");

    const comparison = buildLocalFallbackComparison({
      platformId: "blinkit",
      catalogId: "19512",
      rawTitle: "Amul Taaza Toned Milk",
      rawPackText: "500 ml",
      pricePaise: 5400,
      url: "https://blinkit.com/prn/amul/prid/19512"
    });

    expect(comparison.source).toBe("local_fallback");
    expect(comparison.bestStore?.platformId).toBe("zepto");
    expect(comparison.bestStore?.pricePaise).toBe(5200);
    expect(comparison.savingsPaise).toBe(200);
  });
});

describe("MV3 manifest.json and DNR rules", () => {
  it("scopes host_permissions strictly to the 7 compiled store origins", () => {
    expect(manifest.manifest_version).toBe(3);
    expect(manifest.permissions).toEqual([
      "declarativeNetRequest",
      "storage",
      "activeTab"
    ]);
    expect(manifest.host_permissions).toEqual([
      "https://blinkit.com/*",
      "https://www.zepto.com/*",
      "https://bff-gateway.zepto.com/*",
      "https://www.swiggy.com/*",
      "https://www.bigbasket.com/*",
      "https://www.flipkart.com/*",
      "https://www.amazon.in/*",
      "https://www.jiomart.com/*"
    ]);
    expect(manifest.host_permissions).not.toContain("<all_urls>");
    expect(manifest.declarative_net_request.rule_resources[0].path).toBe(
      "rules/dnr_session_headers.json"
    );
  });

  it("configures bbnow x-entry-context DNR rule", () => {
    expect(dnrRules.length).toBeGreaterThan(0);
    expect(dnrRules[0].action.type).toBe("modifyHeaders");
    expect(dnrRules[0].action.requestHeaders).toContainEqual({
      header: "x-entry-context",
      operation: "set",
      value: "bbnow"
    });
    expect(dnrRules[0].condition.urlFilter).toContain("www.bigbasket.com");
  });
});
