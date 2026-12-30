import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import {
  executeOf04CheckRoleScope,
  executeOf04RegisterDcrClient,
} from '../api/trustFrameworkWorkflow.ts';

test('OF-04 Trust Framework DCR fails closed when auth context, SSA, or HTTPS redirect URIs are invalid', async () => {
  await assert.rejects(
    () =>
      executeOf04RegisterDcrClient('', 'tok', {
        softwareStatement: 'ssa-v1:tfp-1:sw-1:BDSP:VALID',
        clientName: 'Client 1',
        requestedRoles: ['BDSP'],
        requestedScopes: ['accounts:read'],
        redirectUris: ['https://tpp.example/cb'],
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      executeOf04RegisterDcrClient('https://api.example', '', {
        softwareStatement: 'ssa-v1:tfp-1:sw-1:BDSP:VALID',
        clientName: 'Client 1',
        requestedRoles: ['BDSP'],
        requestedScopes: ['accounts:read'],
        redirectUris: ['https://tpp.example/cb'],
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      executeOf04RegisterDcrClient('https://api.example', 'tok', {
        softwareStatement: '   ',
        clientName: 'Client 1',
        requestedRoles: ['BDSP'],
        requestedScopes: ['accounts:read'],
        redirectUris: ['https://tpp.example/cb'],
      }),
    /SSA, clientName, requestedRoles, and redirectUris are required/
  );
  await assert.rejects(
    () =>
      executeOf04RegisterDcrClient('https://api.example', 'tok', {
        softwareStatement: 'ssa-v1:tfp-1:sw-1:BDSP:VALID',
        clientName: 'Client 1',
        requestedRoles: ['BDSP'],
        requestedScopes: ['accounts:read'],
        redirectUris: ['http://insecure.example/cb'],
      }),
    /redirectUris must use https:\/\//
  );
  await assert.rejects(
    () => executeOf04CheckRoleScope('https://api.example', 'tok', '  ', 'BDSP', 'accounts:read'),
    /clientId, requiredRole, and requiredScope are required/
  );
});

test('DashboardClient and OF-04 workflows cover directory listing, DCR registration, and role/scope check', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/souq/trust-framework/directory') && init.method === 'GET') {
      return new Response(
        JSON.stringify({
          items: [{ participantId: 'tfp-1', roles: ['BDSP'], status: 'ACTIVE' }],
          count: 1,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/souq/trust-framework/dcr/register') && init.method === 'POST') {
      return new Response(
        JSON.stringify({
          clientId: 'dcr-1',
          participantId: 'tfp-1',
          grantedRoles: ['BDSP'],
          grantedScopes: ['accounts:read'],
          status: 'ACTIVE',
        }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/souq/trust-framework/dcr/dcr-1/authorize-check') && init.method === 'POST') {
      return new Response(
        JSON.stringify({
          clientId: 'dcr-1',
          requiredRole: 'BDSP',
          requiredScope: 'accounts:read',
          authorized: true,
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
    const client = new DashboardClient('https://api.example', 'tok-dcr');
    const directory = await client.listTrustFrameworkDirectory();
    assert.equal(directory.count, 1);
    assert.equal(directory.items[0].participantId, 'tfp-1');

    const registered = await executeOf04RegisterDcrClient(
      'https://api.example',
      'tok-dcr',
      {
        softwareStatement: 'ssa-v1:tfp-1:sw-1:BDSP:VALID',
        clientName: 'Al Etihad PFM Client',
        requestedRoles: ['bdsp'],
        requestedScopes: ['accounts:read'],
        redirectUris: ['https://bdsp.example/cb'],
      },
      'idem-of04-1'
    );
    assert.equal(registered.clientId, 'dcr-1');

    const check = await executeOf04CheckRoleScope(
      'https://api.example',
      'tok-dcr',
      'dcr-1',
      'bdsp',
      'accounts:read'
    );
    assert.equal(check.authorized, true);

    assert.equal(calls.length, 3);
    assert.equal(new Headers(calls[1].headers).get('Idempotency-Key'), 'idem-of04-1');
    assert.deepEqual(JSON.parse(String(calls[1].body)).requestedRoles, ['BDSP']);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
