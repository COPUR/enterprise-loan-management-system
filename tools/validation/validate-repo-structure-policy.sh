#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

node "${REPO_ROOT}/tools/validation-node/src/bin/repo-structure-policy-validator.mjs" --root "${REPO_ROOT}" "$@"
