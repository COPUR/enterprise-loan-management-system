#!/usr/bin/env bash
set -euo pipefail

NAMESPACE="${NAMESPACE:-banking-services}"
TARGET_LABEL="${TARGET_LABEL:-app=echo-server}"
SLEEP_DEPLOYMENT="${SLEEP_DEPLOYMENT:-sleep}"
SLEEP_CONTAINER="${SLEEP_CONTAINER:-sleep}"
TARGET_URL="${TARGET_URL:-http://echo-server.banking-services:8000/}"
OUTPUT_DIR="${OUTPUT_DIR:-docs/operations/evidence/st039}"
DRILL_ID="C_AZ_DISRUPTION"
TIMESTAMP="$(date -u +"%Y%m%dT%H%M%SZ")"
EVIDENCE_FILE="${OUTPUT_DIR}/ST039-DRILL-C-${TIMESTAMP}.md"
PROBE_FILE="$(mktemp)"

log() { echo "[st039-drill-c] $*"; }
err() { echo "[st039-drill-c][error] $*" >&2; }

require_cmd() {
  local cmd="$1"
  if ! command -v "${cmd}" >/dev/null 2>&1; then
    err "Missing required command: ${cmd}"
    exit 1
  fi
}

cleanup() {
  rm -f "${PROBE_FILE}"
}
trap cleanup EXIT

require_cmd kubectl
require_cmd awk
require_cmd mkdir

mkdir -p "${OUTPUT_DIR}"

capture_probe_series() {
  local rounds="$1"
  : > "${PROBE_FILE}"
  for _i in $(seq 1 "${rounds}"); do
    now_utc="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
    set +e
    probe_line="$(kubectl exec "deploy/${SLEEP_DEPLOYMENT}" -n "${NAMESPACE}" -c "${SLEEP_CONTAINER}" -- \
      sh -c "curl -s -o /dev/null -w '%{http_code} %{time_total}' --max-time 5 '${TARGET_URL}'" 2>/dev/null)"
    rc=$?
    set -e
    if [[ ${rc} -ne 0 || -z "${probe_line}" ]]; then
      echo "${now_utc} 000 5.000" >> "${PROBE_FILE}"
    else
      echo "${now_utc} ${probe_line}" >> "${PROBE_FILE}"
    fi
    sleep 1
  done
}

START_TS="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
START_EPOCH="$(date +%s)"

OLD_POD="$(kubectl get pod -n "${NAMESPACE}" -l "${TARGET_LABEL}" -o jsonpath='{.items[0].metadata.name}')"
if [[ -z "${OLD_POD}" ]]; then
  err "No target pod found with label ${TARGET_LABEL}"
  exit 1
fi

log "Capturing baseline probe series"
capture_probe_series 8

log "Simulating AZ disruption surrogate by deleting ${OLD_POD}"
DISRUPTION_START_EPOCH="$(date +%s)"
kubectl delete pod "${OLD_POD}" -n "${NAMESPACE}" --wait=false >/dev/null

log "Monitoring probe during recovery"
capture_probe_series 35

kubectl wait --for=condition=Ready pod -n "${NAMESPACE}" -l "${TARGET_LABEL}" --timeout=180s >/dev/null
DISRUPTION_END_EPOCH="$(date +%s)"
RECOVERY_SEC="$((DISRUPTION_END_EPOCH-DISRUPTION_START_EPOCH))"

NEW_POD="$(kubectl get pod -n "${NAMESPACE}" -l "${TARGET_LABEL}" -o jsonpath='{.items[0].metadata.name}')"

END_TS="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"
END_EPOCH="$(date +%s)"
DURATION_SEC="$((END_EPOCH-START_EPOCH))"

TOTAL_PROBES="$(wc -l < "${PROBE_FILE}" | tr -d ' ')"
SUCCESS_PROBES="$(awk '$2 ~ /^2[0-9][0-9]$/ {ok++} END {print ok+0}' "${PROBE_FILE}")"
FAILED_PROBES="$((TOTAL_PROBES-SUCCESS_PROBES))"
AVG_LATENCY="$(awk '{sum+=$3} END {if (NR>0) printf "%.3f", sum/NR; else print "0.000"}' "${PROBE_FILE}")"

cat > "${EVIDENCE_FILE}" <<EOF
# ST-039 Drill Evidence

- Evidence ID: \`ST039-EVID-${TIMESTAMP}-C-LOCAL\`
- Drill: \`${DRILL_ID}\`
- Environment: \`local-kind-istio\`
- Start (UTC): \`${START_TS}\`
- End (UTC): \`${END_TS}\`
- Duration (seconds): \`${DURATION_SEC}\`

## Objective

Validate containment and recovery behavior for a single-failure-domain disruption surrogate in local mesh.

## Execution Summary

- Disrupted pod: \`${OLD_POD}\`
- Replacement pod: \`${NEW_POD}\`
- Recovery time (seconds): \`${RECOVERY_SEC}\`
- Total probes: \`${TOTAL_PROBES}\`
- Successful probes: \`${SUCCESS_PROBES}\`
- Failed probes: \`${FAILED_PROBES}\`
- Average observed probe latency (s): \`${AVG_LATENCY}\`

## Containment Assessment

- Cross-cell impact detected: \`No\` (single-cell local simulation)
- Service recovered with replacement pod readiness: \`Yes\`
- Recovery within local target (<=180s): \`$( [ "${RECOVERY_SEC}" -le 180 ] && echo "Yes" || echo "No" )\`

## Probe Timeline (UTC code latency)

\`\`\`
$(cat "${PROBE_FILE}")
\`\`\`

## Notes

- Local kind runs a single node; this is a disruption surrogate, not a true multi-AZ failure.
- Staging/prod-dr must execute an actual AZ-scope disruption drill with zone-aware scheduling.
EOF

log "Drill C evidence created: ${EVIDENCE_FILE}"
