#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

violations=0

report_violation() {
    local title="$1"
    local output="$2"
    if [[ -n "$output" ]]; then
        echo "❌ ${title}"
        echo "$output"
        echo
        violations=$((violations + 1))
    fi
}

local_path_hits="$(git grep -nI -E '/Users/|C:\\Users\\|/home/[A-Za-z0-9_.-]+/' -- \
  ':!archive/**' \
  ':!**/node_modules/**' \
  ':!tools/validation/validate-anonymity-security.sh' \
  ':!docs/enterprisearchitecture/compliance-security/ENTERPRISE_ANONYMITY_SECURITY_STANDARD.md' || true)"
report_violation "Local machine path leakage detected" "$local_path_hits"

identity_hits="$(git grep -nI -E 'alicopur|Ali Copur' -- \
  ':!archive/**' \
  ':!**/node_modules/**' \
  ':!tools/validation/validate-anonymity-security.sh' \
  ':!docs/enterprisearchitecture/compliance-security/ENTERPRISE_ANONYMITY_SECURITY_STANDARD.md' || true)"
report_violation "Personal identity markers detected" "$identity_hits"

hardcoded_secret_hits="$(
  git grep -nI -E 'client_secret=[^$]|internal-password=[^$]|jwt-secret=[^$]' \
    -- scripts testing \
    ':!**/src/test/**' \
    ':!**/*.md' || true
)"
report_violation "Hardcoded runtime secret patterns detected" "$hardcoded_secret_hits"

key_material_hits="$(
  git grep -nI -E 'BEGIN (RSA|EC|OPENSSH)? ?PRIVATE KEY|AKIA[0-9A-Z]{16}|ASIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{30,}|gho_[A-Za-z0-9]{30,}|xox[baprs]-|AIza[0-9A-Za-z\-_]{20,}' \
    -- ':!archive/**' \
    ':!**/node_modules/**' \
    ':!tools/validation/validate-anonymity-security.sh' \
    ':!docs/enterprisearchitecture/compliance-security/ENTERPRISE_ANONYMITY_SECURITY_STANDARD.md' || true
)"
report_violation "Potential key/token material detected" "$key_material_hits"

if [[ $violations -gt 0 ]]; then
    echo "Anonymity/security validation failed with ${violations} category violation(s)."
    exit 1
fi

echo "✅ Anonymity/security validation passed."
