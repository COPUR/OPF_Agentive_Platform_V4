import { DashboardClient, type OfJ1ProvisionResponse } from './dashboardClient.ts';

export interface TppOnboardingSubmission {
  tppName: string;
  licenseReference: string;
  reviewer?: string;
}

export async function executeOfJ1Onboarding(
  apiBaseUrl: string,
  accessToken: string,
  submission: TppOnboardingSubmission
): Promise<OfJ1ProvisionResponse> {
  if (!apiBaseUrl || !apiBaseUrl.trim() || !accessToken || !accessToken.trim()) {
    throw new Error('API base URL and authenticated OIDC access token are required for TPP onboarding');
  }
  if (!submission.tppName.trim() || !submission.licenseReference.trim()) {
    throw new Error('TPP name and CBUAE license reference are required');
  }

  const client = new DashboardClient(apiBaseUrl, accessToken);
  const result = await client.provisionTpp({
    tppName: submission.tppName.trim(),
    requestedScopes: 'accounts balances transactions',
    riskScore: 0.12,
    reviewer: submission.reviewer?.trim() || 'compliance-officer',
    reviewerDecision: 'APPROVED',
    evidence: [{ evidenceType: 'CBUAE_LICENSE', reference: submission.licenseReference.trim() }],
  });

  if (!result.clientId) {
    throw new Error(`Provisioning incomplete (${result.admissionStatus}); OAuth clientId was not issued`);
  }
  return result;
}
