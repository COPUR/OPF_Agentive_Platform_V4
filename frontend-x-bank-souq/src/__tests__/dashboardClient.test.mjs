import assert from 'node:assert/strict';
import test from 'node:test';
import { DashboardApiError, DashboardClient } from '../api/dashboardClient.ts';
import { parseJwtSubject } from '../auth/pkceAuth.ts';

function fakeJwt(payloadObj) {
  const b64u = (obj) =>
    Buffer.from(JSON.stringify(obj), 'utf8').toString('base64url');
  return `${b64u({ alg: 'RS256', typ: 'JWT' })}.${b64u(payloadObj)}.sig`;
}

test('parseJwtSubject extracts sub without leaking invalid tokens', () => {
  assert.equal(parseJwtSubject(fakeJwt({ sub: 'cust-001' })), 'cust-001');
  assert.equal(parseJwtSubject('not-a-jwt'), '');
});

test('DashboardClient loads KPIs/consents, handles 422 cap_exceeded, and revokes consent', async () => {
  const calls = [];
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    calls.push({ url, method: init.method, headers: Object.fromEntries(init.headers.entries()) });
    if (url.endsWith('/open-finance/v1/dashboard/kpis')) {
      return new Response(JSON.stringify({ totalConsents: 1, activeConsents: 1, revokedConsents: 0, revocationRatePct: 0, totalPayments: 0, acceptedPayments: 0, rejectedPayments: 0, avgLatencyMs: 0, p95LatencyMs: 0, currency: 'AED', generatedAt: '2026-12-07T00:00:00Z' }), { status: 200 });
    }
    if (url.endsWith('/open-finance/v1/dashboard/consents')) {
      return new Response(JSON.stringify({ items: [{ consentId: 'C1', status: 'Authorised', remainingMonthlyCapAmount: 1000 }] }), { status: 200 });
    }
    if (url.endsWith('/open-finance/v1/dashboard/payments')) {
      return new Response(JSON.stringify({ code: 'cap_exceeded', message: 'Limit Exceeded: payment exceeds per-payment cap' }), { status: 422 });
    }
    if (url.endsWith('/open-finance/v1/dashboard/consents/C1/revoke')) {
      return new Response(JSON.stringify({ consentId: 'C1', status: 'Revoked' }), { status: 200 });
    }
    return new Response('{}', { status: 404 });
  };

  try {
    const client = new DashboardClient('https://api.example.test', 'tok-123');
    const kpis = await client.getKpis();
    assert.equal(kpis.totalConsents, 1);

    const consents = await client.listConsents();
    assert.equal(consents[0].consentId, 'C1');

    await assert.rejects(
      () => client.submitPayment({ consentId: 'C1', amount: 600, currency: 'AED', payeeName: 'Fatima Al Zahra' }),
      (err) => err instanceof DashboardApiError && err.status === 422 && err.code === 'cap_exceeded'
    );

    const revoked = await client.revokeConsent('C1');
    assert.equal(revoked.status, 'Revoked');
    assert.equal(calls[0].headers.authorization, 'Bearer tok-123');
    assert.ok(calls[0].headers['x-fapi-interaction-id'].startsWith('dash-'));
  } finally {
    globalThis.fetch = originalFetch;
  }
});
