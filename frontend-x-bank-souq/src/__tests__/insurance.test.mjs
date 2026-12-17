import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import {
  executeOfJ4InsuranceAction,
  executeOfJ4RequestQuotes,
} from '../api/insuranceWorkflow.ts';

test('OF-J4 insurance workflow fails closed when auth context or inputs are missing', async () => {
  await assert.rejects(
    () =>
      executeOfJ4RequestQuotes('', 'tok', {
        consentId: 'c-ins',
        sector: 'MOTOR',
        coverageDetails: 'Comprehensive',
        sumInsured: 50000,
        currency: 'AED',
        lfiIds: ['LFI-SUKOON'],
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOfJ4RequestQuotes('https://api.example', '', {
        consentId: 'c-ins',
        sector: 'MOTOR',
        coverageDetails: 'Comprehensive',
        sumInsured: 50000,
        currency: 'AED',
        lfiIds: ['LFI-SUKOON'],
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOfJ4RequestQuotes('https://api.example', 'tok', {
        consentId: '',
        sector: 'MOTOR',
        coverageDetails: 'Comprehensive',
        sumInsured: 50000,
        currency: 'AED',
        lfiIds: ['LFI-SUKOON'],
      }),
    /Consent ID, coverage details, and at least one LFI insurer are required/
  );
  await assert.rejects(
    () =>
      executeOfJ4RequestQuotes('https://api.example', 'tok', {
        consentId: 'c-ins',
        sector: 'MOTOR',
        coverageDetails: 'Comprehensive',
        sumInsured: 0,
        currency: 'AED',
        lfiIds: ['LFI-SUKOON'],
      }),
    /Sum insured must be a positive number/
  );
  await assert.rejects(
    () => executeOfJ4InsuranceAction('https://api.example', 'tok', 'accept', 'c-ins', '', 'q-1'),
    /quoteRequestId is required/
  );
  await assert.rejects(
    () => executeOfJ4InsuranceAction('https://api.example', 'tok', 'accept', 'c-ins', 'req-1', ''),
    /quoteId is required/
  );
  await assert.rejects(
    () => executeOfJ4InsuranceAction('https://api.example', 'tok', 'issue-webhook', 'c-ins', 'req-1', ''),
    /issuedPolicyNumber is required/
  );
  await assert.rejects(
    () => executeOfJ4InsuranceAction('https://api.example', 'tok', 'refresh', '', 'req-1', ''),
    /consentId is required/
  );
});

test('DashboardClient and OF-J4 workflows cover policies, multi-LFI quotes, human accept, issuance webhook, and list', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/open-banking/v3.1/insurance/policies') && init.method === 'GET') {
      return new Response(
        JSON.stringify({ items: [{ policyId: 'pol-1', sector: 'MOTOR', premiumDataJwe: 'a.b.c.d.e' }], count: 1 }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/insurance/quotes') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ quoteRequestId: 'insreq-1', status: 'QUOTED', bestQuoteId: 'q-1', quotes: [] }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/accept') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ quoteRequestId: 'insreq-1', status: 'QUOTE_ACCEPTED', acceptedBy: 'cust-1' }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/webhooks/issuance') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ quoteRequestId: 'insreq-1', status: 'ISSUED', issuedPolicyNumber: 'POL-UAE-1' }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/insurance/quotes/insreq-1') && init.method === 'GET') {
      return new Response(
        JSON.stringify({ quoteRequestId: 'insreq-1', status: 'ISSUED', webhookEvents: [{ ceType: 'ae.opf.insurance.policy.issued.v1' }] }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/insurance/quotes') && init.method === 'GET') {
      return new Response(JSON.stringify({ items: [{ quoteRequestId: 'insreq-1' }], count: 1 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    return new Response(JSON.stringify({ code: 'NOT_FOUND', message: 'unexpected' }), { status: 404 });
  };

  try {
    const client = new DashboardClient('https://opf-v4.xbank.test', 'jwt-j4');
    const policies = await client.listInsurancePolicies('c-j4');
    assert.equal(policies.count, 1);

    const quoted = await executeOfJ4RequestQuotes('https://opf-v4.xbank.test', 'jwt-j4', {
      consentId: 'c-j4',
      sector: 'MOTOR',
      coverageDetails: 'Comprehensive 2026',
      sumInsured: 120000,
      currency: '',
      lfiIds: ['lfi-sukoon', 'lfi-adnic'],
      idempotencyKey: 'idem-j4-1',
    });
    assert.equal(quoted.status, 'QUOTED');

    const accepted = await executeOfJ4InsuranceAction(
      'https://opf-v4.xbank.test',
      'jwt-j4',
      'accept',
      'c-j4',
      'insreq-1',
      'q-1'
    );
    assert.equal(accepted.status, 'QUOTE_ACCEPTED');

    const issued = await executeOfJ4InsuranceAction(
      'https://opf-v4.xbank.test',
      'jwt-j4',
      'issue-webhook',
      'c-j4',
      'insreq-1',
      'POL-UAE-1',
      'evt-j4-1'
    );
    assert.equal(issued.status, 'ISSUED');

    const refreshed = await executeOfJ4InsuranceAction(
      'https://opf-v4.xbank.test',
      'jwt-j4',
      'refresh',
      'c-j4',
      'insreq-1',
      ''
    );
    assert.equal(refreshed.webhookEvents[0].ceType, 'ae.opf.insurance.policy.issued.v1');

    const list = await client.listInsuranceQuoteRequests('c-j4');
    assert.equal(list.count, 1);

    const quoteCall = calls.find((c) => c.url.endsWith('/open-banking/v3.1/insurance/quotes') && c.method === 'POST');
    assert.equal(quoteCall.headers.get('X-Consent-ID'), 'c-j4');
    assert.equal(quoteCall.headers.get('Idempotency-Key'), 'idem-j4-1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
