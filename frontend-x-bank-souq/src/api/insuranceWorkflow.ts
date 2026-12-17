import {
  DashboardClient,
  type InsuranceQuoteRequestResponse,
  type InsuranceSector,
} from './dashboardClient.ts';

export interface InsuranceQuoteInput {
  consentId: string;
  sector: InsuranceSector;
  coverageDetails: string;
  sumInsured: number;
  currency: string;
  lfiIds: string[];
  idempotencyKey?: string;
}

function requireAuthContext(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-J4 insurance operations.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-J4 insurance calls.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOfJ4RequestQuotes(
  apiBaseUrl: string,
  accessToken: string,
  input: InsuranceQuoteInput
): Promise<InsuranceQuoteRequestResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!input.consentId.trim() || !input.coverageDetails.trim() || input.lfiIds.length === 0) {
    throw new Error('Consent ID, coverage details, and at least one LFI insurer are required.');
  }
  if (!Number.isFinite(input.sumInsured) || input.sumInsured <= 0) {
    throw new Error('Sum insured must be a positive number.');
  }
  return client.requestInsuranceQuotes(
    input.consentId.trim(),
    {
      sector: input.sector,
      coverageDetails: input.coverageDetails.trim(),
      sumInsured: input.sumInsured,
      currency: (input.currency || 'AED').trim().toUpperCase(),
      lfiIds: input.lfiIds.map((id) => id.trim().toUpperCase()),
    },
    input.idempotencyKey
  );
}

export async function executeOfJ4InsuranceAction(
  apiBaseUrl: string,
  accessToken: string,
  action: 'accept' | 'refresh' | 'issue-webhook',
  consentId: string,
  quoteRequestId: string,
  detail: string,
  eventId = 'evt-iss-ui-1'
): Promise<InsuranceQuoteRequestResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!quoteRequestId.trim()) {
    throw new Error('quoteRequestId is required for OF-J4 insurance actions.');
  }
  if (action === 'accept') {
    if (!detail.trim()) {
      throw new Error('quoteId is required for human quote acceptance.');
    }
    return client.acceptInsuranceQuote(quoteRequestId.trim(), detail.trim());
  }
  if (action === 'issue-webhook') {
    if (!detail.trim()) {
      throw new Error('issuedPolicyNumber is required for issuance webhook tracking.');
    }
    return client.recordInsuranceIssuanceWebhook(eventId, quoteRequestId.trim(), detail.trim());
  }
  if (!consentId.trim()) {
    throw new Error('consentId is required to query insurance issuance status.');
  }
  return client.getInsuranceQuoteRequest(consentId.trim(), quoteRequestId.trim());
}
