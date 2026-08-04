#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

POLICY_FILE="security/service-architecture/cell-a-zero-trust-policy-pack.yaml"

if [[ ! -f "$POLICY_FILE" ]]; then
  echo "❌ Missing required policy pack: ${POLICY_FILE}"
  exit 1
fi

assert_pattern() {
  local label="$1"
  local pattern="$2"
  if ! python3 - "$pattern" "$POLICY_FILE" <<'PY'
import pathlib
import re
import sys

pattern = sys.argv[1]
policy = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
raise SystemExit(0 if re.search(pattern, policy, re.MULTILINE) else 1)
PY
  then
    echo "❌ Missing control: ${label}"
    echo "   Pattern: ${pattern}"
    exit 1
  fi
}

assert_pattern "Cell A namespace (consent)" "kind:\\s*Namespace[\\s\\S]*name:\\s*of-consent-cell-a"
assert_pattern "Cell A namespace (payments)" "kind:\\s*Namespace[\\s\\S]*name:\\s*payments-initiation-cell-a"
assert_pattern "Strict mTLS in consent namespace" "kind:\\s*PeerAuthentication[\\s\\S]*namespace:\\s*of-consent-cell-a[\\s\\S]*mode:\\s*STRICT"
assert_pattern "Strict mTLS in payments namespace" "kind:\\s*PeerAuthentication[\\s\\S]*namespace:\\s*payments-initiation-cell-a[\\s\\S]*mode:\\s*STRICT"
assert_pattern "Deny-by-default authorization in consent namespace" "kind:\\s*AuthorizationPolicy[\\s\\S]*name:\\s*consent-cell-a-default-deny[\\s\\S]*spec:\\s*\\{\\}"
assert_pattern "Deny-by-default authorization in payments namespace" "kind:\\s*AuthorizationPolicy[\\s\\S]*name:\\s*payments-cell-a-default-deny[\\s\\S]*spec:\\s*\\{\\}"
assert_pattern "Deny-all network policy in consent namespace" "kind:\\s*NetworkPolicy[\\s\\S]*name:\\s*consent-cell-a-deny-all[\\s\\S]*policyTypes:[\\s\\S]*Ingress[\\s\\S]*Egress"
assert_pattern "Deny-all network policy in payments namespace" "kind:\\s*NetworkPolicy[\\s\\S]*name:\\s*payments-cell-a-deny-all[\\s\\S]*policyTypes:[\\s\\S]*Ingress[\\s\\S]*Egress"
assert_pattern "Internal destination rule with ISTIO_MUTUAL" "kind:\\s*DestinationRule[\\s\\S]*host:\\s*payment-initiation-service\\.payments-initiation-cell-a\\.svc\\.cluster\\.local[\\s\\S]*mode:\\s*ISTIO_MUTUAL"
assert_pattern "Keycloak dependency destination rule with ISTIO_MUTUAL" "kind:\\s*DestinationRule[\\s\\S]*host:\\s*keycloak\\.platform-identity\\.svc\\.cluster\\.local[\\s\\S]*mode:\\s*ISTIO_MUTUAL"

echo "✅ Cell A zero-trust policy pack validation passed."
