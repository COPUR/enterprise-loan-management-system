#!/usr/bin/env bash
# =============================================================================
# ADR-019 IAM configuration loader: the ONE place where every IAM setting is
# defined, defaulted and validated (Keycloak URL, realm, client ids, issuer,
# audience, token lifetimes, step-up threshold, ...). Nothing else may hardcode
# these values: realm-cbdc.json uses ${VAR} placeholders, docker-compose.iam.yml
# has no defaults, and the Spring defaults are pinned to this file by
# CbdcIamConfigConsistencyTest.
#
# Secrets have NO defaults and must come from the environment / vault
# (e.g. an untracked .env.iam). They are never printed (masked as ***).
#
# Usage:
#   source iam/keycloak/iam-config.sh          # load + validate + export (stack)
#   bash   iam/keycloak/iam-config.sh --check   # validate everything, exit 2 on error
#   bash   iam/keycloak/iam-config.sh --print   # validated, secrets masked
#   bash   iam/keycloak/iam-config.sh --print-defaults  # non-secret values only, no secret checks
# Optional: CBDC_IAM_ENV_FILE=path/to/.env.iam to load values from a file first.
# =============================================================================

cbdc_iam__non_secret_vars=(
  CBDC_IAM_ENABLED CBDC_IAM_KEYCLOAK_IMAGE CBDC_IAM_PORT CBDC_IAM_KEYCLOAK_URL CBDC_IAM_REALM
  CBDC_IAM_ISSUER_URI CBDC_IAM_JWK_SET_URI CBDC_IAM_API_CLIENT_ID CBDC_IAM_APP_CLIENT_ID
  CBDC_IAM_SERVICES_CLIENT_ID CBDC_IAM_DASHBOARD_CLIENT_ID CBDC_IAM_DASHBOARD_REDIRECT_URI
  CBDC_IAM_DASHBOARD_WEB_ORIGIN CBDC_IAM_AUDIENCE CBDC_IAM_SSL_REQUIRED
  CBDC_IAM_ACCESS_TOKEN_LIFESPAN CBDC_IAM_ACCESS_CODE_LIFESPAN CBDC_IAM_SSO_IDLE_TIMEOUT
  CBDC_IAM_SSO_MAX_LIFESPAN CBDC_IAM_BRUTE_FORCE_FAILURES CBDC_IAM_STEP_UP_THRESHOLD_MINOR
  CBDC_IAM_STEP_UP_THRESHOLD_TIER_1_MINOR CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR CBDC_IAM_STEP_UP_THRESHOLD_TIER_3_MINOR
  CBDC_IAM_WEB_BFF_CLIENT_ID CBDC_WALLET_WEB_BFF_REDIRECT_URI CBDC_WALLET_WEB_BFF_JWKS_URL
  CBDC_IAM_STEP_UP_ACR_VALUES CBDC_IAM_ALLOWED_ALGORITHMS CBDC_IAM_DB_NAME CBDC_IAM_DB_USER
  CBDC_WALLET_APP_REDIRECT_URI CBDC_WALLET_APP_WEB_ORIGIN CBDC_INTERNAL_SERVICES_JWKS_URL
  CBDC_JOURNEYS_JWT_ISSUER CBDC_JOURNEYS_JWT_AUDIENCE CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID
)
cbdc_iam__secret_vars=(
  CBDC_IAM_DB_PASSWORD CBDC_IAM_BOOTSTRAP_ADMIN_USER CBDC_IAM_BOOTSTRAP_ADMIN_PASSWORD CBDC_WALLET_API_CLIENT_SECRET
)
cbdc_iam__required_urls=(CBDC_WALLET_APP_REDIRECT_URI CBDC_WALLET_APP_WEB_ORIGIN CBDC_INTERNAL_SERVICES_JWKS_URL
  CBDC_WALLET_WEB_BFF_REDIRECT_URI CBDC_WALLET_WEB_BFF_JWKS_URL)

