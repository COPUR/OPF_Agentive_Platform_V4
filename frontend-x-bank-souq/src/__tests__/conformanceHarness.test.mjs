import test from 'node:test';
import assert from 'node:assert/strict';

import {
  executeOf24ConformanceRun,
  executeOf24ListRuns,
} from '../api/conformanceWorkflow.ts';

test('OF-24 conformance workflow fails closed when auth context, release, or org ID are invalid', async () => {
  await assert.rejects(
    () =>
      executeOf24ConformanceRun('', 'tok', {
        specRelease: 'v2.2',
        mode: 'CONTRACT_AND_BUDDY',
        tppOrganisationId: 'dir-bdsp-01',
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOf24ConformanceRun('https://api.example', '', {
        specRelease: 'v2.2',
        mode: 'CONTRACT_AND_BUDDY',
        tppOrganisationId: 'dir-bdsp-01',
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOf24ConformanceRun('https://api.example', 'tok', {
        specRelease: 'v9.9',
        mode: 'CONTRACT_AND_BUDDY',
        tppOrganisationId: 'dir-bdsp-01',
      }),
    /Supported specRelease \(R2, v2\.1, v2\.2\)/
  );
});

test('OF-24 workflows run R2/v2.1/v2.2 conformance and list bounded run history', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/portal/sandbox/conformance/run') && init.method === 'POST') {
      return new Response(
        JSON.stringify({
          runId: 'conf-1',
          specRelease: 'v2.2',
          mode: 'CONTRACT_AND_BUDDY',
          tppOrganisationId: 'dir-bdsp-01',
          status: 'PASSED',
          contractPathsVerified: 45,
          verifiedJourneys: ['OF-J1', 'OF-J2', 'OF-J3', 'OF-J4', 'OF-J5', 'OF-21', 'OF-04', 'OF-DASH-UI'],
          securityProfiles: ['FAPI-2.0-Security-Profile'],
          executedAt: '2026-12-17T15:10:00Z',
        }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/portal/sandbox/conformance/runs') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          items: [{ runId: 'conf-1', specRelease: 'v2.2', status: 'PASSED' }],
          count: 1,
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
    const run = await executeOf24ConformanceRun(
      'https://api.example',
      'tok-conf',
      {
        specRelease: 'v2.2',
        mode: '',
        tppOrganisationId: 'dir-bdsp-01',
      },
      'idem-conf-v22'
    );
    assert.equal(run.status, 'PASSED');
    assert.equal(run.contractPathsVerified, 45);
    assert.equal(JSON.parse(String(calls[0].body)).mode, 'CONTRACT_AND_BUDDY');
    assert.equal(new Headers(calls[0].headers).get('Idempotency-Key'), 'idem-conf-v22');

    const history = await executeOf24ListRuns('https://api.example', 'tok-conf');
    assert.equal(history.count, 1);
    assert.equal(history.items[0].runId, 'conf-1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
