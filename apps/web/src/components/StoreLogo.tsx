import { STORE_METADATA } from "../data/catalog";
import type { StoreId } from "../types/domain";

export type StoreBadgeMode = "logoAndName" | "logoOnly" | "adaptive";

const STORE_LOGO_IMAGES: Partial<Record<StoreId, string>> = {
  blinkit: "/stores/store_blinkit.png",
  zepto: "/stores/store_zepto.png",
  instamart: "/stores/store_instamart.png",
  bbnow: "/stores/store_bbnow.png",
  amazon_now: "/stores/store_amazon_now.png",
};

interface StoreLogoProps {
  storeId: StoreId;
  size?: number;
  className?: string;
}

/**
 * Crisp provider app emblem using the official bundled PNG artwork (with clean squircle
 * clipping and light/dark-safe subtle border) and SVG fallback for remaining staged stores.
 */
export function StoreLogo({ storeId, size = 22, className = "" }: StoreLogoProps) {
  const meta = STORE_METADATA[storeId];
  const imgSrc = STORE_LOGO_IMAGES[storeId];
  const radius = Math.max(5, Math.round(size * 0.26));

  return (
    <span
      className={`store-logo-wrap ${className}`}
      style={{ width: size, height: size, borderRadius: radius }}
      title={meta.displayName}
      aria-label={meta.displayName}
      role="img"
    >
      {imgSrc ? (
        <img
          src={imgSrc}
          alt={meta.displayName}
          width={size}
          height={size}
          style={{
            width: "100%",
            height: "100%",
            objectFit: "cover",
            display: "block",
          }}
        />
      ) : storeId === "flipkart_minutes" ? (
        <svg viewBox="0 0 32 32" width={size} height={size} aria-hidden="true">
          <rect width="32" height="32" rx="8" fill="#2563EB" />
          <text
            x="16"
            y="21"
            textAnchor="middle"
            fill="#FDE047"
            fontFamily="Plus Jakarta Sans, Inter, sans-serif"
            fontWeight="800"
            fontSize="14"
          >
            f⚡
          </text>
        </svg>
      ) : (
        <svg viewBox="0 0 32 32" width={size} height={size} aria-hidden="true">
          <rect width="32" height="32" rx="8" fill="#DC2626" />
          <text
            x="16"
            y="21.5"
            textAnchor="middle"
            fill="#FFFFFF"
            fontFamily="Plus Jakarta Sans, Inter, sans-serif"
            fontWeight="800"
            fontSize="16"
          >
            J
          </text>
        </svg>
      )}
    </span>
  );
}

interface StoreBadgeProps {
  storeId: StoreId;
  mode?: StoreBadgeMode;
  logoSize?: number;
  shortName?: boolean;
  className?: string;
}

/**
 * Displays a provider's logo alongside its name, automatically dropping the name to show
 * the crisp logo directly when space is tight (mode="adaptive" or mode="logoOnly").
 */
export function StoreBadge({
  storeId,
  mode = "logoAndName",
  logoSize = 20,
  shortName = false,
  className = "",
}: StoreBadgeProps) {
  const meta = STORE_METADATA[storeId];
  const label = shortName && storeId === "instamart" ? "Instamart" : meta.displayName;

  return (
    <span
      className={`store-badge is-${mode} ${className}`}
      title={meta.displayName}
    >
      <StoreLogo storeId={storeId} size={logoSize} />
      {mode !== "logoOnly" && (
        <span className="store-badge-name">{label}</span>
      )}
    </span>
  );
}
