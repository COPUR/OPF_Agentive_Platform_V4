import { useState } from 'react';
import {
  DashboardApiError,
  type InsuranceQuoteRequestResponse,
  type InsuranceSector,
} from '../api/dashboardClient';
import {
  executeOfJ4InsuranceAction,
  executeOfJ4RequestQuotes,
} from '../api/insuranceWorkflow';

export interface InsuranceHubProps {
  apiBaseUrl: string;
  accessToken: string;
}

export function InsuranceHub({ apiBaseUrl, accessToken }: InsuranceHubProps) {
  const [consentId, setConsentId] = useState('');
  const [sector, setSector] = useState<InsuranceSector>('MOTOR');
  const [coverageDetails, setCoverageDetails] = useState('Comprehensive UAE GCC 2026 Sedan');
  const [sumInsured, setSumInsured] = useState('120000.00');
  const [lfiList, setLfiList] = useState('LFI-SUKOON,LFI-ADNIC');
  const [quoteRequest, setQuoteRequest] = useState<InsuranceQuoteRequestResponse | null>(null);
  const [errorMessage, setErrorMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function handleRequestQuotes(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setSubmitting(true);
    setErrorMessage('');
    try {
      const lfiIds = lfiList
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean);
      const res = await executeOfJ4RequestQuotes(apiBaseUrl, accessToken, {
        consentId,
        sector,
        coverageDetails,
        sumInsured: Number(sumInsured),
        currency: 'AED',
        lfiIds,
      });
      setQuoteRequest(res);
    } catch (err: unknown) {
      if (err instanceof DashboardApiError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage(err instanceof Error ? err.message : 'Insurance quote request failed');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleAcceptBestQuote() {
    if (!quoteRequest) return;
    setSubmitting(true);
    setErrorMessage('');
    try {
      const updated = await executeOfJ4InsuranceAction(
        apiBaseUrl,
        accessToken,
        'accept',
        consentId,
        quoteRequest.quoteRequestId,
        quoteRequest.bestQuoteId
      );
      setQuoteRequest(updated);
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'Quote acceptance failed');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRefreshStatus() {
    if (!quoteRequest) return;
    setSubmitting(true);
    setErrorMessage('');
    try {
      const updated = await executeOfJ4InsuranceAction(
        apiBaseUrl,
        accessToken,
        'refresh',
        consentId,
        quoteRequest.quoteRequestId,
        ''
      );
      setQuoteRequest(updated);
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'Status refresh failed');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="dashboard">
      <div className="panel">
        <div className="panel-title">OF-J4 Insurance Comparison &amp; Issuance</div>
        <p style={{ fontSize: '0.875rem', color: 'var(--text-secondary)', marginBottom: '1.5rem' }}>
          Compare consented LFI insurance quotes (AES-256-GCM JWE premium protection), enforce human-only
          quote acceptance, and track signed issuance webhooks.
        </p>

        {errorMessage && (
          <div role="alert" style={{ color: 'var(--danger)', marginBottom: '1rem' }}>
            {errorMessage}
          </div>
        )}

        <form onSubmit={handleRequestQuotes} style={{ maxWidth: '500px' }}>
          <div className="form-group">
            <label htmlFor="insConsentId">Authorised Insurance Consent ID</label>
            <input
              id="insConsentId"
              type="text"
              placeholder="c-..."
              value={consentId}
              onChange={(e) => setConsentId(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="insSector">Insurance Sector</label>
            <select
              id="insSector"
              value={sector}
              onChange={(e) => setSector(e.target.value as InsuranceSector)}
            >
              <option value="MOTOR">Motor</option>
              <option value="HEALTH">Health</option>
              <option value="TRAVEL">Travel</option>
              <option value="LIFE">Life</option>
              <option value="PROPERTY">Property</option>
              <option value="MARINE">Marine</option>
              <option value="SME">SME</option>
            </select>
          </div>
          <div className="form-group">
            <label htmlFor="insCoverage">Coverage Summary</label>
            <input
              id="insCoverage"
              type="text"
              value={coverageDetails}
              onChange={(e) => setCoverageDetails(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="insSumInsured">Sum Insured (AED)</label>
            <input
              id="insSumInsured"
              type="number"
              step="0.01"
              min="1"
              value={sumInsured}
              onChange={(e) => setSumInsured(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="insLfis">LFI Carriers (comma-separated)</label>
            <input
              id="insLfis"
              type="text"
              value={lfiList}
              onChange={(e) => setLfiList(e.target.value)}
              required
            />
          </div>
          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Requesting...' : 'Compare LFI Quotes'}
          </button>
        </form>

        {quoteRequest && (
          <div className="mt-4" style={{ background: 'rgba(16, 185, 129, 0.1)', padding: '1rem', borderRadius: '0.5rem' }}>
            <div style={{ color: 'var(--success)', fontWeight: 600 }}>Status: {quoteRequest.status}</div>
            <div style={{ fontSize: '0.875rem', marginTop: '0.5rem' }}>
              Request ID: <span className="font-mono">{quoteRequest.quoteRequestId}</span> | Best Quote:{' '}
              <span className="font-mono">{quoteRequest.bestQuoteId}</span> | Webhooks:{' '}
              {quoteRequest.webhookEvents.length}
            </div>
            <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.75rem', flexWrap: 'wrap' }}>
              <button type="button" onClick={handleAcceptBestQuote} disabled={submitting || quoteRequest.status !== 'QUOTED'}>
                Human Accept Best Quote
              </button>
              <button type="button" onClick={handleRefreshStatus} disabled={submitting}>
                Refresh Issuance Webhooks
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
