import {
  DashboardClient,
  type ConformanceRunListResponse,
  type ConformanceRunPayload,
  type ConformanceRunResponse,
} from './dashboardClient.ts';

function requireConformanceClient(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before running OF-24 conformance checks.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OF-24 conformance runs.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOf24ConformanceRun(
  apiBaseUrl: string,
  accessToken: string,
  payload: ConformanceRunPayload,
  idempotencyKey?: string
): Promise<ConformanceRunResponse> {
  const client = requireConformanceClient(apiBaseUrl, accessToken);
  const allowedReleases = new Set(['R2', 'v2.1', 'v2.2']);
  if (!allowedReleases.has(payload.specRelease.trim()) || !payload.tppOrganisationId.trim()) {
    throw new Error('Supported specRelease (R2, v2.1, v2.2) and tppOrganisationId are required.');
  }
  return client.runConformanceRelease(
    {
      specRelease: payload.specRelease.trim(),
      mode: (payload.mode || 'CONTRACT_AND_BUDDY').trim().toUpperCase(),
      tppOrganisationId: payload.tppOrganisationId.trim(),
    },
    idempotencyKey
  );
}

export async function executeOf24ListRuns(
  apiBaseUrl: string,
  accessToken: string
): Promise<ConformanceRunListResponse> {
  return requireConformanceClient(apiBaseUrl, accessToken).listConformanceRuns();
}
