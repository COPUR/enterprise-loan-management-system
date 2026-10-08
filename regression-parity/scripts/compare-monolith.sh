#!/usr/bin/env bash
# Runs the parity suite inside the cicd-templates ephemeral-env workflow (test-command). Translates the
# workflow's FBX_* variables into parity-harness arguments:
#   FBX_MONOLITH_BASE_URL          -> --monolith-url
#   FBX_MONOLITH_OF_BASE_URL       -> --monolith-of-url (the open-finance-oracle image; optional, without it
#                                     the openfinance scenarios are NOT_RUNNABLE). A dedicated flag rather than
#                                     --service-url monolith-of=URL, so service URLs stay svc-* only.
#   FBX_BASE_URL_<SERVICE>         -> --service-url svc-<service>=URL (LN_LOAN_LIFECYCLE -> svc-ln-loan-lifecycle)
#   FBX_OIDC_ISSUER                -> --token-endpoint <issuer>/protocol/openid-connect/token
#   FBX_ENV_FILE                   -> sourced, so PARITY_SECRET_<CLIENT_ID> / PARITY_PASSWORD_<ACTOR> reach the suite
#                                     (and *_PRIVATE_JWK verbatim, e.g. PARITY_TPP_PRIVATE_JWK)
#   FBX_RESULTS_DIR                -> --out
#   (default)                      -> the parity gate: every scenario must run (NOT_RUNNABLE never passes,
#                                     ADR-029 section 2.5) and every difference must be an accepted one
#   PARITY_EXPLORE=true            -> --explore: a non-gating development run. Exits 0, writes passed=false and
#                                     says EXPLORATORY, NOT PARITY EVIDENCE; never cite it as parity evidence.
#   PARITY_CUTOVER=true            -> --cutover: the cut-over gate. Also every accepted difference must come
#                                     from a rule whose approval.state is approved (ADR-029). PARITY_EXPLORE is
#                                     refused with it.
#   FBX_REVISION_<NAME>=<sha>      -> --revision <name>=<sha>, recorded in the report (MONOLITH, LN_LOAN_LIFECYCLE, ...);
#                                     under PARITY_CUTOVER the monolith and every service URL need one
# PARITY_ALLOW_NOT_RUNNABLE was removed (it let NOT_RUNNABLE scenarios pass); setting it exits 2.
# PARITY_CUTOVER and PARITY_EXPLORE take exactly "true" or "false" (unset = false); any other value exits 2,
# so a misspelt cut-over job cannot fall back to the ordinary gate.
# PARITY_DRY_RUN=true prints the harness arguments, one per line, instead of building and running it (self-test),
# and exits 3 so it can never pass a job.
# Extra arguments are passed through (e.g. --context loan, --row OF-02).
set -euo pipefail

: "${FBX_MONOLITH_BASE_URL:?FBX_MONOLITH_BASE_URL is required}"
root="$(cd "$(dirname "$0")/../.." && pwd)"

# FBX_ENV_FILE holds unquoted KEY=VALUE lines (cicd-templates init-env.sh). Sourcing strips the quotes out of JSON
# values, so the private JWKs of private_key_jwt clients (*_PRIVATE_JWK) are then exported verbatim from the file.
load_env_file() {
  local file=$1 line name value
  set -a
  # shellcheck disable=SC1090
  source "${file}"
  set +a
  while IFS= read -r line || [[ -n "${line}" ]]; do
    if [[ "${line}" =~ ^([A-Z][A-Z0-9_]*_PRIVATE_JWK)=(.*)$ ]]; then
      name="${BASH_REMATCH[1]}"
      value="${BASH_REMATCH[2]}"
      if [[ "${value}" =~ ^\'(.*)\'$ ]]; then
        value="${BASH_REMATCH[1]}"
      fi
      export "${name}=${value}"
    fi
  done < "${file}"
}

if [[ -n "${FBX_ENV_FILE:-}" && -f "${FBX_ENV_FILE}" ]]; then
  load_env_file "${FBX_ENV_FILE}"
fi

boolean_env() {
  local name=$1 value=${!1:-false}
  if [[ "${value}" != "true" && "${value}" != "false" ]]; then
    echo "${name} must be true or false, got '${value}'" >&2
    exit 2
  fi
  echo "${value}"
}
if [[ -n "${PARITY_ALLOW_NOT_RUNNABLE:-}" ]]; then
  echo "PARITY_ALLOW_NOT_RUNNABLE was removed: NOT_RUNNABLE never passes. Use PARITY_EXPLORE=true for a run that is not parity evidence" >&2
  exit 2
fi
cutover="$(boolean_env PARITY_CUTOVER)"
explore="$(boolean_env PARITY_EXPLORE)"
dry_run="$(boolean_env PARITY_DRY_RUN)"

args=(--monolith-url "${FBX_MONOLITH_BASE_URL}" --catalog "${root}/regression-parity/catalog"
      --out "${FBX_RESULTS_DIR:-${root}/build/regression-parity}")
if [[ "${cutover}" == "true" ]]; then
  if [[ "${explore}" == "true" ]]; then
    echo "PARITY_EXPLORE cannot be combined with PARITY_CUTOVER" >&2
    exit 2
  fi
  args+=(--cutover)
elif [[ "${explore}" == "true" ]]; then
  args+=(--explore)
fi
if [[ -n "${FBX_MONOLITH_OF_BASE_URL:-}" ]]; then
  args+=(--monolith-of-url "${FBX_MONOLITH_OF_BASE_URL}")
fi
while IFS='=' read -r name value; do
  service="svc-$(echo "${name#FBX_BASE_URL_}" | tr '[:upper:]_' '[:lower:]-')"
  args+=(--service-url "${service}=${value}")
done < <(env | grep '^FBX_BASE_URL_' | sort)
while IFS='=' read -r name value; do
  args+=(--revision "$(echo "${name#FBX_REVISION_}" | tr '[:upper:]_' '[:lower:]-')=${value}")
done < <(env | grep '^FBX_REVISION_' | sort)
if [[ -n "${FBX_OIDC_ISSUER:-}" ]]; then
  args+=(--token-endpoint "${FBX_OIDC_ISSUER%/}/protocol/openid-connect/token")
fi

if [[ "${dry_run}" == "true" ]]; then
  # exits 3, never 0: a dry run is not a parity run, so a job that sets it by mistake cannot go green
  printf '%s\n' "${args[@]}" "$@"
  echo "PARITY_DRY_RUN: arguments printed, nothing compared" >&2
  exit 3
fi

cd "${root}"
./gradlew --no-daemon -q :regression-parity:parity-harness:installDist
exec regression-parity/parity-harness/build/install/parity-harness/bin/parity-harness "${args[@]}" "$@"
