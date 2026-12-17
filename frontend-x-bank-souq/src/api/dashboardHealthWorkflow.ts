import {
  DashboardClient,
  type DashboardSummaryTelemetry,
  type DashboardTestHealthSnapshot,
} from './dashboardClient.ts';

export interface DashboardOperationalHealthBundle {
  summary: DashboardSummaryTelemetry;
  testHealth: DashboardTestHealthSnapshot;
}

export async function executeOfDashLoadSummaryAndHealth(
  apiBaseUrl: string,
  accessToken: string
): Promise<DashboardOperationalHealthBundle> {
  if (!apiBaseUrl || !apiBaseUrl.trim()) {
    throw new Error('VITE_API_BASE_URL is required before loading OPF-36 dashboard telemetry.');
  }
  if (!accessToken || !accessToken.trim()) {
    throw new Error('OIDC access token is required for authenticated OPF-36 telemetry calls.');
  }
  const client = new DashboardClient(apiBaseUrl, accessToken);
  const [summary, testHealth] = await Promise.all([
    client.getDashboardSummary(),
    client.getDashboardTestHealth(),
  ]);
  return { summary, testHealth };
}
