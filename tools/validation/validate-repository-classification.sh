#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TARGET_ROOT="${1:-$ROOT_DIR}"

node "$ROOT_DIR/tools/validation-node/src/bin/repository-classification-validator.mjs" --root "$TARGET_ROOT"
