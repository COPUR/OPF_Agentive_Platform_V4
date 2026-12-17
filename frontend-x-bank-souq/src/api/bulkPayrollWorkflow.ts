import {
  DashboardClient,
  type BulkBatchResponse,
  type BulkFileFormat,
  type BulkPaymentItemInput,
} from './dashboardClient.ts';

export interface BulkBatchPreparationInput {
  consentId: string;
  batchReference: string;
  fileFormat: BulkFileFormat;
  declaredFileHash?: string;
  items: BulkPaymentItemInput[];
  idempotencyKey?: string;
}

function requireAuthContext(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-J3 bulk payroll operations.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-J3 bulk payroll calls.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function computeCanonicalBulkHash(
  fileFormat: BulkFileFormat,
  batchReference: string,
  items: BulkPaymentItemInput[]
): Promise<string> {
  if (!batchReference.trim() || items.length === 0) {
    throw new Error('Batch reference and at least one payment item are required.');
  }
  const lines = [`${fileFormat}|${batchReference.trim()}`];
  for (const item of items) {
    const normalizedAmount = String(Number(item.amount));
    lines.push(
      `${item.itemId.trim()}|${item.creditorName.trim()}|${item.creditorIban.replace(/\s+/g, '').toUpperCase()}|${normalizedAmount}|${(item.currency || 'AED').trim().toUpperCase()}`
    );
  }
  const bytes = new TextEncoder().encode(lines.join('\n'));
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

export async function prepareOfJ3BulkBatch(
  apiBaseUrl: string,
  accessToken: string,
  input: BulkBatchPreparationInput
): Promise<BulkBatchResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!input.consentId.trim() || !input.batchReference.trim() || input.items.length === 0) {
    throw new Error('Consent ID, batch reference, and at least one payment item are required.');
  }
  for (const item of input.items) {
    if (!Number.isFinite(item.amount) || item.amount <= 0) {
      throw new Error('Every bulk payment item amount must be positive.');
    }
  }
  const declaredFileHash =
    input.declaredFileHash && input.declaredFileHash.trim()
      ? input.declaredFileHash.trim().toLowerCase()
      : await computeCanonicalBulkHash(input.fileFormat, input.batchReference, input.items);

  return client.prepareBulkBatch(
    input.consentId.trim(),
    {
      batchReference: input.batchReference.trim(),
      fileFormat: input.fileFormat,
      declaredFileHash,
      items: input.items.map((item) => ({
        itemId: item.itemId.trim(),
        creditorName: item.creditorName.trim(),
        creditorIban: item.creditorIban.replace(/\s+/g, '').toUpperCase(),
        amount: item.amount,
        currency: (item.currency || 'AED').trim().toUpperCase(),
      })),
    },
    input.idempotencyKey
  );
}

export async function executeOfJ3BulkAction(
  apiBaseUrl: string,
  accessToken: string,
  action: 'cop-check' | 'approve' | 'execute' | 'reconcile',
  consentId: string,
  batchId: string
): Promise<BulkBatchResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!batchId.trim()) {
    throw new Error('batchId is required for OF-J3 bulk lifecycle actions.');
  }
  if (action === 'approve') {
    return client.approveBulkBatch(batchId.trim());
  }
  if (!consentId.trim()) {
    throw new Error('consentId is required for OF-J3 bulk TPP actions.');
  }
  if (action === 'cop-check') {
    return client.runBulkCopCheck(consentId.trim(), batchId.trim());
  }
  if (action === 'execute') {
    return client.executeBulkBatch(consentId.trim(), batchId.trim());
  }
  return client.getBulkReconciliation(consentId.trim(), batchId.trim());
}
