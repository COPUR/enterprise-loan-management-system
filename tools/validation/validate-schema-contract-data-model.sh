#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "${ROOT_DIR}"

if [[ -z "${DOCKER_HOST:-}" && -S "${HOME}/.colima/default/docker.sock" ]]; then
  export DOCKER_HOST="unix://${HOME}/.colima/default/docker.sock"
fi

# Colima on macOS frequently fails Ryuk startup; disable for local contract runs.
if [[ -n "${DOCKER_HOST:-}" && "${DOCKER_HOST}" == "unix://${HOME}/.colima/default/docker.sock" ]]; then
  export TESTCONTAINERS_RYUK_DISABLED="${TESTCONTAINERS_RYUK_DISABLED:-true}"
  export TESTCONTAINERS_CHECKS_DISABLE="${TESTCONTAINERS_CHECKS_DISABLE:-true}"
fi

./gradlew --no-daemon --max-workers=1 \
  :customer-context:customer-infrastructure:test \
  :loan-context:loan-infrastructure:test \
  :payment-context:payment-infrastructure:test \
  :risk-context:risk-infrastructure:test \
  :compliance-context:compliance-infrastructure:test \
  --tests '*OpenApiContractTest' \
  --tests '*SchemaContractIntegrationTest'
