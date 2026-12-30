import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import {
  executeOfJ2VrpAction,
  executeOfJ2VrpBillPayment,
} from '../api/vrpBillingWorkflow.ts';

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

test('OF-J2 VRP workflow fails closed when auth context or inputs are missing', async () => {
  await assert.rejects(
    () =>
      executeOfJ2VrpBillPayment('', 'tok', {
        consentId: 'c-1',
        creditorId: 'DEWA',
        billReference: 'B-1',
        amount: 10,
        currency: 'AED',
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOfJ2VrpBillPayment('https://api.example', '', {
        consentId: 'c-1',
        creditorId: 'DEWA',
        billReference: 'B-1',
        amount: 10,
        currency: 'AED',
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOfJ2VrpBillPayment('https://api.example', 'tok', {
        consentId: '',
        creditorId: 'DEWA',
        billReference: 'B-1',
        amount: 10,
        currency: 'AED',
      }),
    /Consent ID, creditor ID, and bill reference are required/
  );
  await assert.rejects(
    () =>
      executeOfJ2VrpBillPayment('https://api.example', 'tok', {
        consentId: 'c-1',
        creditorId: 'DEWA',
        billReference: 'B-1',
        amount: 0,
        currency: 'AED',
      }),
    /Payment amount must be a positive number/
  );
  await assert.rejects(
    () => executeOfJ2VrpAction('https://api.example', 'tok', 'hitl-approve', 'c-1', '', 'ops-1'),
    /paymentId is required/
  );
  await assert.rejects(
    () => executeOfJ2VrpAction('https://api.example', 'tok', 'hitl-approve', 'c-1', 'p-1', ''),
    /operatorId is required/
  );
  await assert.rejects(
    () => executeOfJ2VrpAction('https://api.example', 'tok', 'refund', '', 'p-1', ''),
    /consentId is required/
  );
  await assert.rejects(
    () => executeOfJ2VrpAction('https://api.example', 'tok', 'dispute', 'c-1', 'p-1', ''),
    /dispute reason is required/
  );
});

test('DashboardClient and OF-J2 workflows cover mandate, bill pay, HITL approve, refund, dispute, and list', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/open-banking/v3.1/vrp/mandates') && init.method === 'POST') {
      return jsonResponse({ consentId: 'c-j2', remainingPeriodicLimit: 900 }, 201);
    }
    if (target.endsWith('/open-banking/v3.1/vrp/mandates') && init.method === 'GET') {
      return jsonResponse({ consentId: 'c-j2', remainingPeriodicLimit: 500 }, 200);
    }
    if (target.endsWith('/open-banking/v3.1/vrp/payments') && init.method === 'POST') {
      return jsonResponse({ paymentId: 'vrp-pay-1', consentId: 'c-j2', status: 'AWAITING_HITL', hitlRequired: true }, 202);
    }
    if (target.endsWith('/hitl-approve')) {
      return jsonResponse({ paymentId: 'vrp-pay-1', consentId: 'c-j2', status: 'SETTLED' }, 200);
    }
    if (target.endsWith('/refund')) {
      return jsonResponse({ paymentId: 'vrp-pay-1', consentId: 'c-j2', status: 'REFUNDED' }, 200);
    }
    if (target.endsWith('/dispute')) {
      return jsonResponse({ paymentId: 'vrp-pay-1', consentId: 'c-j2', status: 'DISPUTED', disputeReason: 'Double charge' }, 200);
    }
    if (target.endsWith('/open-banking/v3.1/vrp/payments') && init.method === 'GET') {
      return jsonResponse({ items: [{ paymentId: 'vrp-pay-1', status: 'SETTLED' }], count: 1 }, 200);
    }
    return jsonResponse({ code: 'NOT_FOUND', message: 'unexpected' }, 404);
  };

  try {
    const client = new DashboardClient('https://opf-v4.xbank.test', 'jwt-j2');
    const mandate = await client.registerVrpMandate('c-j2', {
      maxSinglePaymentAmount: 500,
      periodicLimitAmount: 900,
      currency: 'AED',
      creditorAllowList: ['DEWA'],
    });
    assert.equal(mandate.remainingPeriodicLimit, 900);
    const fetchedMandate = await client.getVrpMandate('c-j2');
    assert.equal(fetchedMandate.remainingPeriodicLimit, 500);

    const pending = await executeOfJ2VrpBillPayment('https://opf-v4.xbank.test', 'jwt-j2', {
      consentId: 'c-j2',
      creditorId: 'NEW_BILLER',
      billReference: 'B-202',
      amount: 120,
      currency: 'aed',
      idempotencyKey: 'idem-j2-1',
    });
    assert.equal(pending.status, 'AWAITING_HITL');

    const approved = await executeOfJ2VrpAction(
      'https://opf-v4.xbank.test',
      'jwt-j2',
      'hitl-approve',
      'c-j2',
      pending.paymentId,
      'ops-admin'
    );
    assert.equal(approved.status, 'SETTLED');

    const refunded = await executeOfJ2VrpAction(
      'https://opf-v4.xbank.test',
      'jwt-j2',
      'refund',
      'c-j2',
      pending.paymentId,
      ''
    );
    assert.equal(refunded.status, 'REFUNDED');

    const disputed = await executeOfJ2VrpAction(
      'https://opf-v4.xbank.test',
      'jwt-j2',
      'dispute',
      'c-j2',
      pending.paymentId,
      'Double charge'
    );
    assert.equal(disputed.status, 'DISPUTED');

    const list = await client.listVrpPayments('c-j2');
    assert.equal(list.count, 1);

    const postPaymentCall = calls.find((c) => c.url.endsWith('/open-banking/v3.1/vrp/payments') && c.method === 'POST');
    assert.equal(postPaymentCall.headers.get('X-Consent-ID'), 'c-j2');
    assert.equal(postPaymentCall.headers.get('Idempotency-Key'), 'idem-j2-1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