cbdc_iam_load_defaults() {
  if [ -n "${CBDC_IAM_ENV_FILE:-}" ]; then
    if [ ! -r "$CBDC_IAM_ENV_FILE" ]; then echo "iam-config: CBDC_IAM_ENV_FILE not readable: $CBDC_IAM_ENV_FILE" >&2; return 2; fi
    set -a; # shellcheck disable=SC1090
    . "$CBDC_IAM_ENV_FILE"; set +a
  fi
  : "${CBDC_IAM_ENABLED:=false}"
  : "${CBDC_IAM_KEYCLOAK_IMAGE:=quay.io/keycloak/keycloak:26.8.2@sha256:b12c63c23040beff917078db3d32acfefae21383dc96362cd4b47dd7a9e3ec43}"
  : "${CBDC_IAM_PORT:=18180}"
  : "${CBDC_IAM_KEYCLOAK_URL:=http://127.0.0.1:${CBDC_IAM_PORT}}"
  : "${CBDC_IAM_REALM:=cbdc}"
  : "${CBDC_IAM_ISSUER_URI:=${CBDC_IAM_KEYCLOAK_URL%/}/realms/${CBDC_IAM_REALM}}"
  : "${CBDC_IAM_JWK_SET_URI:=${CBDC_IAM_ISSUER_URI}/protocol/openid-connect/certs}"
  : "${CBDC_IAM_API_CLIENT_ID:=cbdc-wallet-api}"
  : "${CBDC_IAM_APP_CLIENT_ID:=cbdc-wallet-app}"
  : "${CBDC_IAM_SERVICES_CLIENT_ID:=cbdc-internal-services}"
  # Local orchestrator release dashboard (OIDC public client, PKCE S256 + PAR; roles viewer, release-manager)
  : "${CBDC_IAM_DASHBOARD_CLIENT_ID:=release-dashboard}"
  : "${CBDC_IAM_DASHBOARD_WEB_ORIGIN:=http://127.0.0.1:4310}"
  : "${CBDC_IAM_DASHBOARD_REDIRECT_URI:=${CBDC_IAM_DASHBOARD_WEB_ORIGIN}/oidc/callback}"
  : "${CBDC_IAM_AUDIENCE:=${CBDC_IAM_API_CLIENT_ID}}"
  : "${CBDC_IAM_SSL_REQUIRED:=external}"
  : "${CBDC_IAM_ACCESS_TOKEN_LIFESPAN:=300}"
  : "${CBDC_IAM_ACCESS_CODE_LIFESPAN:=60}"
  : "${CBDC_IAM_SSO_IDLE_TIMEOUT:=900}"
  : "${CBDC_IAM_SSO_MAX_LIFESPAN:=14400}"
  : "${CBDC_IAM_BRUTE_FORCE_FAILURES:=5}"
  : "${CBDC_IAM_STEP_UP_THRESHOLD_MINOR:=100000}"   # 1,000 AED default (ADR-019 Accepted)
  # Step-up threshold per wallet tier (minor units); each defaults to the 1,000 AED default above
  : "${CBDC_IAM_STEP_UP_THRESHOLD_TIER_1_MINOR:=${CBDC_IAM_STEP_UP_THRESHOLD_MINOR}}"
  : "${CBDC_IAM_STEP_UP_THRESHOLD_TIER_2_MINOR:=${CBDC_IAM_STEP_UP_THRESHOLD_MINOR}}"
  : "${CBDC_IAM_STEP_UP_THRESHOLD_TIER_3_MINOR:=${CBDC_IAM_STEP_UP_THRESHOLD_MINOR}}"
  # Web channel BFF: confidential client (private_key_jwt + DPoP), strict FAPI 2.0
  : "${CBDC_IAM_WEB_BFF_CLIENT_ID:=cbdc-wallet-web-bff}"
  : "${CBDC_IAM_STEP_UP_ACR_VALUES:=loa2,loa3}"
  : "${CBDC_IAM_ALLOWED_ALGORITHMS:=PS256,ES256}"
  : "${CBDC_IAM_DB_NAME:=keycloak}"
  : "${CBDC_IAM_DB_USER:=keycloak}"
  # The resource server reads the same issuer/audience (application.yml maps these).
  : "${CBDC_JOURNEYS_JWT_ISSUER:=${CBDC_IAM_ISSUER_URI}}"
  : "${CBDC_JOURNEYS_JWT_AUDIENCE:=${CBDC_IAM_AUDIENCE}}"
  : "${CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID:=${CBDC_IAM_API_CLIENT_ID}}"
  return 0
}

