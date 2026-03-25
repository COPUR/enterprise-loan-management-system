#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

INVENTORY="${1:-$ROOT_DIR/docs/enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv}"
OUT_DIR="${2:-$ROOT_DIR/build/reports/ci-docs-steady-state}"
OUT_CSV="$OUT_DIR/ci-docs-steady-state-audit.csv"
OUT_MD="$OUT_DIR/CI_DOCS_STEADY_STATE_AUDIT.md"

mkdir -p "$OUT_DIR"

node "$ROOT_DIR/tools/validation-node/src/bin/ci-docs-steady-state-audit.mjs" \
  --inventory "$INVENTORY" \
  --output-csv "$OUT_CSV" \
  --output-md "$OUT_MD" \
  --ref main

echo "Steady-state CI docs audit completed."
echo "CSV: $OUT_CSV"
echo "MD:  $OUT_MD"
