import { formatRupees } from "../lib/pricing";
import type { BackendHealthState, StoreConfigSummary } from "../types/domain";
import { StoreLogo } from "./StoreLogo";

interface ConfigsViewProps {
  configs: StoreConfigSummary[];
  configSource: "backend" | "fallback";
  health: BackendHealthState;
  onRefresh: () => void;
}

export function ConfigsView({
  configs,
  configSource,
  health,
  onRefresh,
}: ConfigsViewProps) {
  return (
    <section className="view-section">
      <div className="section-header-row">
        <div>
          <h1 className="page-title">Stores &amp; Live Provider Configs</h1>
          <p className="page-subtitle">
            Live control-plane metadata from <code>GET /v1/configs</code> and{" "}
            <code>GET /healthz</code> across all 7 Indian quick-commerce
            stores.
          </p>
        </div>
        <div className="configs-actions">
          <span
            className={`source-badge ${
              configSource === "backend" ? "is-backend" : "is-fallback"
            }`}
          >
            {configSource === "backend"
              ? "Live /v1/configs"
              : "Bundled Fallback Configs"}
          </span>
          <button type="button" className="btn-secondary" onClick={onRefresh}>
            Refresh
          </button>
        </div>
      </div>

      <div className="privacy-banner">
        <span className="privacy-shield" aria-hidden="true">
          🛡️
        </span>
        <div>
          <strong>100% On-Device Credential Isolation</strong>
          <p>
            Store sessions, delivery addresses, and cart quotes stay strictly on
            your device — never uploaded to SmartSaver servers.
          </p>
        </div>
      </div>

      <div className="health-banner">
        <div>
          <strong>Backend Health:</strong>{" "}
          <span>
            {health.status.toUpperCase()} (db: {health.db})
          </span>
        </div>
        <span className="health-time">
          {health.checkedAt ? `Last checked ${health.checkedAt}` : "Checking..."}
        </span>
      </div>

      <div className="configs-grid">
        {configs.map((cfg) => (
          <article key={cfg.platformId} className="config-card">
            <div className="config-card-head">
              <div className="store-name-wrap">
                <StoreLogo storeId={cfg.platformId} size={36} />
                <div>
                  <h2 className="config-store-name">{cfg.displayName}</h2>
                  <code className="config-platform-id">{cfg.platformId}</code>
                </div>
              </div>
              <span
                className={`milestone-badge ${
                  cfg.enabled ? "is-active" : "is-staged"
                }`}
              >
                {cfg.enabled ? "M1 Active" : "M2 Staged"}
              </span>
            </div>

            <div className="config-section">
              <div className="config-section-title">Fee Slabs</div>
              <div className="config-kv-grid">
                <div>
                  <span>Min Order</span>
                  <strong>{formatRupees(cfg.feeSlabs.minOrderPaise)}</strong>
                </div>
                <div>
                  <span>Free Delivery</span>
                  <strong>
                    {formatRupees(cfg.feeSlabs.freeDeliveryThresholdPaise)}
                  </strong>
                </div>
                <div>
                  <span>Delivery Fee</span>
                  <strong>
                    {formatRupees(cfg.feeSlabs.baseDeliveryFeePaise)}
                  </strong>
                </div>
                <div>
                  <span>Small Cart Fee</span>
                  <strong>
                    {formatRupees(cfg.feeSlabs.smallCartFeePaise)}
                  </strong>
                </div>
                <div>
                  <span>Handling Fee</span>
                  <strong>
                    {formatRupees(cfg.feeSlabs.handlingFeePaise)}
                  </strong>
                </div>
              </div>
            </div>

            <div className="config-section">
              <div className="config-section-title">Capabilities</div>
              <div className="cap-tags">
                <span className="cap-tag">
                  warm: {cfg.capabilities.warmMode}
                </span>
                <span className="cap-tag">
                  handoff: {cfg.capabilities.appHandoffSupport}
                </span>
                <span className="cap-tag">
                  guest_search: {cfg.capabilities.guestSearch ? "yes" : "no"}
                </span>
                <span className="cap-tag">
                  cart_poll:{" "}
                  {cfg.capabilities.supportsReadOnlyCartPoll ? "yes" : "no"}
                </span>
              </div>
            </div>
          </article>
        ))}
      </div>
    </section>
  );
}
