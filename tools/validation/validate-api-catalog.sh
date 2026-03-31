#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUTPUT="${1:-$ROOT_DIR/docs/API_CATALOGUE.md}"

node "$ROOT_DIR/tools/validation-node/src/bin/generate-api-catalog.mjs" \
  --root "$ROOT_DIR" \
  --output "$OUTPUT" \
  --check

