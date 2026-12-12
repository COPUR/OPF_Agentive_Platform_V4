import type { OpfRuntimeConfig } from '../config/env';

const PKCE_VERIFIER_KEY = 'opf_pkce_verifier';
const PKCE_STATE_KEY = 'opf_pkce_state';

function toBase64Url(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

function randomVerifier(lengthBytes = 48): string {
  const buf = new Uint8Array(lengthBytes);
  crypto.getRandomValues(buf);
  return toBase64Url(buf);
}

async function computeS256Challenge(verifier: string): Promise<string> {
  const encoded = new TextEncoder().encode(verifier);
  const digest = await crypto.subtle.digest('SHA-256', encoded);
  return toBase64Url(new Uint8Array(digest));
}

export interface AuthSession {
  accessToken: string;
  subject: string;
  expiresAtMs: number;
}

export function parseJwtSubject(jwt: string): string {
  const parts = jwt.split('.');
  if (parts.length !== 3) return '';
  try {
    const padded = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const json = atob(padded + '='.repeat((4 - (padded.length % 4)) % 4));
    const parsed = JSON.parse(json) as { sub?: string };
    return parsed.sub || '';
  } catch {
    return '';
  }
}

export async function startPkceLogin(config: OpfRuntimeConfig): Promise<void> {
  if (!config.oidcIssuerUrl) {
    throw new Error('OIDC issuer URL is not configured');
  }
  const state = randomVerifier(24);
  const verifier = randomVerifier(48);
  const challenge = await computeS256Challenge(verifier);
  sessionStorage.setItem(PKCE_STATE_KEY, state);
  sessionStorage.setItem(PKCE_VERIFIER_KEY, verifier);

  const redirectUri = `${window.location.origin}/callback`;
  const params = new URLSearchParams({
    client_id: config.oidcClientId,
    redirect_uri: redirectUri,
    response_type: 'code',
    code_challenge_method: 'S256',
    code_challenge: challenge,
    state,
    scope: config.oidcScopes,
  });
  window.location.assign(`${config.oidcIssuerUrl}/oauth2/authorize?${params.toString()}`);
}

export async function completePkceCallback(
  config: OpfRuntimeConfig,
  searchParams: URLSearchParams
): Promise<AuthSession> {
  const code = searchParams.get('code') || '';
  const state = searchParams.get('state') || '';
  const expectedState = sessionStorage.getItem(PKCE_STATE_KEY) || '';
  const verifier = sessionStorage.getItem(PKCE_VERIFIER_KEY) || '';

  sessionStorage.removeItem(PKCE_STATE_KEY);
  sessionStorage.removeItem(PKCE_VERIFIER_KEY);

  if (!code || !state || !expectedState || state !== expectedState || !verifier) {
    throw new Error('Invalid or expired OIDC PKCE callback state');
  }

  const body = new URLSearchParams({
    grant_type: 'authorization_code',
    client_id: config.oidcClientId,
    redirect_uri: `${window.location.origin}/callback`,
    code,
    code_verifier: verifier,
  });

  const resp = await fetch(`${config.oidcIssuerUrl}/oauth2/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: body.toString(),
  });
  const json = (await resp.json()) as {
    access_token?: string;
    expires_in?: number;
    sub?: string;
    error_description?: string;
    error?: string;
  };
  if (!resp.ok || !json.access_token) {
    throw new Error(json.error_description || json.error || `Token exchange failed (${resp.status})`);
  }

  const subject = json.sub || parseJwtSubject(json.access_token);
  const expiresAtMs = Date.now() + (json.expires_in ?? 600) * 1000;
  return {
    accessToken: json.access_token,
    subject,
    expiresAtMs,
  };
}
