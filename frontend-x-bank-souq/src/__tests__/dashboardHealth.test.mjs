import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import { DashboardClient } from '../api/dashboardClient.ts';
import { executeOfDashLoadSummaryAndHealth } from '../api/dashboardHealthWorkflow.ts';

test('OF-DASH-UI workflow fails closed when API base URL or OIDC token are missing', async () => {
  await assert.rejects(
    () => executeOfDashLoadSummaryAndHealth('', 'tok'),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () => executeOfDashLoadSummaryAndHealth('https://api.example', '  '),
    /OIDC access token is required/
  );
});

test('DashboardClient and OF-DASH-UI fetch OpenAPI KPI summary and P1-23 CI test health', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method });
    const target = String(url);
    if (target.endsWith('/portal/sandbox/dashboard/summary') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          totalConsents: 12,
          activeConsents: 10,
          revokedConsents: 2,
          revocationRatePct: 16.67,
          submittedApps: 5,
          provisionedApps: 4,
          rejectedApps: 0,
          activeDcrClients: 3,
          totalPayments: 40,
          acceptedPayments: 39,
          disputeCount: 1,
          avgLatencyMs: 28.4,
          p95LatencyMs: 64.2,
          conformanceStatus: 'PASS',
          conformanceSpecReleases: ['R2', 'v2.1', 'v2.2'],
          conformanceJourneys: ['OF-J1', 'OF-J2', 'OF-J3', 'OF-J4', 'OF-J5'],
          generatedAt: '2026-12-17T13:45:00Z',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/portal/sandbox/test-health') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          lastCiResult: 'PASS',
          measuredCoveragePct: 90.86,
          unitTestsCount: 140,
          integrationTestsCount: 33,
          regressionTestsCount: 62,
          flakyTests: [],
          manifest: 'regression/MVP-3.manifest',
          recordedAt: '2026-12-17T13:45:00Z',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response(JSON.stringify({ code: 'not_found', message: 'unexpected path' }), {
      status: 404,
      headers: { 'Content-Type': 'application/json' },
    });
  };

  try {
    const bundle = await executeOfDashLoadSummaryAndHealth('https://api.example', 'tok-dash');
    assert.equal(bundle.summary.conformanceStatus, 'PASS');
    assert.equal(bundle.summary.activeDcrClients, 3);
    assert.equal(bundle.testHealth.lastCiResult, 'PASS');
    assert.equal(bundle.testHealth.measuredCoveragePct, 90.86);
    assert.equal(bundle.testHealth.regressionTestsCount, 62);
    assert.equal(calls.length, 2);

    const directClient = new DashboardClient('https://api.example', 'tok-dash');
    const summaryOnly = await directClient.getDashboardSummary();
    assert.equal(summaryOnly.disputeCount, 1);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('OPF-36 Dashboard UI preserves WCAG 2.2 AA labels and mobile/light-mode responsive rules', () => {
  const dashPath = path.resolve(import.meta.dirname, '../components/Dashboard.tsx');
  const cssPath = path.resolve(import.meta.dirname, '../index.css');
  const dashSource = fs.readFileSync(dashPath, 'utf8');
  const cssSource = fs.readFileSync(cssPath, 'utf8');

  assert.match(dashSource, /data-kpi="tpp-funnel"/);
  assert.match(dashSource, /data-kpi="conformance-status"/);
  assert.match(dashSource, /data-kpi="test-health"/);
  assert.match(dashSource, /aria-label="Operational Conformance and P1-23 CI Test Health"/);
  assert.match(cssSource, /@media \(max-width: 900px\)/);
  assert.match(cssSource, /@media \(max-width: 480px\)/);
  assert.match(cssSource, /@media \(prefers-color-scheme: light\)/);
  assert.match(cssSource, /min-height:\s*44px/);
});
