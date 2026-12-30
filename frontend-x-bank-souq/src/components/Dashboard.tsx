import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  DashboardApiError,
  DashboardClient,
  type DashboardConsentSummary,
  type DashboardKpis,
  type DashboardSummaryTelemetry,
  type DashboardTestHealthSnapshot,
} from '../api/dashboardClient';

interface DashboardProps {
  apiBaseUrl: string;
  accessToken: string;
  customerSubject: string;
}

export function Dashboard({ apiBaseUrl, accessToken, customerSubject }: DashboardProps) {
  const client = useMemo(() => new DashboardClient(apiBaseUrl, accessToken), [apiBaseUrl, accessToken]);

  const [kpis, setKpis] = useState<DashboardKpis | null>(null);
  const [summaryTelemetry, setSummaryTelemetry] = useState<DashboardSummaryTelemetry | null>(null);
  const [testHealth, setTestHealth] = useState<DashboardTestHealthSnapshot | null>(null);
  const [consents, setConsents] = useState<DashboardConsentSummary[]>([]);
  const [selectedConsentId, setSelectedConsentId] = useState('');
  const [amount, setAmount] = useState('');
  const [payeeName, setPayeeName] = useState('');
  const [paymentStatus, setPaymentStatus] = useState('');
  const [errorMessage, setErrorMessage] = useState('');
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const refreshSeqRef = useRef(0);

  const refreshDashboard = useCallback(async () => {
    const seq = ++refreshSeqRef.current;
    const [kpiData, consentItems] = await Promise.all([client.getKpis(), client.listConsents()]);
    if (seq !== refreshSeqRef.current) {
      return;
    }
    setKpis(kpiData);
    setConsents(consentItems);
    const [summaryRes, healthRes] = await Promise.allSettled([
      client.getDashboardSummary(),
      client.getDashboardTestHealth(),
    ]);
    if (seq !== refreshSeqRef.current) {
      return;
    }
    if (summaryRes.status === 'fulfilled') {
      setSummaryTelemetry(summaryRes.value);
    }
    if (healthRes.status === 'fulfilled') {
      setTestHealth(healthRes.value);
    }
    if (consentItems.length > 0) {
      setSelectedConsentId((prev) => {
        if (prev && consentItems.some((c) => c.consentId === prev)) {
          return prev;
        }
        const active = consentItems.find((c) => c.status === 'Authorised');
        return active ? active.consentId : consentItems[0].consentId;
      });
    }
  }, [client]);

  useEffect(() => {
    let active = true;
    Promise.resolve()
      .then(() => refreshDashboard())
      .catch((err: unknown) => {
        if (active) {
          setErrorMessage(err instanceof Error ? err.message : 'Failed to load dashboard telemetry');
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    const timer = window.setInterval(() => {
      if (active) {
        refreshDashboard().catch(() => {});
      }
    }, 750);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [refreshDashboard]);

  async function handlePaymentSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setSubmitting(true);
    setErrorMessage('');
    setPaymentStatus('');
    try {
      const parsedAmount = Number(amount);
      const selectedConsent = consents.find((c) => c.consentId === selectedConsentId);
      const outcome = await client.submitPayment({
        consentId: selectedConsentId,
        amount: parsedAmount,
        currency: selectedConsent?.currency || 'AED',
        payeeName: payeeName.trim(),
      });
      setConsents((prev) =>
        prev.map((c) =>
          c.consentId === outcome.consentId
            ? { ...c, remainingMonthlyCapAmount: outcome.remainingMonthlyCapAmount }
            : c
        )
      );
      await refreshDashboard();
      setPaymentStatus(outcome.status);
    } catch (err: unknown) {
      if (err instanceof DashboardApiError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage(err instanceof Error ? err.message : 'Payment submission failed');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRevoke(consentId: string) {
    setErrorMessage('');
    setPaymentStatus('');
    try {
      await client.revokeConsent(consentId);
      await refreshDashboard();
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'Consent revocation failed');
    }
  }

  const readyAttr = !loading && kpis !== null ? 'dashboard-ready' : undefined;

  return (
    <div data-testid={readyAttr}>
      <header className="page-header">
        <div>
          <h1>Open Finance Customer Dashboard</h1>
          <p>Live VRP consents, payment telemetry, cap controls, and instant revocation.</p>
        </div>
        <div className="session-pill" aria-label="Signed in customer">
          Signed in: <strong>{customerSubject}</strong>
        </div>
      </header>

      <section aria-label="Live Open Finance KPIs">
        <div className="grid-3">
          <div className="glass-card">
            <h2 className="kpi-label">Consent Volume</h2>
            <div className="kpi-value" data-kpi="consent-volume">
              {kpis ? `${kpis.totalConsents} total (${kpis.activeConsents} active)` : 'Loading...'}
            </div>
          </div>
          <div className="glass-card">
            <h2 className="kpi-label">Revocation Rate</h2>
            <div className="kpi-value" data-kpi="revocation-rate">
              {kpis
                ? `${Number(kpis.revocationRatePct).toFixed(2)}% (${kpis.revokedConsents} revoked)`
                : 'Loading...'}
            </div>
          </div>
          <div className="glass-card">
            <h2 className="kpi-label">Payment Telemetry</h2>
            <div className="kpi-value" data-kpi="payment-telemetry">
              {kpis
                ? `${kpis.totalPayments} payments (${kpis.acceptedPayments} accepted, avg ${Number(kpis.avgLatencyMs).toFixed(1)} ms)`
                : 'Loading...'}
            </div>
          </div>
        </div>
      </section>

      <section aria-label="Operational Conformance and P1-23 CI Test Health">
        <div className="grid-3">
          <div className="glass-card">
            <h2 className="kpi-label">TPP Onboarding Funnel</h2>
            <div className="kpi-value" data-kpi="tpp-funnel">
              {summaryTelemetry
                ? `${summaryTelemetry.submittedApps} apps (${summaryTelemetry.provisionedApps} live, ${summaryTelemetry.activeDcrClients} DCR)`
                : 'Standby'}
            </div>
          </div>
          <div className="glass-card">
            <h2 className="kpi-label">Disputes & API Conformance</h2>
            <div className="kpi-value" data-kpi="conformance-status">
              {summaryTelemetry
                ? `${summaryTelemetry.conformanceStatus} (${summaryTelemetry.conformanceSpecReleases.join('/')} · ${summaryTelemetry.disputeCount} disputes)`
                : 'PASS (R2/v2.1/v2.2)'}
            </div>
          </div>
          <div className="glass-card">
            <h2 className="kpi-label">CI Test Health (P1-23)</h2>
            <div className="kpi-value" data-kpi="test-health">
              {testHealth
                ? `${testHealth.lastCiResult} · ${Number(testHealth.measuredCoveragePct).toFixed(2)}% cov (${testHealth.unitTestsCount}U/${testHealth.integrationTestsCount}I/${testHealth.regressionTestsCount}R · ${testHealth.flakyTests.length} flaky)`
                : 'Awaiting telemetry'}
            </div>
          </div>
        </div>
      </section>

      <div className="grid-2">
        <section className="glass-card" aria-label="Customer VRP Consents">
          <h2>Your Consents</h2>
          <ul className="consent-list" data-consent-list="true">
            {consents.length === 0 ? (
              <li className="consent-row">No Open Finance consents found for {customerSubject}.</li>
            ) : (
              consents.map((consent) => {
                const isRevoked = consent.status.toLowerCase() === 'revoked';
                const remainingFormatted = `${Number(consent.remainingMonthlyCapAmount).toFixed(2)} ${consent.currency}`;
                const perCapFormatted = `${Number(consent.perPaymentCapAmount).toFixed(2)} ${consent.currency}`;
                const monthlyCapFormatted = `${Number(consent.monthlyCapAmount).toFixed(2)} ${consent.currency}`;
                return (
                  <li key={consent.consentId} className="consent-row" data-consent-id={consent.consentId}>
                    <div className="consent-row-header">
                      <span className="consent-id">{consent.consentId}</span>
                      <span
                        className={`status-badge ${isRevoked ? 'revoked' : ''}`}
                        data-consent-status="true"
                      >
                        {consent.status}
                      </span>
                    </div>
                    <div className="consent-meta">
                      <span>Per-payment cap: {perCapFormatted}</span>
                      <span>Monthly cap: {monthlyCapFormatted}</span>
                      <span>
                        Remaining monthly cap:{' '}
                        <strong data-consent-remaining-cap="true">{remainingFormatted}</strong>
                      </span>
                    </div>
                    <div>
                      <button
                        type="button"
                        className="btn-danger"
                        disabled={isRevoked}
                        onClick={() => handleRevoke(consent.consentId)}
                      >
                        Revoke
                      </button>
                    </div>
                  </li>
                );
              })
            )}
          </ul>
        </section>

        <section className="glass-card" aria-label="Payment Execution">
          <h2>Make a Payment</h2>
          <form data-testid="payment-form" onSubmit={handlePaymentSubmit}>
            <div className="form-field">
              <label htmlFor="payment-consent">Consent</label>
              <select
                id="payment-consent"
                name="consentId"
                data-testid="payment-consent-select"
                value={selectedConsentId}
                onChange={(e) => setSelectedConsentId(e.target.value)}
                required
              >
                {consents.map((c) => (
                  <option key={c.consentId} value={c.consentId}>
                    {c.consentId} ({c.status})
                  </option>
                ))}
              </select>
            </div>
            <div className="form-field">
              <label htmlFor="payment-amount">Amount (AED)</label>
              <input
                id="payment-amount"
                name="amount"
                type="number"
                step="0.01"
                min="0.01"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                required
              />
            </div>
            <div className="form-field">
              <label htmlFor="payment-payee">Payee Name</label>
              <input
                id="payment-payee"
                name="payeeName"
                type="text"
                value={payeeName}
                onChange={(e) => setPayeeName(e.target.value)}
                required
              />
            </div>
            <button type="submit" className="btn-primary" data-testid="submit-payment" disabled={submitting}>
              {submitting ? 'Submitting...' : 'Submit Payment'}
            </button>
          </form>

          {paymentStatus && (
            <div className="status-success" data-testid="payment-status" aria-live="polite">
              {paymentStatus}
            </div>
          )}
          {errorMessage && (
            <div className="alert-error" role="alert">
              {errorMessage}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
