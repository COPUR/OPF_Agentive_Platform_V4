export interface OpfRuntimeConfig {
  apiBaseUrl: string;
  oidcIssuerUrl: string;
  oidcClientId: string;
  oidcScopes: string;
}

declare global {
  interface Window {
    __OPF_CONFIG__?: Partial<OpfRuntimeConfig>;
  }
}

export function getRuntimeConfig(): OpfRuntimeConfig {
  const injected = typeof window !== 'undefined' ? window.__OPF_CONFIG__ : undefined;
  return {
    apiBaseUrl: (injected?.apiBaseUrl || import.meta.env.VITE_OPF_API_BASE_URL || '').replace(/\/$/, ''),
    oidcIssuerUrl: (injected?.oidcIssuerUrl || import.meta.env.VITE_OPF_OIDC_ISSUER_URL || '').replace(/\/$/, ''),
    oidcClientId: injected?.oidcClientId || import.meta.env.VITE_OPF_OIDC_CLIENT_ID || 'opf-dashboard-ui',
    oidcScopes:
      injected?.oidcScopes ||
      import.meta.env.VITE_OPF_OIDC_SCOPES ||
      'openid profile dashboard:read dashboard:write consents:read payments:execute',
  };
}
