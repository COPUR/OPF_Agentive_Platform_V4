import { useEffect, useState } from 'react';
import { Sidebar } from './components/Sidebar';
import { Dashboard } from './components/Dashboard';
import { ApiCatalog } from './components/ApiCatalog';
import { TppOnboarding } from './components/TppOnboarding';
import { VrpBilling } from './components/VrpBilling';
import { BulkPayroll } from './components/BulkPayroll';
import { InsuranceHub } from './components/InsuranceHub';
import { FxRemittanceHub } from './components/FxRemittanceHub';
import { getRuntimeConfig } from './config/env';
import { completePkceCallback, startPkceLogin, type AuthSession } from './auth/pkceAuth';

function App() {
  const [currentView, setView] = useState('dashboard');
  const [session, setSession] = useState<AuthSession | null>(null);
  const [authError, setAuthError] = useState('');
  const [authorizing, setAuthorizing] = useState(true);
  const [config] = useState(() => getRuntimeConfig());

  useEffect(() => {
    if (session) return;
    let active = true;
    async function initAuth() {
      const url = new URL(window.location.href);
      if (url.pathname === '/callback' && (url.searchParams.has('code') || url.searchParams.has('error'))) {
        try {
          const authSession = await completePkceCallback(config, url.searchParams);
          if (!active) return;
          window.history.replaceState({}, '', '/');
          setSession(authSession);
          setAuthorizing(false);
        } catch (err: unknown) {
          if (!active) return;
          setAuthError(err instanceof Error ? err.message : 'OIDC sign-in failed');
          setAuthorizing(false);
        }
        return;
      }

      if (!config.oidcIssuerUrl) {
        setAuthError('OIDC issuer URL is not configured in runtime environment');
        setAuthorizing(false);
        return;
      }
      await startPkceLogin(config);
    }

    initAuth();
    return () => {
      active = false;
    };
  }, [config, session]);

  if (authError) {
    return (
      <main className="main-content">
        <h1>Open Finance Sign-In Error</h1>
        <div className="alert-error" role="alert">
          {authError}
        </div>
      </main>
    );
  }

  if (authorizing || !session) {
    return (
      <main className="main-content">
        <h1>Open Finance Dashboard</h1>
        <p aria-live="polite">Redirecting to OIDC PKCE sign-in...</p>
      </main>
    );
  }

  return (
    <div className="app-container">
      <Sidebar currentView={currentView} setView={setView} />
      <main className="main-content">
        {currentView === 'dashboard' && (
          <Dashboard
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
            customerSubject={session.subject}
          />
        )}
        {currentView === 'catalog' && <ApiCatalog />}
        {currentView === 'onboarding' && (
          <TppOnboarding
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
          />
        )}
        {currentView === 'vrp' && (
          <VrpBilling
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
          />
        )}
        {currentView === 'bulk' && (
          <BulkPayroll
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
          />
        )}
        {currentView === 'insurance' && (
          <InsuranceHub
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
          />
        )}
        {currentView === 'fx' && (
          <FxRemittanceHub
            apiBaseUrl={config.apiBaseUrl}
            accessToken={session.accessToken}
          />
        )}
      </main>
    </div>
  );
}

export default App;
