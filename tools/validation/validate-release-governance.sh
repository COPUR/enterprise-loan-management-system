#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TAG_NAME="${1:-${GITHUB_REF_NAME:-}}"

node "$ROOT_DIR/tools/validation-node/src/bin/release-governance-validator.mjs" \
  --root "$ROOT_DIR" \
  --tag "$TAG_NAME"
