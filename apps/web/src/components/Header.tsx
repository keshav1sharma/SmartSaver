import type { BackendHealthState } from "../types/domain";

export type ActiveTab = "compare" | "basket" | "configs";

interface HeaderProps {
  activeTab: ActiveTab;
  onSelectTab: (tab: ActiveTab) => void;
  basketCount: number;
  health: BackendHealthState;
}

export function Header({
  activeTab,
  onSelectTab,
  basketCount,
  health,
}: HeaderProps) {
  return (
    <header className="app-header">
      <div className="header-inner">
        <div className="brand-block">
          <div className="brand-mark" aria-hidden="true">
            S
          </div>
          <div>
            <div className="brand-title">SmartSaver</div>
            <div className="brand-subtitle">
              Quick-Commerce Price &amp; Basket Intelligence
            </div>
          </div>
        </div>

        <nav className="nav-tabs" aria-label="Primary navigation">
          <button
            type="button"
            className={`nav-tab ${activeTab === "compare" ? "is-active" : ""}`}
            onClick={() => onSelectTab("compare")}
          >
            Compare &amp; Search
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === "basket" ? "is-active" : ""}`}
            onClick={() => onSelectTab("basket")}
          >
            Basket &amp; Split-Cart
            {basketCount > 0 && (
              <span className="nav-badge">{basketCount}</span>
            )}
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === "configs" ? "is-active" : ""}`}
            onClick={() => onSelectTab("configs")}
          >
            Stores &amp; Live Configs
          </button>
        </nav>

        <div
          className={`health-pill is-${health.status}`}
          title={
            health.checkedAt
              ? `Backend ${health.status} (DB: ${health.db}) at ${health.checkedAt}`
              : "Checking backend health"
          }
        >
          <span className="health-dot" />
          <span>
            {health.status === "online"
              ? "API Online"
              : health.status === "checking"
                ? "Checking API"
                : "Offline Mode"}
          </span>
        </div>
      </div>
    </header>
  );
}
