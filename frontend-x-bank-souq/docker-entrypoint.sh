#!/bin/sh
set -eu
cat <<EOF > /usr/share/nginx/html/config.js
window.__OPF_CONFIG__ = {
  apiBaseUrl: "${OPF_API_BASE_URL:-}",
  oidcIssuerUrl: "${OPF_OIDC_ISSUER_URL:-}",
  oidcClientId: "${OPF_OIDC_CLIENT_ID:-opf-dashboard-ui}",
  oidcScopes: "${OPF_OIDC_SCOPES:-openid profile dashboard:read dashboard:write consents:read payments:execute}"
};
EOF
