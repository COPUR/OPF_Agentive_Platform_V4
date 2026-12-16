import assert from 'node:assert/strict';
import test from 'node:test';
import { executeOfJ1Onboarding } from '../api/tppOnboardingWorkflow.ts';

test('executeOfJ1Onboarding fails closed when API base URL, token, or submission fields are missing', async () => {
  await assert.rejects(
    () => executeOfJ1Onboarding('', 'tok-123', { tppName: 'AlTareq', licenseReference: 'LIC-1' }),
    /API base URL and authenticated OIDC access token are required/
  );
  await assert.rejects(
    () => executeOfJ1Onboarding('https://api.example.test', '  ', { tppName: 'AlTareq', licenseReference: 'LIC-1' }),
    /API base URL and authenticated OIDC access token are required/
  );
  await assert.rejects(
    () => executeOfJ1Onboarding('https://api.example.test', 'tok-123', { tppName: ' ', licenseReference: 'LIC-1' }),
    /TPP name and CBUAE license reference are required/
  );
});

test('executeOfJ1Onboarding provisions real OAuth client and fails if clientId is omitted', async () => {
  const originalFetch = globalThis.fetch;
  let capturedAuth = '';
  let capturedInteraction = '';
  globalThis.fetch = async (url, init) => {
    const headers = Object.fromEntries(init.headers.entries());
    capturedAuth = headers.authorization;
    capturedInteraction = headers['x-fapi-interaction-id'];
    if (url.endsWith('/internal/keycloak/provision')) {
      const body = JSON.parse(String(init.body));
      if (body.tppName === 'Incomplete TPP') {
        return new Response(JSON.stringify({ applicationId: 'app-2', clientId: null, admissionStatus: 'REQUIRES_REVIEW' }), { status: 202 });
      }
      return new Response(JSON.stringify({ applicationId: 'app-1', clientId: 'altareq-tpp-99', admissionStatus: 'PROVISIONED' }), { status: 201 });
    }
    return new Response('{}', { status: 404 });
  };

  try {
    const res = await executeOfJ1Onboarding('https://api.example.test', 'oidc-tok-99', {
      tppName: 'AlTareq Agent TPP',
      licenseReference: 'LIC-2026-01',
    });
    assert.equal(res.clientId, 'altareq-tpp-99');
    assert.equal(res.admissionStatus, 'PROVISIONED');
    assert.equal(capturedAuth, 'Bearer oidc-tok-99');
    assert.ok(capturedInteraction.startsWith('dash-'));

    await assert.rejects(
      () => executeOfJ1Onboarding('https://api.example.test', 'oidc-tok-99', {
        tppName: 'Incomplete TPP',
        licenseReference: 'LIC-2026-02',
      }),
      /Provisioning incomplete \(REQUIRES_REVIEW\)/
    );
  } finally {
    globalThis.fetch = originalFetch;
  }
});
