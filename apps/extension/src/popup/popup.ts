import {
  STORE_DISPLAY_NAMES,
  formatRupees,
  type ExtensionMessage,
  type ExtensionStatusPayload
} from "../lib/compare";
import { detectPlatformFromUrl } from "../content/product_extractor";

function renderPopup(
  status: ExtensionStatusPayload,
  tabUrl: string | undefined
): void {
  const healthBadge = document.getElementById("health-badge");
  const activeStoreEl = document.getElementById("active-store");
  const comparisonCard = document.getElementById("comparison-card");
  const productTitleEl = document.getElementById("product-title");
  const productPackEl = document.getElementById("product-pack");
  const quotesListEl = document.getElementById("quotes-list");
  const compareLinkEl = document.getElementById("compare-link") as HTMLAnchorElement | null;

  if (healthBadge) {
    healthBadge.textContent = status.backendOnline
      ? "Backend Online"
      : "Offline (Local Mode)";
    healthBadge.className = status.backendOnline
      ? "badge badge-online"
      : "badge badge-offline";
  }

  const detectedFromTab = tabUrl ? detectPlatformFromUrl(tabUrl) : null;
  const activePlatform = detectedFromTab ?? status.activePlatformId;

  if (activeStoreEl) {
    activeStoreEl.textContent = activePlatform
      ? STORE_DISPLAY_NAMES[activePlatform]
      : "Open a supported grocery store tab";
  }

  const comparison = status.lastComparison;
  if (comparison && comparisonCard && productTitleEl && productPackEl && quotesListEl) {
    comparisonCard.hidden = false;
    productTitleEl.textContent = comparison.canonicalTitle;
    productPackEl.textContent = comparison.packSummary;
    quotesListEl.replaceChildren();

    for (const quote of comparison.quotes) {
      const row = document.createElement("div");
      const isBest = comparison.bestStore?.platformId === quote.platformId;
      row.className = isBest ? "quote-row quote-best" : "quote-row";

      const name = document.createElement("span");
      name.textContent = `${quote.displayName} (${quote.etaMinutes}m)`;

      const price = document.createElement("span");
      price.textContent = formatRupees(quote.pricePaise);

      row.appendChild(name);
      row.appendChild(price);
      quotesListEl.appendChild(row);
    }

    if (compareLinkEl) {
      compareLinkEl.href = comparison.smartSaverUrl;
      compareLinkEl.textContent = "Compare in SmartSaver";
    }
  }
}

function initPopup(): void {
  if (typeof chrome === "undefined" || !chrome.runtime?.sendMessage) {
    return;
  }

  const msg: ExtensionMessage = { type: "GET_STATUS" };
  chrome.runtime.sendMessage(msg, (status?: ExtensionStatusPayload) => {
    if (chrome.runtime.lastError || !status) {
      return;
    }
    if (chrome.tabs?.query) {
      chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
        renderPopup(status, tabs[0]?.url);
      });
    } else {
      renderPopup(status, undefined);
    }
  });
}

document.addEventListener("DOMContentLoaded", initPopup);
