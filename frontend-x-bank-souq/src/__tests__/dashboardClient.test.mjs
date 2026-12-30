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

test('DashboardClient executes OF-J1 onboarding, AIS accounts/balances/transactions, and instant revocation', async () => {
  const calls = [];
  const revokedIds = new Set();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    const headers = Object.fromEntries(init.headers.entries());
    calls.push({ url, method: init.method, headers });
    if (url.endsWith('/internal/keycloak/provision')) {
      return new Response(JSON.stringify({ applicationId: 'tpp-1', clientId: 'al-tareq-1', admissionStatus: 'PROVISIONED' }), { status: 201 });
    }
    if (url.endsWith('/internal/sca/consent')) {
      return new Response(JSON.stringify({ consentId: 'c-j1', scope: 'accounts balances transactions', status: 'AwaitingAuthorisation', requiresReauthentication: true }), { status: 201 });
    }
    if (url.endsWith('/internal/sca/consent/c-j1/authorize')) {
      return new Response(JSON.stringify({ consentId: 'c-j1', scope: 'accounts balances transactions', status: 'Authorised', requiresReauthentication: false }), { status: 200 });
    }
    if (url.endsWith('/internal/sca/consent/c-j1') && init.method === 'DELETE') {
      revokedIds.add('c-j1');
      return new Response(JSON.stringify({ consentId: 'c-j1', status: 'Revoked', requiresReauthentication: true }), { status: 200 });
    }
    if (url.includes('/open-banking/v3.1/aisp/accounts')) {
      if (revokedIds.has(headers['x-consent-id'])) {
        return new Response(JSON.stringify({ code: 'CONSENT_STATE_CONFLICT', message: 'Consent revoked' }), { status: 409 });
      }
      if (url.endsWith('/balances')) {
        return new Response(JSON.stringify({ Data: { Balance: [{ AccountId: 'OPF-ACC-001', Type: 'InterimAvailable', Amount: { Amount: '18450.00', Currency: 'AED' } }] } }), { status: 200 });
      }
      if (url.endsWith('/transactions')) {
        return new Response(JSON.stringify({ Data: { Transaction: [{ TransactionId: 'TX-OPF-001', AccountId: 'OPF-ACC-001', Status: 'Booked', Amount: { Amount: '420.50', Currency: 'AED' } }] } }), { status: 200 });
      }
      return new Response(JSON.stringify({ Data: { Account: [{ AccountId: 'OPF-ACC-001', Currency: 'AED', AccountType: 'Personal', Nickname: 'Al Tareq Operating Account' }] } }), { status: 200 });
    }
    return new Response('{}', { status: 404 });
  };

  try {
    const client = new DashboardClient('https://api.example.test', 'tok-j1');
    const tpp = await client.provisionTpp({
      tppName: 'AlTareq Agent TPP',
      requestedScopes: 'accounts balances transactions',
      riskScore: 0.12,
      reviewer: 'compliance-officer',
      reviewerDecision: 'APPROVED',
      evidence: [{ evidenceType: 'CBUAE_LICENSE', reference: 'LIC-2026-01' }],
    });
    assert.equal(tpp.clientId, 'al-tareq-1');

    const consent = await client.createAisConsent();
    assert.equal(consent.status, 'AwaitingAuthorisation');

    const authorized = await client.authorizeAisConsent(consent.consentId);
    assert.equal(authorized.status, 'Authorised');

    const accounts = await client.getAispAccounts(consent.consentId);
    assert.equal(accounts.Data.Account[0].AccountId, 'OPF-ACC-001');

    const balances = await client.getAispBalances(consent.consentId, 'OPF-ACC-001');
    assert.equal(balances.Data.Balance[0].Amount.Currency, 'AED');

    const txs = await client.getAispTransactions(consent.consentId, 'OPF-ACC-001');
    assert.equal(txs.Data.Transaction[0].TransactionId, 'TX-OPF-001');

    const revoked = await client.revokeAisConsent(consent.consentId);
    assert.equal(revoked.status, 'Revoked');

    await assert.rejects(
      () => client.getAispAccounts(consent.consentId),
      (err) => err instanceof DashboardApiError && err.status === 409 && err.code === 'CONSENT_STATE_CONFLICT'
    );
    assert.ok(calls.every((c) => c.headers.authorization === 'Bearer tok-j1'));
  } finally {
    globalThis.fetch = originalFetch;
  }
});
