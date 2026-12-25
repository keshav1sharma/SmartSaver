import {
  formatRupees,
  type ComparisonResult,
  type ExtensionMessage
} from "../lib/compare";
import { extractProductFromDocument } from "./product_extractor";

export const OVERLAY_HOST_ID = "smartsaver-overlay-host";

const OVERLAY_STYLES = `
:host {
  all: initial;
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 2147483647;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
}
* {
  box-sizing: border-box;
  margin: 0;
  padding: 0;
}
.ss-root {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 8px;
}
.ss-pill {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 999px;
  border: 1px solid #0f766e;
  background: #0f172a;
  color: #f8fafc;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.28);
}
.ss-savings {
  background: #10b981;
  color: #052e16;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}
.ss-drawer {
  width: 310px;
  background: #ffffff;
  color: #0f172a;
  border: 1px solid #cbd5e1;
  border-radius: 14px;
  padding: 14px;
  box-shadow: 0 14px 32px rgba(15, 23, 42, 0.22);
}
.ss-drawer[hidden] {
  display: none;
}
.ss-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 10px;
}
.ss-title {
  font-size: 13px;
  font-weight: 700;
  line-height: 1.3;
  color: #0f172a;
}
.ss-pack {
  font-size: 11px;
  color: #475569;
  margin-top: 2px;
}
.ss-close {
  border: none;
  background: #f1f5f9;
  color: #334155;
  width: 24px;
  height: 24px;
  border-radius: 999px;
  cursor: pointer;
  font-size: 14px;
  flex-shrink: 0;
}
.ss-rows {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 12px;
}
.ss-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px 10px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  font-size: 12px;
}
.ss-row-best {
  background: #ecfdf5;
  border-color: #10b981;
}
.ss-store-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.ss-store-name {
  font-weight: 600;
  color: #0f172a;
}
.ss-store-eta {
  font-size: 11px;
  color: #64748b;
}
.ss-price {
  font-weight: 700;
  font-size: 13px;
  color: #0f172a;
}
.ss-cta {
  display: block;
  text-align: center;
  padding: 9px 12px;
  border-radius: 8px;
  background: #0f766e;
  color: #ffffff;
  text-decoration: none;
  font-size: 12px;
  font-weight: 600;
}
`;

export function renderShadowOverlay(
  parent: HTMLElement,
  comparison: ComparisonResult
): HTMLElement {
  const existing = parent.querySelector(`#${OVERLAY_HOST_ID}`);
  if (existing) {
    existing.remove();
  }

  const host = parent.ownerDocument.createElement("div");
  host.id = OVERLAY_HOST_ID;
  const shadow = host.attachShadow({ mode: "open" });

  const style = parent.ownerDocument.createElement("style");
  style.textContent = OVERLAY_STYLES;
  shadow.appendChild(style);

  const root = parent.ownerDocument.createElement("div");
  root.className = "ss-root";

  const drawer = parent.ownerDocument.createElement("div");
  drawer.className = "ss-drawer";
  drawer.hidden = true;

  const header = parent.ownerDocument.createElement("div");
  header.className = "ss-header";

  const titleWrap = parent.ownerDocument.createElement("div");
  const titleEl = parent.ownerDocument.createElement("div");
  titleEl.className = "ss-title";
  titleEl.textContent = comparison.canonicalTitle;

  const packEl = parent.ownerDocument.createElement("div");
  packEl.className = "ss-pack";
  packEl.textContent = comparison.packSummary;

  titleWrap.appendChild(titleEl);
  titleWrap.appendChild(packEl);

  const closeBtn = parent.ownerDocument.createElement("button");
  closeBtn.type = "button";
  closeBtn.className = "ss-close";
  closeBtn.setAttribute("aria-label", "Close comparison");
  closeBtn.textContent = "×";
  closeBtn.addEventListener("click", () => {
    drawer.hidden = true;
  });

  header.appendChild(titleWrap);
  header.appendChild(closeBtn);
  drawer.appendChild(header);

  const rows = parent.ownerDocument.createElement("div");
  rows.className = "ss-rows";

  for (const quote of comparison.quotes) {
    const isBest =
      comparison.bestStore?.platformId === quote.platformId && quote.inStock;
    const row = parent.ownerDocument.createElement("div");
    row.className = isBest ? "ss-row ss-row-best" : "ss-row";

    const meta = parent.ownerDocument.createElement("div");
    meta.className = "ss-store-meta";

    const storeName = parent.ownerDocument.createElement("span");
    storeName.className = "ss-store-name";
    storeName.textContent = isBest
      ? `${quote.displayName} (Best)`
      : quote.displayName;

    const eta = parent.ownerDocument.createElement("span");
    eta.className = "ss-store-eta";
    eta.textContent = quote.inStock ? `${quote.etaMinutes} min` : "Out of stock";

    meta.appendChild(storeName);
    meta.appendChild(eta);

    const price = parent.ownerDocument.createElement("span");
    price.className = "ss-price";
    price.textContent = quote.inStock ? formatRupees(quote.pricePaise) : "OOS";

    row.appendChild(meta);
    row.appendChild(price);
    rows.appendChild(row);
  }
  drawer.appendChild(rows);

  const cta = parent.ownerDocument.createElement("a");
  cta.className = "ss-cta";
  cta.href = comparison.smartSaverUrl;
  cta.target = "_blank";
  cta.rel = "noopener noreferrer";
  cta.textContent = "Compare in SmartSaver";
  drawer.appendChild(cta);

  const pill = parent.ownerDocument.createElement("button");
  pill.type = "button";
  pill.className = "ss-pill";

  const pillLabel = parent.ownerDocument.createElement("span");
  pillLabel.textContent = comparison.bestStore
    ? `Best: ${formatRupees(comparison.bestStore.pricePaise)} on ${comparison.bestStore.displayName}`
    : "Compare Prices";
  pill.appendChild(pillLabel);

  if (comparison.savingsPaise > 0) {
    const savingsBadge = parent.ownerDocument.createElement("span");
    savingsBadge.className = "ss-savings";
    savingsBadge.textContent = `Save ${formatRupees(comparison.savingsPaise)}`;
    pill.appendChild(savingsBadge);
  }

  pill.addEventListener("click", () => {
    drawer.hidden = !drawer.hidden;
  });

  root.appendChild(drawer);
  root.appendChild(pill);
  shadow.appendChild(root);
  parent.appendChild(host);

  return host;
}

function bootstrapContentOverlay(): void {
  if (
    typeof document === "undefined" ||
    typeof window === "undefined" ||
    typeof chrome === "undefined" ||
    !chrome.runtime?.sendMessage
  ) {
    return;
  }

  const product = extractProductFromDocument(document, window.location.href);
  if (!product || !document.body) {
    return;
  }

  const message: ExtensionMessage = {
    type: "COMPARE_PRODUCT",
    product
  };

  chrome.runtime.sendMessage(message, (response?: ComparisonResult) => {
    if (chrome.runtime.lastError || !response || !document.body) {
      return;
    }
    renderShadowOverlay(document.body, response);
  });
}

bootstrapContentOverlay();
