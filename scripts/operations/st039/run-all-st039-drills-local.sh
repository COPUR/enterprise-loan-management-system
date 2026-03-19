#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "${ROOT_DIR}"

log() { echo "[st039-run-all] $*"; }

log "Running Drill A (identity degradation)"
scripts/operations/st039/run-drill-a-identity-degradation.sh

log "Running Drill B (event lag surrogate)"
scripts/operations/st039/run-drill-b-event-lag.sh

log "Running Drill C (AZ disruption surrogate)"
scripts/operations/st039/run-drill-c-az-disruption.sh

log "All ST-039 local drills completed"
log "Evidence files:"
ls -1 docs/operations/evidence/st039/ST039-DRILL-*.md | tail -n 10
