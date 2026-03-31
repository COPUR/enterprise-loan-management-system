#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
MANIFEST="${1:-api/contracts/consumer-provider-core.yaml}"

node "$ROOT_DIR/tools/validation-node/src/bin/provider-consumer-contract-validator.mjs" \
  --root "$ROOT_DIR" \
  --manifest "$MANIFEST"

