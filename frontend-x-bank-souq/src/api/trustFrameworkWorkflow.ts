import {
  DashboardClient,
  type DcrAuthorizeCheckResponse,
  type DcrClientResponse,
  type DcrRegisterPayload,
} from './dashboardClient.ts';

function requireDeveloperAuth(apiBaseUrl: string, accessToken: string): DashboardClient {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before calling Trust Framework DCR endpoints.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for Trust Framework DCR operations.');
  }
  return new DashboardClient(apiBaseUrl, accessToken);
}

export async function executeOf04RegisterDcrClient(
  apiBaseUrl: string,
  accessToken: string,
  payload: DcrRegisterPayload,
  idempotencyKey?: string
): Promise<DcrClientResponse> {
  const client = requireDeveloperAuth(apiBaseUrl, accessToken);
  if (
    !payload.softwareStatement.trim() ||
    !payload.clientName.trim() ||
    payload.requestedRoles.length === 0 ||
    payload.redirectUris.length === 0
  ) {
    throw new Error('SSA, clientName, requestedRoles, and redirectUris are required for DCR.');
  }
  if (payload.redirectUris.some((uri) => !uri.trim().toLowerCase().startsWith('https://'))) {
    throw new Error('All DCR redirectUris must use https://.');
  }
  return client.registerDcrClient(
    {
      softwareStatement: payload.softwareStatement.trim(),
      clientName: payload.clientName.trim(),
      requestedRoles: payload.requestedRoles.map((r) => r.trim().toUpperCase()),
      requestedScopes: payload.requestedScopes.map((s) => s.trim()),
      redirectUris: payload.redirectUris.map((u) => u.trim()),
    },
    idempotencyKey
  );
}

export async function executeOf04CheckRoleScope(
  apiBaseUrl: string,
  accessToken: string,
  clientId: string,
  requiredRole: string,
  requiredScope: string
): Promise<DcrAuthorizeCheckResponse> {
  const client = requireDeveloperAuth(apiBaseUrl, accessToken);
  if (!clientId.trim() || !requiredRole.trim() || !requiredScope.trim()) {
    throw new Error('clientId, requiredRole, and requiredScope are required.');
  }
  return client.checkDcrRoleAccess(clientId.trim(), requiredRole.trim().toUpperCase(), requiredScope.trim());
}
