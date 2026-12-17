import {
  DashboardClient,
  type FxQuoteResponse,
  type FxRemittanceResponse,
} from './dashboardClient.ts';

export interface FxRemittanceInput {
  consentId: string;
  corridor: string;
  sourceCurrency: string;
  targetCurrency: string;
  sourceAmount: number;
  beneficiaryName: string;
  beneficiaryAccount: string;
  kycTier: string;
  purposeCode: string;
  quoteIdempotencyKey?: string;
  remitIdempotencyKey?: string;
}

function requireAuthContext(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-J5 FX remittance operations.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-J5 FX calls.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOfJ5FxFlow(
  apiBaseUrl: string,
  accessToken: string,
  input: FxRemittanceInput
): Promise<{ quote: FxQuoteResponse; remittance: FxRemittanceResponse }> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (
    !input.consentId.trim() ||
    !input.corridor.trim() ||
    !input.beneficiaryName.trim() ||
    !input.beneficiaryAccount.trim()
  ) {
    throw new Error('Consent ID, FX corridor, beneficiary name, and beneficiary account are required.');
  }
  if (!Number.isFinite(input.sourceAmount) || input.sourceAmount <= 0) {
    throw new Error('Source amount must be a positive number.');
  }
  const consent = input.consentId.trim();
  const corridor = input.corridor.trim().toUpperCase();
  const onboarded = await client.onboardFxBeneficiary(consent, {
    corridor,
    beneficiaryName: input.beneficiaryName.trim(),
    beneficiaryAccount: input.beneficiaryAccount.trim(),
    kycTier: (input.kycTier || 'ENHANCED').trim().toUpperCase(),
  });
  const quote = await client.requestFxQuote(
    consent,
    {
      corridor,
      sourceCurrency: (input.sourceCurrency || 'AED').trim().toUpperCase(),
      targetCurrency: (input.targetCurrency || 'USD').trim().toUpperCase(),
      sourceAmount: input.sourceAmount,
    },
    input.quoteIdempotencyKey
  );
  const remittance = await client.executeFxRemittance(
    consent,
    {
      onboardingId: onboarded.onboardingId,
      quoteId: quote.quoteId,
      purposeCode: (input.purposeCode || 'FAMILY_MAINTENANCE').trim().toUpperCase(),
    },
    input.remitIdempotencyKey
  );
  return { quote, remittance };
}

export async function executeOfJ5HitlApprove(
  apiBaseUrl: string,
  accessToken: string,
  remittanceId: string
): Promise<FxRemittanceResponse> {
  const client = requireAuthContext(apiBaseUrl, accessToken);
  if (!remittanceId.trim()) {
    throw new Error('remittanceId is required for OF-J5 FX HITL approval.');
  }
  return client.approveFxRemittanceHitl(remittanceId.trim());
}
