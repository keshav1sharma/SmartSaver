import { describe, expect, it } from "vitest";
import {
  detectPlatformFromUrl,
  extractCatalogId,
  extractPackText,
  extractProductFromDocument,
  parsePricePaise
} from "./product_extractor";

function makeDoc(html: string): Document {
  return new DOMParser().parseFromString(html, "text/html");
}

describe("product_extractor", () => {
  it("detects supported store platforms from URLs", () => {
    expect(detectPlatformFromUrl("https://blinkit.com/prn/milk/prid/19512")).toBe("blinkit");
    expect(detectPlatformFromUrl("https://www.zepto.com/pn/curd/pvid/abc-123")).toBe("zepto");
    expect(detectPlatformFromUrl("https://www.swiggy.com/instamart/item/XYZ99")).toBe("instamart");
    expect(detectPlatformFromUrl("https://www.swiggy.com/restaurants")).toBeNull();
    expect(detectPlatformFromUrl("https://www.bigbasket.com/pd/40023456/amul-milk/")).toBe("bbnow");
    expect(detectPlatformFromUrl("https://example.com/product")).toBeNull();
  });

  it("extracts Blinkit product title, pack size, catalog ID, and integer paise price", () => {
    const doc = makeDoc(`
      <html><body>
        <h1 data-testid="product-title">Amul Taaza Toned Milk</h1>
        <div data-testid="product-weight">500 ml</div>
        <div data-testid="product-price">₹28</div>
      </body></html>
    `);

    const product = extractProductFromDocument(
      doc,
      "https://blinkit.com/prn/amul-taaza-toned-milk/prid/19512"
    );

    expect(product).toEqual({
      platformId: "blinkit",
      catalogId: "19512",
      rawTitle: "Amul Taaza Toned Milk",
      rawPackText: "500 ml",
      pricePaise: 2800,
      url: "https://blinkit.com/prn/amul-taaza-toned-milk/prid/19512"
    });
  });

  it("extracts Zepto product with pack size embedded in title", () => {
    const doc = makeDoc(`
      <html><body>
        <h1>Aashirvaad Shudh Chakki Atta 5 kg</h1>
        <span data-testid="product-price">Rs. 249.50</span>
      </body></html>
    `);

    const product = extractProductFromDocument(
      doc,
      "https://www.zepto.com/pn/aashirvaad-atta/pvid/pvid-7788"
    );

    expect(product).toMatchObject({
      platformId: "zepto",
      catalogId: "pvid-7788",
      rawTitle: "Aashirvaad Shudh Chakki Atta 5 kg",
      rawPackText: "5 kg",
      pricePaise: 24950
    });
  });

  it("extracts Instamart and BigBasket products", () => {
    const instamartDoc = makeDoc(`
      <html><body>
        <h1 data-testid="item-name">Mother Dairy Classic Curd</h1>
        <span data-testid="item-quantity">400 g</span>
        <span data-testid="item-price">₹35</span>
      </body></html>
    `);
    const instamart = extractProductFromDocument(
      instamartDoc,
      "https://www.swiggy.com/instamart/item/IM-4001"
    );
    expect(instamart).toMatchObject({
      platformId: "instamart",
      catalogId: "IM-4001",
      rawTitle: "Mother Dairy Classic Curd",
      rawPackText: "400 g",
      pricePaise: 3500
    });

    const bbDoc = makeDoc(`
      <html><body>
        <h1 class="Description___StyledH-sc">Tata Salt Vacuum Evaporated</h1>
        <div class="PackSize">1 kg</div>
        <div data-testid="product-price">₹28</div>
      </body></html>
    `);
    const bb = extractProductFromDocument(
      bbDoc,
      "https://www.bigbasket.com/pd/241600/tata-salt/"
    );
    expect(bb).toMatchObject({
      platformId: "bbnow",
      catalogId: "241600",
      rawTitle: "Tata Salt Vacuum Evaporated",
      rawPackText: "1 kg",
      pricePaise: 2800
    });
  });

  it("handles pack text and price parsing edge cases", () => {
    expect(extractPackText("Pack of 2 x 500 ml")).toBe("2 x 500 ml");
    expect(extractPackText("Fresh Tomatoes")).toBe("");
    expect(parsePricePaise("₹1,249.50")).toBe(124950);
    expect(parsePricePaise("invalid")).toBeNull();
    expect(extractCatalogId("https://www.amazon.in/dp/B08XYZ1234", "amazon_now")).toBe("B08XYZ1234");
  });
});
