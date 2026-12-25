import type { ExtractedProduct, PlatformId } from "../lib/compare";

const HOST_TO_PLATFORM: Array<{ host: string; platformId: PlatformId }> = [
  { host: "blinkit.com", platformId: "blinkit" },
  { host: "www.zepto.com", platformId: "zepto" },
  { host: "zepto.com", platformId: "zepto" },
  { host: "www.swiggy.com", platformId: "instamart" },
  { host: "www.bigbasket.com", platformId: "bbnow" },
  { host: "www.flipkart.com", platformId: "flipkart_minutes" },
  { host: "www.amazon.in", platformId: "amazon_now" },
  { host: "www.jiomart.com", platformId: "jiomart" }
];

const PACK_REGEX =
  /(\d+(?:\.\d+)?\s*(?:x\s*\d+(?:\.\d+)?\s*)?(?:kg|g|gm|gms|ml|l|ltr|litre|litres|pc|pcs|pack|packs|unit|units|pouch|tablets|capsules))\b/i;

const TITLE_SELECTORS: Record<PlatformId, string[]> = {
  blinkit: ['[data-testid="product-title"]', "h1"],
  zepto: ['[data-testid="product-title"]', "h1"],
  instamart: ['[data-testid="item-name"]', "h1"],
  bbnow: ['h1[class*="Description"]', "h1"],
  flipkart_minutes: ["span.VU-ZEz", "h1"],
  amazon_now: ["#productTitle", "h1"],
  jiomart: ["#pdp_product_name", "h1"]
};

const PACK_SELECTORS: Record<PlatformId, string[]> = {
  blinkit: ['[data-testid="product-weight"]', '[class*="weight"]'],
  zepto: ['[data-testid="product-quantity"]', '[class*="pack"]'],
  instamart: ['[data-testid="item-quantity"]', '[class*="quantity"]'],
  bbnow: ['[class*="PackSize"]', '[data-testid="pack-size"]'],
  flipkart_minutes: ['[class*="pack"]', '[class*="weight"]'],
  amazon_now: ["#variation_size_name .selection", '[class*="size"]'],
  jiomart: ['[class*="pack"]', '[class*="weight"]']
};

const PRICE_SELECTORS: Record<PlatformId, string[]> = {
  blinkit: ['[data-testid="product-price"]', '[class*="price"]'],
  zepto: ['[data-testid="product-price"]', '[class*="price"]'],
  instamart: ['[data-testid="item-price"]', '[class*="price"]'],
  bbnow: ['[data-testid="product-price"]', 'td[class*="Price"]', '[class*="price"]'],
  flipkart_minutes: ["div.Nx9bqj", '[class*="price"]'],
  amazon_now: [".a-price .a-offscreen", ".a-price-whole"],
  jiomart: ["#price_section .jm-heading-xs", '[class*="price"]']
};

export function detectPlatformFromUrl(urlString: string): PlatformId | null {
  try {
    const parsed = new URL(urlString);
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") {
      return null;
    }
    const hostname = parsed.hostname.toLowerCase();
    for (const entry of HOST_TO_PLATFORM) {
      if (hostname === entry.host) {
        if (
          entry.platformId === "instamart" &&
          !parsed.pathname.includes("instamart")
        ) {
          return null;
        }
        return entry.platformId;
      }
    }
    return null;
  } catch {
    return null;
  }
}

export function extractPackText(text: string): string {
  const match = text.match(PACK_REGEX);
  return match ? match[1].replace(/\s+/g, " ").trim() : "";
}

export function extractCatalogId(
  urlString: string,
  platformId: PlatformId
): string {
  try {
    const parsed = new URL(urlString);
    const path = parsed.pathname;

    switch (platformId) {
      case "blinkit": {
        const m = path.match(/\/prid\/([a-zA-Z0-9_-]+)/);
        if (m) return m[1];
        break;
      }
      case "zepto": {
        const m = path.match(/\/pvid\/([a-zA-Z0-9_-]+)/);
        if (m) return m[1];
        break;
      }
      case "instamart": {
        const m = path.match(/\/instamart\/item\/([a-zA-Z0-9_-]+)/);
        if (m) return m[1];
        const q = parsed.searchParams.get("itemId");
        if (q) return q;
        break;
      }
      case "bbnow": {
        const m = path.match(/\/pd\/(\d+)/);
        if (m) return m[1];
        break;
      }
      case "flipkart_minutes": {
        const pid = parsed.searchParams.get("pid");
        if (pid) return pid;
        const m = path.match(/\/p\/([a-zA-Z0-9]+)/);
        if (m) return m[1];
        break;
      }
      case "amazon_now": {
        const m = path.match(/\/dp\/([A-Z0-9]{10})/);
        if (m) return m[1];
        break;
      }
      case "jiomart": {
        const m = path.match(/\/p\/[^/]+\/(\d+)/);
        if (m) return m[1];
        break;
      }
    }

    const segments = path.split("/").filter(Boolean);
    return segments[segments.length - 1] ?? "unknown";
  } catch {
    return "unknown";
  }
}

export function parsePricePaise(
  rawPriceText: string | null | undefined
): number | null {
  if (!rawPriceText) {
    return null;
  }
  const cleaned = rawPriceText.replace(/,/g, "");
  const match = cleaned.match(/(\d+(?:\.\d{1,2})?)/);
  if (!match) {
    return null;
  }
  const value = Number.parseFloat(match[1]);
  if (!Number.isFinite(value) || value <= 0) {
    return null;
  }
  return Math.round(value * 100);
}

function queryFirstText(doc: Document, selectors: string[]): string {
  for (const selector of selectors) {
    const el = doc.querySelector(selector);
    const text = el?.textContent?.trim();
    if (text) {
      return text;
    }
  }
  return "";
}

export function extractProductFromDocument(
  doc: Document,
  urlString: string
): ExtractedProduct | null {
  const platformId = detectPlatformFromUrl(urlString);
  if (!platformId) {
    return null;
  }

  let rawTitle = queryFirstText(doc, TITLE_SELECTORS[platformId]);
  if (!rawTitle) {
    const ogTitle = doc
      .querySelector('meta[property="og:title"]')
      ?.getAttribute("content")
      ?.trim();
    if (ogTitle) {
      rawTitle = ogTitle;
    }
  }

  if (!rawTitle) {
    return null;
  }

  const packFromDom = queryFirstText(doc, PACK_SELECTORS[platformId]);
  const rawPackText =
    extractPackText(packFromDom) || extractPackText(rawTitle) || "";

  const priceText = queryFirstText(doc, PRICE_SELECTORS[platformId]);
  const pricePaise = parsePricePaise(priceText);

  return {
    platformId,
    catalogId: extractCatalogId(urlString, platformId),
    rawTitle,
    rawPackText,
    pricePaise,
    url: urlString
  };
}
