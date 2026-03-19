#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

required_files=(
  "docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md"
  "docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md"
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
  if ! rg -n "^# ${heading}$|^## ${heading}$" "$file" >/dev/null; then
    echo "❌ Expected heading not found in ${file}: ${heading}"
    exit 1
  fi
}

assert_markdown_heading "docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md" "Objective"
assert_markdown_heading "docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md" "Document Control"

echo "✅ ST-039 drill artifact pack validation passed."
