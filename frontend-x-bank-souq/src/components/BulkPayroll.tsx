import { useState } from 'react';
import {
  DashboardApiError,
  type BulkBatchResponse,
  type BulkFileFormat,
} from '../api/dashboardClient';
import {
  executeOfJ3BulkAction,
  prepareOfJ3BulkBatch,
} from '../api/bulkPayrollWorkflow';

export interface BulkPayrollProps {
  apiBaseUrl: string;
  accessToken: string;
}

export function BulkPayroll({ apiBaseUrl, accessToken }: BulkPayrollProps) {
  const [consentId, setConsentId] = useState('');
  const [batchReference, setBatchReference] = useState('PAYROLL-DEC-2026');
  const [fileFormat, setFileFormat] = useState<BulkFileFormat>('PAIN_001');
  const [creditorName, setCreditorName] = useState('Amina Al Mansoori');
  const [creditorIban, setCreditorIban] = useState('AE070331234567890123456');
  const [amount, setAmount] = useState('12000.00');
  const [batch, setBatch] = useState<BulkBatchResponse | null>(null);
  const [errorMessage, setErrorMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function handlePrepare(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setSubmitting(true);
    setErrorMessage('');
    try {
      const prepared = await prepareOfJ3BulkBatch(apiBaseUrl, accessToken, {
        consentId,
        batchReference,
        fileFormat,
        items: [
          {
            itemId: 'EMP-1',
            creditorName,
            creditorIban,
            amount: Number(amount),
            currency: 'AED',
          },
        ],
      });
      setBatch(prepared);
    } catch (err: unknown) {
      if (err instanceof DashboardApiError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage(err instanceof Error ? err.message : 'Bulk batch preparation failed');
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleLifecycle(action: 'cop-check' | 'approve' | 'execute' | 'reconcile') {
    if (!batch) return;
    setSubmitting(true);
    setErrorMessage('');
    try {
      const updated = await executeOfJ3BulkAction(
        apiBaseUrl,
        accessToken,
        action,
        consentId,
        batch.batchId
      );
      setBatch(updated);
    } catch (err: unknown) {
      setErrorMessage(err instanceof Error ? err.message : 'Bulk lifecycle action failed');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="dashboard">
      <div className="panel">
        <div className="panel-title">OF-J3 Corporate Payroll &amp; Supplier Batch</div>
        <p style={{ fontSize: '0.875rem', color: 'var(--text-secondary)', marginBottom: '1.5rem' }}>
          Prepare CSV/JSON/pain.001 batches with server SHA-256 hash audit, Confirmation of Payee,
          dual distinct operator approval, execution, and reconciliation.
        </p>

        {errorMessage && (
          <div role="alert" style={{ color: 'var(--danger)', marginBottom: '1rem' }}>
            {errorMessage}
          </div>
        )}

        <form onSubmit={handlePrepare} style={{ maxWidth: '500px' }}>
          <div className="form-group">
            <label htmlFor="bulkConsentId">Authorised Payments Consent ID</label>
            <input
              id="bulkConsentId"
              type="text"
              placeholder="c-..."
              value={consentId}
              onChange={(e) => setConsentId(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="bulkBatchReference">Batch Reference</label>
            <input
              id="bulkBatchReference"
              type="text"
              value={batchReference}
              onChange={(e) => setBatchReference(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="bulkFileFormat">File Format</label>
            <select
              id="bulkFileFormat"
              value={fileFormat}
              onChange={(e) => setFileFormat(e.target.value as BulkFileFormat)}
            >
              <option value="PAIN_001">ISO 20022 pain.001</option>
              <option value="CSV">CSV</option>
              <option value="JSON">JSON</option>
            </select>
          </div>
          <div className="form-group">
            <label htmlFor="bulkCreditorName">Payee Name</label>
            <input
              id="bulkCreditorName"
              type="text"
              value={creditorName}
              onChange={(e) => setCreditorName(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="bulkCreditorIban">Payee IBAN</label>
            <input
              id="bulkCreditorIban"
              type="text"
              value={creditorIban}
              onChange={(e) => setCreditorIban(e.target.value)}
              required
            />
          </div>
          <div className="form-group">
            <label htmlFor="bulkAmount">Amount (AED)</label>
            <input
              id="bulkAmount"
              type="number"
              step="0.01"
              min="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </div>
          <button type="submit" className="btn-primary" disabled={submitting}>
            {submitting ? 'Submitting...' : 'Prepare & Audit Batch'}
          </button>
        </form>

        {batch && (
          <div className="mt-4" style={{ background: 'rgba(16, 185, 129, 0.1)', padding: '1rem', borderRadius: '0.5rem' }}>
            <div style={{ color: 'var(--success)', fontWeight: 600 }}>Status: {batch.status}</div>
            <div style={{ fontSize: '0.875rem', marginTop: '0.5rem' }}>
              Batch ID: <span className="font-mono">{batch.batchId}</span> | Audited SHA-256:{' '}
              <span className="font-mono">{batch.auditedFileHash.slice(0, 16)}...</span> | Approvals:{' '}
              {batch.approverIds.length}/2
            </div>
            <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.75rem', flexWrap: 'wrap' }}>
              <button type="button" onClick={() => handleLifecycle('cop-check')} disabled={submitting}>
                Run CoP Check
              </button>
              <button type="button" onClick={() => handleLifecycle('approve')} disabled={submitting}>
                Operator Approve
              </button>
              <button type="button" onClick={() => handleLifecycle('execute')} disabled={submitting}>
                Execute Batch
              </button>
              <button type="button" onClick={() => handleLifecycle('reconcile')} disabled={submitting}>
                Refresh Reconciliation
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
