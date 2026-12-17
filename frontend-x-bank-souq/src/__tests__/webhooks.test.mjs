import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import {
  executeOf21RegisterSubscription,
  executeOf21RetryDelivery,
} from '../api/webhookWorkflow.ts';

test('OF-21 webhook workflows fail closed when auth context, callbackUrl, or deliveryId are invalid', async () => {
  await assert.rejects(
    () =>
      executeOf21RegisterSubscription('', 'tok', {
        consentId: 'c-wh-1',
        callbackUrl: 'https://tpp.example.com/webhooks/opf',
        eventTypes: ['opf.consent.status.updated.v1'],
        signingKeyAlias: 'tpp-hmac-v1',
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOf21RegisterSubscription('https://api.example', '', {
        consentId: 'c-wh-1',
        callbackUrl: 'https://tpp.example.com/webhooks/opf',
        eventTypes: ['opf.consent.status.updated.v1'],
        signingKeyAlias: 'tpp-hmac-v1',
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOf21RegisterSubscription('https://api.example', 'tok', {
        consentId: '',
        callbackUrl: 'https://tpp.example.com/webhooks/opf',
        eventTypes: ['opf.consent.status.updated.v1'],
        signingKeyAlias: 'tpp-hmac-v1',
      }),
    /Consent ID, HTTPS callback URL, and at least one event type are required/
  );
  await assert.rejects(
    () =>
      executeOf21RegisterSubscription('https://api.example', 'tok', {
        consentId: 'c-wh-1',
        callbackUrl: 'http://insecure.example.com/webhooks/opf',
        eventTypes: ['opf.consent.status.updated.v1'],
        signingKeyAlias: 'tpp-hmac-v1',
      }),
    /Webhook callbackUrl must use https:\/\//
  );
  await assert.rejects(
    () => executeOf21RetryDelivery('https://api.example', 'tok', '  '),
    /deliveryId is required/
  );
});

test('DashboardClient and OF-21 webhook workflows cover subscription registration, lists, and delivery retry', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/open-banking/v3.1/webhooks/subscriptions') && init.method === 'POST') {
      return new Response(
        JSON.stringify({
          subscriptionId: 'whsub-1',
          status: 'ACTIVE',
          signingKeyAlias: 'tpp-hmac-v1',
        }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/webhooks/subscriptions') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          items: [{ subscriptionId: 'whsub-1', consentId: 'c-wh-1', status: 'ACTIVE' }],
          count: 1,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/webhooks/deliveries') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          items: [{ deliveryId: 'whdel-1', subscriptionId: 'whsub-1', status: 'RETRY_SCHEDULED' }],
          count: 1,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/internal/sca/webhooks/deliveries/whdel-1/retry') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ deliveryId: 'whdel-1', status: 'DELIVERED', attemptCount: 2 }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response(JSON.stringify({ code: 'not_found', message: 'unexpected path' }), {
      status: 404,
      headers: { 'Content-Type': 'application/json' },
    });
  };

  try {
    const sub = await executeOf21RegisterSubscription('https://api.example', 'tok-wh', {
      consentId: 'c-wh-1',
      callbackUrl: 'https://tpp.example.com/webhooks/opf',
      eventTypes: ['opf.consent.status.updated.v1'],
      signingKeyAlias: '',
      idempotencyKey: 'idem-wh-1',
    });
    assert.equal(sub.subscriptionId, 'whsub-1');
    assert.equal(sub.signingKeyAlias, 'tpp-hmac-v1');

    const client = new DashboardClient('https://api.example', 'tok-wh');
    const subs = await client.listWebhookSubscriptions('c-wh-1');
    assert.equal(subs.count, 1);
    assert.equal(subs.items.length, 1);
    assert.equal(subs.items[0].subscriptionId, 'whsub-1');

    const deliveries = await client.listWebhookDeliveries('c-wh-1');
    assert.equal(deliveries.count, 1);
    assert.equal(deliveries.items[0].status, 'RETRY_SCHEDULED');

    const retried = await executeOf21RetryDelivery('https://api.example', 'tok-wh', 'whdel-1');
    assert.equal(retried.status, 'DELIVERED');
    assert.equal(retried.attemptCount, 2);

    assert.equal(calls.length, 4);
    assert.equal(new Headers(calls[0].headers).get('X-Consent-ID'), 'c-wh-1');
    assert.equal(new Headers(calls[0].headers).get('Idempotency-Key'), 'idem-wh-1');
    assert.equal(JSON.parse(String(calls[0].body)).signingKeyAlias, 'tpp-hmac-v1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
