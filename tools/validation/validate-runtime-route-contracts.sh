#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
MANIFEST="${1:-api/contracts/runtime-route-contracts.yaml}"

node "$ROOT_DIR/tools/validation-node/src/bin/runtime-route-contract-validator.mjs" \
  --root "$ROOT_DIR" \
  --manifest "$MANIFEST"

