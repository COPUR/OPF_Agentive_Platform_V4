import { DashboardClient, type VrpBillPaymentResponse } from './dashboardClient.ts';

export interface VrpBillSubmissionInput {
  consentId: string;
  creditorId: string;
  billReference: string;
  amount: number;
  currency: string;
  idempotencyKey?: string;
}

function requireAuthContext(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-J2 VRP operations.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-J2 VRP calls.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOfJ2VrpBillPayment(
  apiBaseUrl: string,
  accessToken: string,
  input: VrpBillSubmissionInput
): Promise<VrpBillPaymentResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!input.consentId.trim() || !input.creditorId.trim() || !input.billReference.trim()) {
    throw new Error('Consent ID, creditor ID, and bill reference are required.');
  }
  if (!Number.isFinite(input.amount) || input.amount <= 0) {
    throw new Error('Payment amount must be a positive number.');
  }
  return client.submitVrpPayment(
    input.consentId.trim(),
    {
      creditorId: input.creditorId.trim(),
      billReference: input.billReference.trim(),
      amount: input.amount,
      currency: (input.currency || 'AED').trim().toUpperCase(),
    },
    input.idempotencyKey
  );
}

export async function executeOfJ2VrpAction(
  apiBaseUrl: string,
  accessToken: string,
  action: 'hitl-approve' | 'refund' | 'dispute',
  consentId: string,
  paymentId: string,
  detail: string
): Promise<VrpBillPaymentResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!paymentId.trim()) {
    throw new Error('paymentId is required for VRP lifecycle actions.');
  }
  if (action === 'hitl-approve') {
    if (!detail.trim()) {
      throw new Error('operatorId is required to approve HITL payments.');
    }
    return client.approveVrpHitl(paymentId.trim(), detail.trim());
  }
  if (!consentId.trim()) {
    throw new Error('consentId is required for VRP refund/dispute actions.');
  }
  if (action === 'refund') {
    return client.refundVrpPayment(consentId.trim(), paymentId.trim());
  }
  if (!detail.trim()) {
    throw new Error('dispute reason is required.');
  }
  return client.disputeVrpPayment(consentId.trim(), paymentId.trim(), detail.trim());
}
