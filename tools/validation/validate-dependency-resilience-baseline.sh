#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

node "$ROOT_DIR/tools/validation-node/src/bin/dependency-resilience-validator.mjs" \
  --root "$ROOT_DIR"

