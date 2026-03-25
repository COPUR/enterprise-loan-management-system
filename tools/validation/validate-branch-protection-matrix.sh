#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

INVENTORY="${1:-$ROOT_DIR/docs/enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv}"
OUT_DIR="${2:-$ROOT_DIR/build/reports/branch-protection}"
BRANCHES="${3:-main,dev,staging}"
REQUIRED_CONTEXTS="${4:-ci/build,ci/test,ci/security}"

OUT_CSV="$OUT_DIR/branch-protection-matrix-audit.csv"
OUT_MD="$OUT_DIR/BRANCH_PROTECTION_MATRIX_AUDIT.md"

mkdir -p "$OUT_DIR"

node "$ROOT_DIR/tools/validation-node/src/bin/branch-protection-matrix-audit.mjs" \
  --inventory "$INVENTORY" \
  --output-csv "$OUT_CSV" \
  --output-md "$OUT_MD" \
  --branches "$BRANCHES" \
  --required-contexts "$REQUIRED_CONTEXTS"

echo "Branch protection matrix audit completed."
echo "CSV: $OUT_CSV"
echo "MD:  $OUT_MD"