cbdc_iam__err() { echo "iam-config: $*" >&2; cbdc_iam__errors=$((cbdc_iam__errors + 1)); }
cbdc_iam__int_between() { # name min max
  local v="${!1-}"
  if ! [[ "$v" =~ ^[0-9]+$ ]]; then cbdc_iam__err "$1 must be an integer (got '${v}')"; return; fi
  if [ "$v" -lt "$2" ] || [ "$v" -gt "$3" ]; then cbdc_iam__err "$1 must be between $2 and $3 (got $v)"; fi
}
cbdc_iam__url() { # name
  local v="${!1-}"
  [[ "$v" =~ ^https?://[^[:space:]]+$ ]] || cbdc_iam__err "$1 must be an http(s) URL (got '${v}')"
}

# $1 = "all" (default) or "defaults" (skip secrets and deployment URLs)
cbdc_iam_validate() {
  local scope="${1:-all}" v
  cbdc_iam__errors=0
  [[ "$CBDC_IAM_ENABLED" =~ ^(true|false)$ ]] || cbdc_iam__err "CBDC_IAM_ENABLED must be true or false"
  [[ "$CBDC_IAM_REALM" =~ ^[a-z][a-z0-9-]{1,30}$ ]] || cbdc_iam__err "CBDC_IAM_REALM must be lower-case kebab (got '$CBDC_IAM_REALM')"
  for v in CBDC_IAM_API_CLIENT_ID CBDC_IAM_APP_CLIENT_ID CBDC_IAM_SERVICES_CLIENT_ID CBDC_IAM_DASHBOARD_CLIENT_ID CBDC_IAM_WEB_BFF_CLIENT_ID CBDC_IAM_AUDIENCE; do
    [[ "${!v}" =~ ^[a-z][a-z0-9-]{2,62}$ ]] || cbdc_iam__err "$v must be a lower-case client id (got '${!v}')"
  done
  [[ "$CBDC_IAM_KEYCLOAK_IMAGE" == *@sha256:* ]] || cbdc_iam__err "CBDC_IAM_KEYCLOAK_IMAGE must be pinned by digest"
  cbdc_iam__url CBDC_IAM_KEYCLOAK_URL; cbdc_iam__url CBDC_IAM_ISSUER_URI; cbdc_iam__url CBDC_IAM_JWK_SET_URI
  [[ "$CBDC_IAM_ISSUER_URI" == */realms/"$CBDC_IAM_REALM" ]] || cbdc_iam__err "CBDC_IAM_ISSUER_URI must end with /realms/$CBDC_IAM_REALM"
  for v in CBDC_IAM_DASHBOARD_REDIRECT_URI CBDC_IAM_DASHBOARD_WEB_ORIGIN; do
    if [[ "${!v}" == *"*"* ]]; then cbdc_iam__err "$v must be an exact URL (no wildcards)"; else cbdc_iam__url "$v"; fi
  done
  [ "$CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID" = "$CBDC_IAM_API_CLIENT_ID" ] \
    || cbdc_iam__err "CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID must equal CBDC_IAM_API_CLIENT_ID (one role source)"
  [[ "$CBDC_IAM_SSL_REQUIRED" =~ ^(external|all)$ ]] || cbdc_iam__err "CBDC_IAM_SSL_REQUIRED must be external or all (never none)"
  cbdc_iam__int_between CBDC_IAM_PORT 1024 65535
  cbdc_iam__int_between CBDC_IAM_ACCESS_TOKEN_LIFESPAN 60 300
  cbdc_iam__int_between CBDC_IAM_ACCESS_CODE_LIFESPAN 10 60
  cbdc_iam__int_between CBDC_IAM_SSO_IDLE_TIMEOUT 60 900
  cbdc_iam__int_between CBDC_IAM_SSO_MAX_LIFESPAN 900 14400
  cbdc_iam__int_between CBDC_IAM_BRUTE_FORCE_FAILURES 1 5
  cbdc_iam__int_between CBDC_IAM_STEP_UP_THRESHOLD_MINOR 0 1000000000000
  for t in 1 2 3; do cbdc_iam__int_between "CBDC_IAM_STEP_UP_THRESHOLD_TIER_${t}_MINOR" 0 1000000000000; done
  [[ "$CBDC_IAM_STEP_UP_ACR_VALUES" =~ ^loa[1-3](,loa[1-3])*$ ]] || cbdc_iam__err "CBDC_IAM_STEP_UP_ACR_VALUES must be a comma list of loa1..loa3"
  [[ "$CBDC_IAM_STEP_UP_ACR_VALUES" == *loa1* ]] && cbdc_iam__err "CBDC_IAM_STEP_UP_ACR_VALUES must not accept loa1 (no MFA)"
  [[ "$CBDC_IAM_ALLOWED_ALGORITHMS" =~ ^(PS256|ES256|PS384|ES384|PS512|ES512)(,(PS256|ES256|PS384|ES384|PS512|ES512))*$ ]] \
    || cbdc_iam__err "CBDC_IAM_ALLOWED_ALGORITHMS must list FAPI algorithms only (PS*/ES*)"
  if [ "$scope" = "all" ]; then
    for v in "${cbdc_iam__required_urls[@]}"; do
      if [ -z "${!v-}" ]; then cbdc_iam__err "$v is required (no default)"; else cbdc_iam__url "$v"; fi
    done
    for v in "${cbdc_iam__secret_vars[@]}"; do
      [ -n "${!v-}" ] || cbdc_iam__err "$v is required (secret: set it from the vault/env, never in git)"
    done
    if [ -n "${CBDC_WALLET_API_CLIENT_SECRET-}" ] && [ "${#CBDC_WALLET_API_CLIENT_SECRET}" -lt 32 ]; then
      cbdc_iam__err "CBDC_WALLET_API_CLIENT_SECRET must be at least 32 characters"
    fi
  fi
  [ "$cbdc_iam__errors" -eq 0 ] || { echo "iam-config: $cbdc_iam__errors configuration error(s)" >&2; return 2; }
  return 0
}

cbdc_iam_export() {
  local v
  for v in "${cbdc_iam__non_secret_vars[@]}" "${cbdc_iam__secret_vars[@]}"; do
    [ -n "${!v-}" ] && export "${v?}"
  done
  return 0
}

cbdc_iam_print() { # $1 = include secrets masked (yes/no)
  local v
  for v in "${cbdc_iam__non_secret_vars[@]}"; do printf '%s=%s\n' "$v" "${!v-}"; done
  if [ "${1:-yes}" = "yes" ]; then
    for v in "${cbdc_iam__secret_vars[@]}"; do
      if [ -n "${!v-}" ]; then printf '%s=***\n' "$v"; else printf '%s=\n' "$v"; fi
    done
  fi
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  set -uo pipefail
  cbdc_iam_load_defaults || exit 2
  case "${1:---check}" in
    --check) cbdc_iam_validate all || exit 2; echo "iam-config: OK" ;;
    --print) cbdc_iam_validate all || exit 2; cbdc_iam_print yes ;;
    --print-defaults) cbdc_iam_validate defaults || exit 2; cbdc_iam_print no ;;
    *) echo "usage: iam-config.sh [--check|--print|--print-defaults]" >&2; exit 64 ;;
  esac
else
  cbdc_iam_load_defaults && cbdc_iam_validate "${CBDC_IAM_VALIDATE_SCOPE:-all}" && cbdc_iam_export
fi
