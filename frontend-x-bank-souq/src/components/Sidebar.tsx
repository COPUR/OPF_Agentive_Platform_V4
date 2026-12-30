interface SidebarProps {
  currentView: string;
  setView: (view: string) => void;
}

export function Sidebar({ currentView, setView }: SidebarProps) {
  return (
    <aside className="sidebar" aria-label="Dashboard Navigation">
      <div className="logo">NEBRAS OPEN FINANCE</div>
      <nav className="nav-links" aria-label="Primary sections">
        <button
          type="button"
          className={`nav-item ${currentView === 'dashboard' ? 'active' : ''}`}
          aria-current={currentView === 'dashboard' ? 'page' : undefined}
          onClick={() => setView('dashboard')}
        >
          Dashboard
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'catalog' ? 'active' : ''}`}
          aria-current={currentView === 'catalog' ? 'page' : undefined}
          onClick={() => setView('catalog')}
        >
          API Catalog
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'onboarding' ? 'active' : ''}`}
          aria-current={currentView === 'onboarding' ? 'page' : undefined}
          onClick={() => setView('onboarding')}
        >
          TPP Admission
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'vrp' ? 'active' : ''}`}
          aria-current={currentView === 'vrp' ? 'page' : undefined}
          onClick={() => setView('vrp')}
        >
          VRP Bills
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'bulk' ? 'active' : ''}`}
          aria-current={currentView === 'bulk' ? 'page' : undefined}
          onClick={() => setView('bulk')}
        >
          Bulk Payroll
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'insurance' ? 'active' : ''}`}
          aria-current={currentView === 'insurance' ? 'page' : undefined}
          onClick={() => setView('insurance')}
        >
          Insurance
        </button>
        <button
          type="button"
          className={`nav-item ${currentView === 'fx' ? 'active' : ''}`}
          aria-current={currentView === 'fx' ? 'page' : undefined}
          onClick={() => setView('fx')}
        >
          FX Remittance
        </button>
      </nav>
    </aside>
  );
}
