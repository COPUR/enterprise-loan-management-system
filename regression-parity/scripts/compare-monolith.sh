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
#   FBX_RESULTS_DIR                -> --out
#   PARITY_ALLOW_NOT_RUNNABLE=true -> drops the default --require-all (NOT_RUNNABLE scenarios then do not fail
#                                     the gate, though a run where nothing executed still does)
#   PARITY_CUTOVER=true            -> --cutover: the cut-over gate. Every scenario must run and every accepted
#                                     difference must come from a rule whose approval.state is approved
#                                     (ADR-029). PARITY_ALLOW_NOT_RUNNABLE is refused with it.
#   FBX_REVISION_<NAME>=<sha>      -> --revision <name>=<sha>, recorded in the report (MONOLITH, LN_LOAN_LIFECYCLE, ...);
#                                     under PARITY_CUTOVER the monolith and every service URL need one
# PARITY_CUTOVER and PARITY_ALLOW_NOT_RUNNABLE take exactly "true" or "false" (unset = false); any other value exits 2,
# so a misspelt cut-over job cannot fall back to the ordinary gate.
# PARITY_DRY_RUN=true prints the harness arguments, one per line, instead of building and running it (self-test).
# Extra arguments are passed through (e.g. --context loan, --row OF-02).
set -euo pipefail

: "${FBX_MONOLITH_BASE_URL:?FBX_MONOLITH_BASE_URL is required}"
root="$(cd "$(dirname "$0")/../.." && pwd)"

if [[ -n "${FBX_ENV_FILE:-}" && -f "${FBX_ENV_FILE}" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "${FBX_ENV_FILE}"
  set +a
fi

boolean_env() {
  local name=$1 value=${!1:-false}
  if [[ "${value}" != "true" && "${value}" != "false" ]]; then
    echo "${name} must be true or false, got '${value}'" >&2
    exit 2
  fi
  echo "${value}"
}
cutover="$(boolean_env PARITY_CUTOVER)"
allow_not_runnable="$(boolean_env PARITY_ALLOW_NOT_RUNNABLE)"
dry_run="$(boolean_env PARITY_DRY_RUN)"

args=(--monolith-url "${FBX_MONOLITH_BASE_URL}" --catalog "${root}/regression-parity/catalog"
      --out "${FBX_RESULTS_DIR:-${root}/build/regression-parity}")
if [[ "${cutover}" == "true" ]]; then
  if [[ "${allow_not_runnable}" == "true" ]]; then
    echo "PARITY_ALLOW_NOT_RUNNABLE cannot be combined with PARITY_CUTOVER" >&2
    exit 2
  fi
  args+=(--cutover)
elif [[ "${allow_not_runnable}" != "true" ]]; then
  args+=(--require-all)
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
  printf '%s\n' "${args[@]}" "$@"
  exit 0
fi

cd "${root}"
./gradlew --no-daemon -q :regression-parity:parity-harness:installDist
exec regression-parity/parity-harness/build/install/parity-harness/bin/parity-harness "${args[@]}" "$@"
