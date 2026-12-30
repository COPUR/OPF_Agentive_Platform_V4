import { useState } from 'react';
import {
  DashboardApiError,
  type FxQuoteResponse,
  type FxRemittanceResponse,
} from '../api/dashboardClient';
import { executeOfJ5FxFlow, executeOfJ5HitlApprove } from '../api/fxWorkflow';

export interface FxRemittanceHubProps {
  apiBaseUrl: string;
  accessToken: string;
}

export function FxRemittanceHub({ apiBaseUrl, accessToken }: FxRemittanceHubProps) {
  const [consentId, setConsentId] = useState('');
  const [corridor, setCorridor] = useState('AED_TO_USD');
  const [targetCurrency, setTargetCurrency] = useState('USD');
  const [sourceAmount, setSourceAmount] = useState('10000.00');
  const [beneficiaryName, setBeneficiaryName] = useState('Tariq Al Mansoor');
  const [beneficiaryAccount, setBeneficiaryAccount] = useState('US64SVBKUS6S3300958879');
  const [quote, setQuote] = useState<FxQuoteResponse | null>(null);
  const [remittance, setRemittance] = useState<FxRemittanceResponse | null>(null);
  const [errorMessage, setErrorMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function handleExecute(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setSubmitting(true);
    setErrorMessage('');
    try {
      const outcome = await executeOfJ5FxFlow(apiBaseUrl, accessToken, {
        consentId,
        corridor,
        sourceCurrency: 'AED',
        targetCurrency,
        sourceAmount: Number(sourceAmount),
        beneficiaryName,
        beneficiaryAccount,
        kycTier: 'ENHANCED',
        purposeCode: 'FAMILY_MAINTENANCE',
      });
      setQuote(outcome.quote);
      setRemittance(outcome.remittance);
    } catch (err: unknown) {
      if (err instanceof DashboardApiError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage(err instanceof Error ? err.message : 'FX remittance submission failed');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleHitlApprove() {
    if (!remittance) return;
    setSubmitting(true);
    setErrorMessage('');
    try {
      const updated = await executeOfJ5HitlApprove(apiBaseUrl, accessToken, remittance.remittanceId);
      setRemittance(updated);
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'FX HITL approval failed');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="dashboard">
      <div className="panel">
        <div className="panel-title">OF-J5 FX Remittance (Nebras v2.2)</div>
        <p style={{ fontSize: '0.875rem', color: 'var(--text-secondary)', marginBottom: '1.5rem' }}>
          Request guaranteed Nebras v2.2 FX quotes, onboard beneficiaries, execute cross-border
          transfers, and enforce human HITL approval above threshold.
        </p>

        {errorMessage && (
          <div role="alert" style={{ color: 'var(--danger)', marginBottom: '1rem' }}>
            {errorMessage}
          </div>
        )}

        <form onSubmit={handleExecute} style={{ maxWidth: '500px' }}>
          <div className="form-group">
            <label htmlFor="fxConsentId">Authorised FX Consent ID</label>
            <input
              id="fxConsentId"
              type="text"
              placeholder="c-..."
              value={consentId}
              onChange={(e) => setConsentId(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="fxCorridor">Corridor</label>
            <input
              id="fxCorridor"
              type="text"
              value={corridor}
              onChange={(e) => setCorridor(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="fxTargetCurrency">Target Currency</label>
            <select
              id="fxTargetCurrency"
              value={targetCurrency}
              onChange={(e) => setTargetCurrency(e.target.value)}
            >
              <option value="USD">USD</option>
              <option value="GBP">GBP</option>
              <option value="EUR">EUR</option>
            </select>
          </div>
          <div className="form-group">
            <label htmlFor="fxSourceAmount">Source Amount (AED)</label>
            <input
              id="fxSourceAmount"
              type="number"
              step="0.01"
              min="1"
              value={sourceAmount}
              onChange={(e) => setSourceAmount(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="fxBeneficiaryName">Beneficiary Name</label>
            <input
              id="fxBeneficiaryName"
              type="text"
              value={beneficiaryName}
              onChange={(e) => setBeneficiaryName(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="fxBeneficiaryAccount">Beneficiary IBAN / Account</label>
            <input
              id="fxBeneficiaryAccount"
              type="text"
              value={beneficiaryAccount}
              onChange={(e) => setBeneficiaryAccount(e.target.value)}
              required
            />
          </div>
          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Executing...' : 'Quote, Onboard & Execute FX'}
          </button>
        </form>

        {remittance && (
          <div className="mt-4" style={{ background: 'rgba(16, 185, 129, 0.1)', padding: '1rem', borderRadius: '0.5rem' }}>
            <div style={{ color: 'var(--success)', fontWeight: 600 }}>Status: {remittance.status}</div>
            <div style={{ fontSize: '0.875rem', marginTop: '0.5rem' }}>
              Remittance ID: <span className="font-mono">{remittance.remittanceId}</span> | Rate:{' '}
              {quote?.exchangeRate} | Target: {remittance.targetAmount} {remittance.targetCurrency}
            </div>
            {remittance.status === 'AWAITING_HITL' && (
              <div style={{ marginTop: '0.75rem' }}>
                <button type="button" onClick={handleHitlApprove} disabled={submitting}>
                  Human Operator HITL Approve
                </button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
