import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import test, { beforeEach, afterEach } from 'node:test';
import { completePkceCallback, parseJwtSubject, startPkceLogin } from '../auth/pkceAuth.ts';

const config = {
  apiBaseUrl: 'https://api.example.test',
  oidcIssuerUrl: 'https://issuer.example.test',
  oidcClientId: 'opf-dashboard-ui',
  oidcScopes: 'openid dashboard:read',
};

class MemoryStorage {
  constructor() { this.map = new Map(); }
  getItem(k) { return this.map.has(k) ? this.map.get(k) : null; }
  setItem(k, v) { this.map.set(k, String(v)); }
  removeItem(k) { this.map.delete(k); }
}

let assigned;
let originalFetch;
beforeEach(() => {
  assigned = [];
  globalThis.sessionStorage = new MemoryStorage();
  globalThis.window = {
    location: { origin: 'https://dash.example.test', assign: (u) => assigned.push(u) },
  };
  originalFetch = globalThis.fetch;
});
afterEach(() => {
  globalThis.fetch = originalFetch;
  delete globalThis.window;
  delete globalThis.sessionStorage;
});

const b64url = (buf) => Buffer.from(buf).toString('base64url');

test('startPkceLogin refuses to start without an OIDC issuer', async () => {
  await assert.rejects(() => startPkceLogin({ ...config, oidcIssuerUrl: '' }), /OIDC issuer URL is not configured/);
  assert.equal(assigned.length, 0);
});

test('startPkceLogin redirects with an RFC 7636 S256 challenge derived from the stored verifier', async () => {
  await startPkceLogin(config);
  assert.equal(assigned.length, 1);
  const url = new URL(assigned[0]);
  assert.equal(url.origin + url.pathname, 'https://issuer.example.test/oauth2/authorize');
  const p = url.searchParams;
  assert.equal(p.get('response_type'), 'code');
  assert.equal(p.get('code_challenge_method'), 'S256');
  assert.equal(p.get('client_id'), 'opf-dashboard-ui');
  assert.equal(p.get('redirect_uri'), 'https://dash.example.test/callback');
  assert.equal(p.get('scope'), 'openid dashboard:read');

  const verifier = sessionStorage.getItem('opf_pkce_verifier');
  const state = sessionStorage.getItem('opf_pkce_state');
  // RFC 7636 4.1: verifier is 43..128 chars of unreserved base64url characters
  assert.match(verifier, /^[A-Za-z0-9_-]{43,128}$/);
  assert.equal(p.get('state'), state);
  assert.equal(p.get('code_challenge'), b64url(createHash('sha256').update(verifier).digest()));
});

test('two logins never reuse the same state or verifier', async () => {
  await startPkceLogin(config);
  const first = [sessionStorage.getItem('opf_pkce_state'), sessionStorage.getItem('opf_pkce_verifier')];
  await startPkceLogin(config);
  const second = [sessionStorage.getItem('opf_pkce_state'), sessionStorage.getItem('opf_pkce_verifier')];
  assert.notEqual(first[0], second[0]);
  assert.notEqual(first[1], second[1]);
});

test('completePkceCallback rejects a state mismatch, never calls the token endpoint, and clears PKCE storage', async () => {
  sessionStorage.setItem('opf_pkce_state', 'expected');
  sessionStorage.setItem('opf_pkce_verifier', 'v'.repeat(64));
  let fetched = false;
  globalThis.fetch = async () => { fetched = true; return new Response('{}'); };
  await assert.rejects(
    () => completePkceCallback(config, new URLSearchParams({ code: 'c1', state: 'attacker' })),
    /Invalid or expired OIDC PKCE callback state/
  );
  assert.equal(fetched, false);
  assert.equal(sessionStorage.getItem('opf_pkce_state'), null);
  assert.equal(sessionStorage.getItem('opf_pkce_verifier'), null);
});

test('completePkceCallback rejects a replayed callback once PKCE storage was consumed', async () => {
  await assert.rejects(
    () => completePkceCallback(config, new URLSearchParams({ code: 'c1', state: 's1' })),
    /Invalid or expired/
  );
});

test('completePkceCallback exchanges the code with the stored verifier and returns the session', async () => {
  sessionStorage.setItem('opf_pkce_state', 's1');
  sessionStorage.setItem('opf_pkce_verifier', 'ver-123');
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url, init });
    return new Response(JSON.stringify({ access_token: 'h.' + b64url(JSON.stringify({ sub: 'cust-001' })) + '.s', expires_in: 300 }), { status: 200 });
  };
  const before = Date.now();
  const session = await completePkceCallback(config, new URLSearchParams({ code: 'c1', state: 's1' }));
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, 'https://issuer.example.test/oauth2/token');
  assert.equal(calls[0].init.method, 'POST');
  const body = new URLSearchParams(calls[0].init.body);
  assert.equal(body.get('grant_type'), 'authorization_code');
  assert.equal(body.get('code'), 'c1');
  assert.equal(body.get('code_verifier'), 'ver-123');
  assert.equal(body.get('redirect_uri'), 'https://dash.example.test/callback');
  assert.equal(session.subject, 'cust-001');
  assert.ok(session.expiresAtMs >= before + 300_000 && session.expiresAtMs <= Date.now() + 300_000);
});

test('completePkceCallback surfaces the issuer error and does not return a session', async () => {
  sessionStorage.setItem('opf_pkce_state', 's1');
  sessionStorage.setItem('opf_pkce_verifier', 'ver-123');
  globalThis.fetch = async () => new Response(JSON.stringify({ error: 'invalid_grant', error_description: 'PKCE verification failed' }), { status: 400 });
  await assert.rejects(
    () => completePkceCallback(config, new URLSearchParams({ code: 'c1', state: 's1' })),
    /PKCE verification failed/
  );
});

test('completePkceCallback prefers sub from the token response and defaults expiry to 600 s', async () => {
  sessionStorage.setItem('opf_pkce_state', 's1');
  sessionStorage.setItem('opf_pkce_verifier', 'ver-123');
  globalThis.fetch = async () => new Response(JSON.stringify({ access_token: 'opaque', sub: 'cust-009' }), { status: 200 });
  const before = Date.now();
  const session = await completePkceCallback(config, new URLSearchParams({ code: 'c1', state: 's1' }));
  assert.equal(session.subject, 'cust-009');
  assert.ok(session.expiresAtMs >= before + 600_000);
});

test('parseJwtSubject returns empty for malformed payloads', () => {
  assert.equal(parseJwtSubject('a.%%%.c'), '');
  assert.equal(parseJwtSubject('a.' + b64url('{}') + '.c'), '');
});
