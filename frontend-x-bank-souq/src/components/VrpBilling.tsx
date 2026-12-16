import { useState } from 'react';
import {
  DashboardApiError,
  type VrpBillPaymentResponse,
} from '../api/dashboardClient';
import {
  executeOfJ2VrpAction,
  executeOfJ2VrpBillPayment,
} from '../api/vrpBillingWorkflow';

export interface VrpBillingProps {
  apiBaseUrl: string;
  accessToken: string;
}

export function VrpBilling({ apiBaseUrl, accessToken }: VrpBillingProps) {
  const [consentId, setConsentId] = useState('');
  const [creditorId, setCreditorId] = useState('DEWA');
  const [billReference, setBillReference] = useState('');
  const [amount, setAmount] = useState('250.00');
  const [disputeReason, setDisputeReason] = useState('');
  const [lastPayment, setLastPayment] = useState<VrpBillPaymentResponse | null>(null);
  const [errorMessage, setErrorMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setSubmitting(true);
    setErrorMessage('');
    try {
      const outcome = await executeOfJ2VrpBillPayment(apiBaseUrl, accessToken, {
        consentId,
        creditorId,
        billReference,
        amount: Number(amount),
        currency: 'AED',
      });
      setLastPayment(outcome);
    } catch (err: unknown) {
      if (err instanceof DashboardApiError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage(err instanceof Error ? err.message : 'VRP bill submission failed');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleLifecycleAction(action: 'refund' | 'dispute') {
    if (!lastPayment) return;
    setSubmitting(true);
    setErrorMessage('');
    try {
      const updated = await executeOfJ2VrpAction(
        apiBaseUrl,
        accessToken,
        action,
        consentId,
        lastPayment.paymentId,
        disputeReason || 'Duplicate utility debit'
      );
      setLastPayment(updated);
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'VRP lifecycle action failed');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="dashboard">
      <div className="panel">
        <div className="panel-title">OF-J2 VRP Bills &amp; Subscriptions</div>
        <p style={{ fontSize: '0.875rem', color: 'var(--text-secondary)', marginBottom: '1.5rem' }}>
          Execute recurring utility and subscription payments within server-enforced VRP caps and creditor HITL rules.
        </p>

        {errorMessage && (
          <div role="alert" style={{ color: 'var(--danger)', marginBottom: '1rem' }}>
            {errorMessage}
          </div>
        )}

        <form onSubmit={handleSubmit} style={{ maxWidth: '500px' }}>
          <div className="form-group">
            <label htmlFor="vrpConsentId">Authorised VRP Consent ID</label>
            <input
              id="vrpConsentId"
              type="text"
              placeholder="c-..."
              value={consentId}
              onChange={(e) => setConsentId(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="vrpCreditorId">Biller / Creditor ID</label>
            <input
              id="vrpCreditorId"
              type="text"
              value={creditorId}
              onChange={(e) => setCreditorId(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="vrpBillReference">Bill Reference</label>
            <input
              id="vrpBillReference"
              type="text"
              placeholder="BILL-2026-12"
              value={billReference}
              onChange={(e) => setBillReference(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="vrpAmount">Amount (AED)</label>
            <input
              id="vrpAmount"
              type="number"
              step="0.01"
              min="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </div>
          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Submitting...' : 'Pay VRP Bill'}
          </button>
        </form>

        {lastPayment && (
          <div className="mt-4" style={{ background: 'rgba(16, 185, 129, 0.1)', padding: '1rem', borderRadius: '0.5rem' }}>
            <div style={{ color: 'var(--success)', fontWeight: 600 }}>Status: {lastPayment.status}</div>
            <div style={{ fontSize: '0.875rem', marginTop: '0.5rem' }}>
              Payment ID: <span className="font-mono">{lastPayment.paymentId}</span>
            </div>
            {lastPayment.status === 'SETTLED' && (
              <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.75rem', alignItems: 'center' }}>
                <input
                  type="text"
                  aria-label="Dispute Reason"
                  placeholder="Dispute reason"
                  value={disputeReason}
                  onChange={(e) => setDisputeReason(e.target.value)}
                />
                <button type="button" onClick={() => handleLifecycleAction('refund')} disabled={submitting}>
                  Refund
                </button>
                <button type="button" onClick={() => handleLifecycleAction('dispute')} disabled={submitting}>
                  Dispute
                </button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
