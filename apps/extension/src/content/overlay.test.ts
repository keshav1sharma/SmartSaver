import { describe, expect, it } from "vitest";
import type { ComparisonResult } from "../lib/compare";
import { OVERLAY_HOST_ID, renderShadowOverlay } from "./overlay";

const SAMPLE_COMPARISON: ComparisonResult = {
  query: "Amul Taaza Toned Milk 500 ml",
  canonicalTitle: "Amul Taaza Toned Milk",
  packSummary: "500 ml",
  currentPlatformId: "blinkit",
  quotes: [
    {
      platformId: "zepto",
      displayName: "Zepto",
      pricePaise: 2600,
      etaMinutes: 8,
      inStock: true,
      storeUrl: "https://www.zepto.com/search?query=Amul"
    },
    {
      platformId: "blinkit",
      displayName: "Blinkit",
      pricePaise: 2800,
      etaMinutes: 10,
      inStock: true,
      storeUrl: "https://blinkit.com/s/?q=Amul"
    }
  ],
  bestStore: {
    platformId: "zepto",
    displayName: "Zepto",
    pricePaise: 2600,
    etaMinutes: 8,
    inStock: true,
    storeUrl: "https://www.zepto.com/search?query=Amul"
  },
  savingsPaise: 200,
  source: "local_fallback",
  smartSaverUrl: "https://smartsaver.in/compare?q=Amul"
};

describe("Shadow DOM overlay", () => {
  it("renders inside an open ShadowRoot with zero CSS bleed into host document", () => {
    document.body.innerHTML = `<main id="host-page"><h1>Store Page</h1></main>`;

    const host = renderShadowOverlay(document.body, SAMPLE_COMPARISON);

    expect(host.id).toBe(OVERLAY_HOST_ID);
    expect(host.innerHTML).toBe("");
    expect(host.shadowRoot).not.toBeNull();
    expect(document.head.querySelectorAll("style").length).toBe(0);

    const shadow = host.shadowRoot!;
    expect(shadow.querySelector("style")?.textContent).toContain(":host");
    expect(shadow.querySelector(".ss-pill")?.textContent).toContain("Best: ₹26 on Zepto");
    expect(shadow.querySelector(".ss-savings")?.textContent).toBe("Save ₹2");

    const drawer = shadow.querySelector(".ss-drawer") as HTMLDivElement;
    expect(drawer.hidden).toBe(true);

    (shadow.querySelector(".ss-pill") as HTMLButtonElement).click();
    expect(drawer.hidden).toBe(false);

    const cta = shadow.querySelector(".ss-cta") as HTMLAnchorElement;
    expect(cta.textContent).toBe("Compare in SmartSaver");
    expect(cta.href).toBe("https://smartsaver.in/compare?q=Amul");
  });
});
