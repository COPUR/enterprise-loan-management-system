#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TAG_NAME="${1:-${GITHUB_REF_NAME:-}}"
TARGET_ROOT="${2:-$ROOT_DIR}"

node "$ROOT_DIR/tools/validation-node/src/bin/release-governance-validator.mjs" \
  --root "$TARGET_ROOT" \
  --tag "$TAG_NAME"
