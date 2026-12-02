#!/bin/sh
# Generate /srv/config.js from VITE_* env vars at container start.
# index.html loads /config.js BEFORE the app bundle; src/env.ts then
# merges window.config over import.meta.env (runtime wins). This lets a
# single image serve DEV/TEST/PROD with env-specific values supplied by
# the OpenShift Deployment.
set -eu

# /tmp/coraza is created in the Dockerfile, but in Kubernetes it gets shadowed
# by the emptyDir mount on /tmp (needed for readOnlyRootFilesystem=true).
# Recreate it here so Coraza WAF has its scratch dir.
mkdir -p /tmp/coraza

CONFIG_FILE=/srv/config.js

# JSON-escape for embedding in a double-quoted JS string. Values we inject are
# URLs / IDs / short identifiers, so handling \ and " is sufficient.
escape() {
  printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g'
}

cat > "$CONFIG_FILE" <<EOF
// Generated at container start by docker-entrypoint.sh from VITE_* env vars.
// Loaded by index.html ahead of the app bundle; src/env.ts merges these
// values over import.meta.env.
window.config = {
  // BC Gov SSO (Keycloak) — read by src/services/keycloak.ts. VITE_KEYCLOAK_URL
  // is the realm issuer URI; oidc-client-ts discovers every endpoint from it.
  // VITE_KEYCLOAK_CLIENT_ID must match the client id the backend checks as the
  // token's azp claim. (No backticks in this heredoc: the shell runs them.)
  VITE_KEYCLOAK_URL: "$(escape "${VITE_KEYCLOAK_URL:-}")",
  VITE_KEYCLOAK_CLIENT_ID: "$(escape "${VITE_KEYCLOAK_CLIENT_ID:-}")",
  VITE_BASE_PATH: "$(escape "${VITE_BASE_PATH:-/}")",
  // Backend API base — read by src/services/apiFetch.ts
  VITE_API_BASE_URL: "$(escape "${VITE_API_BASE_URL:-/api}")",
  // Display / theming
  VITE_APP_NAME: "$(escape "${VITE_APP_NAME:-Reporting Silviculture Updates and Land Status Tracking System}")",
  // Mailbox for access requests on the Landing page. Empty shows a neutral message.
  VITE_ACCESS_REQUEST_EMAIL: "$(escape "${VITE_ACCESS_REQUEST_EMAIL:-}")",
  // Mailbox behind the side nav's "Report an issue" link. Empty hides it.
  VITE_SUPPORT_EMAIL: "$(escape "${VITE_SUPPORT_EMAIL:-}")",
  // FSP Tracking System base URL; FSP ids on Standards Search link to it
  // (legacy fspts-url). Empty shows them as plain text.
  VITE_FSPTS_URL: "$(escape "${VITE_FSPTS_URL:-}")",
  // ESF (Electronic Submission Framework), opened by the Data Submission menu's
  // "XML Submission" link (legacy xml-url). Empty hides the link.
  VITE_ESF_URL: "$(escape "${VITE_ESF_URL:-}")",
  // RESULTS335/336/337/342 live maps: basemap tile URL template ({z}/{y}/{x}); empty uses
  // the public BC Gov web mercator tile cache (pages/maps/mapConfig.ts).
  VITE_BASEMAP_URL: "$(escape "${VITE_BASEMAP_URL:-}")",
  // Legacy MapView (mapview-url); the map screens append &extent=. Empty hides the link.
  VITE_MAPVIEW_URL: "$(escape "${VITE_MAPVIEW_URL:-}")"
};
EOF

exec /usr/bin/caddy "$@"
