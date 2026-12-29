import type { BackendHealthState } from "../types/domain";

export type ActiveTab = "home" | "compare" | "basket" | "configs";

interface HeaderProps {
  activeTab: ActiveTab;
  onSelectTab: (tab: ActiveTab) => void;
  basketCount: number;
  health: BackendHealthState;
  theme: "light" | "dark";
  onToggleTheme: () => void;
}

export function Header({
  activeTab,
  onSelectTab,
  basketCount,
  health,
  theme,
  onToggleTheme,
}: HeaderProps) {
  return (
    <header className="app-header">
      <div className="header-inner">
        <button
          type="button"
          className="brand-block"
          onClick={() => onSelectTab("home")}
        >
          <span className="brand-mark" aria-hidden="true">
            <svg viewBox="0 0 28 28" width="22" height="22">
              <path
                d="M5 12H23L20.8 22H7.2L5 12Z"
                fill="none"
                stroke="currentColor"
                strokeWidth="2.2"
                strokeLinejoin="round"
              />
              <path
                d="M9.5 12L13 6.5M18.5 12L15 6.5"
                stroke="currentColor"
                strokeWidth="2.2"
                strokeLinecap="round"
              />
              <path
                d="M14 20C14 16 17.5 14 20 14C20 17.5 17.5 20 14 20Z"
                fill="currentColor"
              />
            </svg>
          </span>
          <span className="brand-text">
            <span className="brand-title">SmartSaver</span>
            <span className="brand-subtitle">
              Botanical Quick-Commerce Intelligence
            </span>
          </span>
        </button>

        <nav className="nav-tabs" aria-label="Primary navigation">
          <button
            type="button"
            className={`nav-tab ${activeTab === "home" ? "is-active" : ""}`}
            onClick={() => onSelectTab("home")}
          >
            Home
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === "compare" ? "is-active" : ""}`}
            onClick={() => onSelectTab("compare")}
          >
            Compare
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === "basket" ? "is-active" : ""}`}
            onClick={() => onSelectTab("basket")}
          >
            Basket
            {basketCount > 0 && (
              <span className="nav-badge">{basketCount}</span>
            )}
          </button>
          <button
            type="button"
            className={`nav-tab ${activeTab === "configs" ? "is-active" : ""}`}
            onClick={() => onSelectTab("configs")}
          >
            Stores
          </button>
        </nav>

        <div className="header-right">
          <button
            type="button"
            className="theme-toggle-btn"
            onClick={onToggleTheme}
            aria-label={`Switch to ${theme === "light" ? "dark" : "light"} mode`}
            title={`Switch to ${theme === "light" ? "dark" : "light"} mode`}
          >
            {theme === "light" ? "🌙 Dark" : "☀️ Light"}
          </button>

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
                ? "Live API"
                : health.status === "checking"
                  ? "Syncing"
                  : "Demo Mode"}
            </span>
          </div>
        </div>
      </div>
    </header>
  );
}
