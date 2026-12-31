#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

missing=0

require_file() {
  local target="$1"
  if [[ ! -f "$target" ]]; then
    echo "❌ Missing required governance file: $target"
    missing=$((missing + 1))
  fi
}

require_file "tools/validation/validate-api-catalog.sh"
require_file "tools/validation/validate-provider-consumer-contracts.sh"
require_file "tools/validation/validate-runtime-route-contracts.sh"
require_file "tools/validation/validate-security-event-contracts.sh"
require_file "tools/validation/validate-strict-mtls-baseline.sh"
require_file "tools/validation/validate-dependency-resilience-baseline.sh"
require_file "tools/validation/validate-cache-degraded-mode-baseline.sh"
require_file "tools/validation/validate-supply-chain-baseline.sh"
require_file "tools/validation/validate-release-governance.sh"
require_file "tools/validation-node/src/bin/release-governance-validator.mjs"
require_file "tools/validation/validate-folder-ownership-mapping.sh"
require_file "tools/validation-node/src/bin/folder-ownership-mapping-validator.mjs"
require_file "governance/folder-ownership-mapping.yaml"
require_file "tools/validation/validate-repository-classification.sh"
require_file "tools/validation-node/src/bin/repository-classification-validator.mjs"
require_file "governance/repository-classification.yaml"
require_file "tools/validation/validate-dpop-conformance.sh"
require_file "tools/validation-node/src/bin/dpop-conformance-report.mjs"
require_file "CHANGELOG.md"

require_file "api/contracts/consumer-provider-core.yaml"
require_file "api/contracts/runtime-route-contracts.yaml"
require_file "api/contracts/security-event-contracts.yaml"
require_file "security/service-architecture/dependency-resilience-policies.yaml"
require_file "security/service-architecture/cache-degraded-mode-policies.yaml"

if [[ "$missing" -gt 0 ]]; then
  echo "Governance preflight failed with $missing missing required file(s)."
  exit 1
fi

echo "✅ Governance preflight passed."
