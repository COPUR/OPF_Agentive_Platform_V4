import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import { executeOfJ5FxFlow, executeOfJ5HitlApprove } from '../api/fxWorkflow.ts';

test('OF-J5 FX workflow fails closed when auth context or inputs are missing', async () => {
  await assert.rejects(
    () =>
      executeOfJ5FxFlow('', 'tok', {
        consentId: 'c-fx',
        corridor: 'AED_TO_USD',
        sourceCurrency: 'AED',
        targetCurrency: 'USD',
        sourceAmount: 1000,
        beneficiaryName: 'Tariq',
        beneficiaryAccount: 'US64SVBKUS6S3300958879',
        kycTier: 'ENHANCED',
        purposeCode: 'FAMILY',
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOfJ5FxFlow('https://api.example', '', {
        consentId: 'c-fx',
        corridor: 'AED_TO_USD',
        sourceCurrency: 'AED',
        targetCurrency: 'USD',
        sourceAmount: 1000,
        beneficiaryName: 'Tariq',
        beneficiaryAccount: 'US64SVBKUS6S3300958879',
        kycTier: 'ENHANCED',
        purposeCode: 'FAMILY',
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOfJ5FxFlow('https://api.example', 'tok', {
        consentId: '',
        corridor: 'AED_TO_USD',
        sourceCurrency: 'AED',
        targetCurrency: 'USD',
        sourceAmount: 1000,
        beneficiaryName: 'Tariq',
        beneficiaryAccount: 'US64SVBKUS6S3300958879',
        kycTier: 'ENHANCED',
        purposeCode: 'FAMILY',
      }),
    /Consent ID, FX corridor, beneficiary name, and beneficiary account are required/
  );
  await assert.rejects(
    () =>
      executeOfJ5FxFlow('https://api.example', 'tok', {
        consentId: 'c-fx',
        corridor: 'AED_TO_USD',
        sourceCurrency: 'AED',
        targetCurrency: 'USD',
        sourceAmount: 0,
        beneficiaryName: 'Tariq',
        beneficiaryAccount: 'US64SVBKUS6S3300958879',
        kycTier: 'ENHANCED',
        purposeCode: 'FAMILY',
      }),
    /Source amount must be a positive number/
  );
  await assert.rejects(
    () => executeOfJ5HitlApprove('https://api.example', 'tok', ''),
    /remittanceId is required/
  );
});

test('DashboardClient and OF-J5 FX workflows cover onboarding, quotes, HITL remittance, approval, get, and list', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/open-banking/v3.1/fx/onboarding') && init.method === 'POST') {
      return new Response(JSON.stringify({ onboardingId: 'fxonb-1', status: 'ONBOARDED' }), {
        status: 201,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    if (target.endsWith('/open-banking/v3.1/fx/quotes') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ quoteId: 'fxq-1', nebrasSpecVersion: '2.2', exchangeRate: 0.272294 }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/fx/remittances') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ remittanceId: 'fxrem-1', status: 'AWAITING_HITL', hitlRequired: true }),
        { status: 202, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/hitl-approve') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ remittanceId: 'fxrem-1', status: 'SETTLED', hitlApprovedBy: 'ops-fx-1' }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/fx/remittances/fxrem-1') && init.method === 'GET') {
      return new Response(JSON.stringify({ remittanceId: 'fxrem-1', status: 'SETTLED' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    if (target.endsWith('/open-banking/v3.1/fx/remittances') && init.method === 'GET') {
      return new Response(JSON.stringify({ items: [{ remittanceId: 'fxrem-1' }], count: 1 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    return new Response(JSON.stringify({ code: 'NOT_FOUND', message: 'unexpected' }), { status: 404 });
  };

  try {
    const flow = await executeOfJ5FxFlow('https://opf-v4.xbank.test', 'jwt-j5', {
      consentId: 'c-j5',
      corridor: 'aed_to_usd',
      sourceCurrency: '',
      targetCurrency: '',
      sourceAmount: 120000,
      beneficiaryName: 'Tariq Al Mansoor',
      beneficiaryAccount: 'US64SVBKUS6S3300958879',
      kycTier: '',
      purposeCode: '',
      quoteIdempotencyKey: 'idem-fq-1',
      remitIdempotencyKey: 'idem-fr-1',
    });
    assert.equal(flow.quote.nebrasSpecVersion, '2.2');
    assert.equal(flow.remittance.status, 'AWAITING_HITL');

    const approved = await executeOfJ5HitlApprove('https://opf-v4.xbank.test', 'jwt-j5', 'fxrem-1');
    assert.equal(approved.status, 'SETTLED');
    assert.equal(approved.hitlApprovedBy, 'ops-fx-1');

    const client = new DashboardClient('https://opf-v4.xbank.test', 'jwt-j5');
    const fetched = await client.getFxRemittance('c-j5', 'fxrem-1');
    assert.equal(fetched.status, 'SETTLED');
    const list = await client.listFxRemittances('c-j5');
    assert.equal(list.count, 1);

    const remCall = calls.find((c) => c.url.endsWith('/open-banking/v3.1/fx/remittances') && c.method === 'POST');
    assert.equal(remCall.headers.get('X-Consent-ID'), 'c-j5');
    assert.equal(remCall.headers.get('Idempotency-Key'), 'idem-fr-1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
