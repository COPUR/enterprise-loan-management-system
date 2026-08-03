#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

required_files=(
  "docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md"
  "docs/operations/evidence/st039/README.md"
  "scripts/operations/st039/run-drill-a-identity-degradation.sh"
  "scripts/operations/st039/run-drill-b-event-lag.sh"
  "scripts/operations/st039/run-drill-c-az-disruption.sh"
  "scripts/operations/st039/run-all-st039-drills-local.sh"
)

for file in "${required_files[@]}"; do
  if [[ ! -f "$file" ]]; then
    echo "❌ Missing ST-039 artifact: $file"
    exit 1
  fi
done

assert_markdown_heading() {
  local file="$1"
  local heading="$2"
  if ! grep -En "^#{1,2}[[:space:]]+${heading}$" "$file" >/dev/null; then
    echo "❌ Expected heading not found in ${file}: ${heading}"
    exit 1
  fi
}

assert_markdown_heading "docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md" "Document Control"

if [[ ! -x "scripts/operations/st039/run-all-st039-drills-local.sh" ]]; then
  echo "❌ Aggregator script is not executable: scripts/operations/st039/run-all-st039-drills-local.sh"
  exit 1
fi

echo "✅ ST-039 drill artifact pack validation passed."
