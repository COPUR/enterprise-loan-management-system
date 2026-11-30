#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
VALIDATOR_DIR="${ROOT_DIR}/tools/validation-node"

if [[ ! -d "${VALIDATOR_DIR}/node_modules/yaml" ]]; then
  echo "Validation dependency missing. Run: npm ci --prefix tools/validation-node" >&2
  exit 2
fi

node "${VALIDATOR_DIR}/src/bin/github-ddd-topology.mjs" validate
