#!/usr/bin/env bash
set -euo pipefail
export PATH="/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:${PATH:-}"

# Live CB-J1..J4 12-Factor Smoke Runner
# - Checks mac_guard before heavy work
# - Generates an ephemeral RSA-2048 signing keypair + SPKI + DB secret in temp dir (0600, wiped on exit, never printed)
# - Starts isolated postgres + cbdc-journeys compose stack
# - Waits for /actuator/health UP
# - Executes :amanahfi-platform:cbdc-journeys:cbdcJourneyAcceptance against the live container

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel 2>/dev/null || (cd "$SCRIPT_DIR/../../.." && pwd))"
COMPOSE_FILE="amanahfi-platform/cbdc-journeys/docker-compose.cbdc-mvp.yml"
COMPOSE_PROJECT="${CBDC_COMPOSE_PROJECT:-cbdc-mvp}"
CBDC_PORT="${CBDC_PORT:-18085}"
CONTAINER_PORT="${PORT:-8080}"
CBDC_BASE_URL="${CBDC_BASE_URL:-http://127.0.0.1:${CBDC_PORT}}"
CBDC_JWT_ISSUER="${CBDC_JWT_ISSUER:-https://auth.cbdc.amanahfi.internal}"
CBDC_JWT_AUDIENCE="${CBDC_JWT_AUDIENCE:-amanahfi-cbdc-journeys}"
CBDC_JWT_KID="${CBDC_JWT_KID:-cbdcas1}"
CBDC_TEARDOWN="${CBDC_TEARDOWN:-false}"

MAC_GUARD="$HOME/grok-handover/tools/mac_guard.sh"
if [[ "${SKIP_MAC_GUARD:-false}" != "true" ]] && [[ -x "$MAC_GUARD" ]]; then
  "$MAC_GUARD" >/dev/null
fi

if ! command -v openssl >/dev/null 2>&1; then
  echo "ERROR: openssl is required to generate ephemeral RSA-2048 test keys." >&2
  exit 1
fi

if [[ ! -f "${REPO_ROOT}/${COMPOSE_FILE}" ]]; then
  echo "ERROR: Compose file not found at ${REPO_ROOT}/${COMPOSE_FILE}" >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
chmod 700 "$TMP_DIR"
ENV_FILE="${TMP_DIR}/cbdc-mvp.env"
RSA_PRIV_PEM="${TMP_DIR}/as-signing-rsa2048.pkcs8.pem"
touch "$ENV_FILE" "$RSA_PRIV_PEM"
chmod 600 "$ENV_FILE" "$RSA_PRIV_PEM"

cleanup() {
  local rc=$?
  if [[ "$CBDC_TEARDOWN" == "true" ]]; then
    docker compose -p "$COMPOSE_PROJECT" -f "${REPO_ROOT}/${COMPOSE_FILE}" down >/dev/null 2>&1 || true
  fi
  rm -rf "$TMP_DIR"
  exit "$rc"
}
trap cleanup EXIT INT TERM

# Generate ephemeral RSA-2048 private key (PKCS#8) and base64-encoded DER SPKI public key.
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$RSA_PRIV_PEM" 2>/dev/null
SPKI_B64="$(openssl pkey -in "$RSA_PRIV_PEM" -pubout -outform DER 2>/dev/null | openssl base64 -A)"
PRIV_PKCS8_B64="$(openssl pkcs8 -topk8 -nocrypt -in "$RSA_PRIV_PEM" -outform DER 2>/dev/null | openssl base64 -A)"
EPHEMERAL_DB_PASS="$(openssl rand -hex 24)"

{
  printf 'PORT=%s\n' "$CONTAINER_PORT"
  printf 'CBDC_PORT=%s\n' "$CBDC_PORT"
  printf 'PUBLIC_BASE_URL=%s\n' "$CBDC_BASE_URL"
  printf 'CBDC_DB_NAME=%s\n' "${CBDC_DB_NAME:-cbdc_mvp}"
  printf 'CBDC_DB_USER=%s\n' "${CBDC_DB_USER:-cbdc}"
  printf 'CBDC_DB_PASSWORD=%s\n' "$EPHEMERAL_DB_PASS"
  printf 'CBDC_JOURNEYS_DATASOURCE_URL=%s\n' "jdbc:postgresql://postgres:5432/${CBDC_DB_NAME:-cbdc_mvp}"
  printf 'CBDC_JOURNEYS_DATASOURCE_DRIVER=%s\n' "org.postgresql.Driver"
  printf 'CBDC_JOURNEYS_DATASOURCE_USERNAME=%s\n' "${CBDC_DB_USER:-cbdc}"
  printf 'CBDC_JOURNEYS_DATASOURCE_PASSWORD=%s\n' "$EPHEMERAL_DB_PASS"
  printf 'CBDC_JOURNEYS_FLYWAY_ENABLED=%s\n' "${CBDC_JOURNEYS_FLYWAY_ENABLED:-true}"
  printf 'CBDC_JOURNEYS_JPA_DDL_AUTO=%s\n' "${CBDC_JOURNEYS_JPA_DDL_AUTO:-validate}"
  printf 'CBDC_JOURNEYS_OUTBOX_ACK_TIMEOUT_MS=%s\n' "${CBDC_JOURNEYS_OUTBOX_ACK_TIMEOUT_MS:-5000}"
  printf 'CBDC_JOURNEYS_JWT_ISSUER=%s\n' "$CBDC_JWT_ISSUER"
  printf 'CBDC_JOURNEYS_JWT_AUDIENCE=%s\n' "$CBDC_JWT_AUDIENCE"
  printf 'CBDC_JWT_KID=%s\n' "$CBDC_JWT_KID"
  printf 'CBDC_JWT_PUBLIC_KEY_SPKI=%s\n' "$SPKI_B64"
} >"$ENV_FILE"

cd "$REPO_ROOT"

echo "[1/4] Building cbdc-journeys bootJar on host..."
if [[ "${SKIP_BOOTJAR:-false}" != "true" ]]; then
  ./gradlew --no-daemon --no-configuration-cache :amanahfi-platform:cbdc-journeys:bootJar
else
  echo "SKIP_BOOTJAR=true: using existing bootJar"
fi

echo "[2/4] Starting docker compose stack (${COMPOSE_PROJECT})..."
docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" down -v --remove-orphans >/dev/null 2>&1 || true
docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --build

echo "[3/4] Waiting for ${CBDC_BASE_URL}/actuator/health UP..."
HEALTH_URL="${CBDC_BASE_URL}/actuator/health"
READY=false
for _ in $(seq 1 300); do
  BODY="$(curl -fsS --max-time 2 "$HEALTH_URL" 2>/dev/null || true)"
  if printf '%s' "$BODY" | grep -q '"UP"'; then
    READY=true
    break
  fi
  sleep 2
done

if [[ "$READY" != "true" ]]; then
  echo "ERROR: cbdc-journeys failed to become healthy at ${HEALTH_URL}" >&2
  docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" ps >&2 || true
  docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" logs --tail=60 cbdc-journeys >&2 || true
  exit 1
fi

echo "[4/4] Running live acceptance suite (:amanahfi-platform:cbdc-journeys:cbdcJourneyAcceptance)..."
export CBDC_BASE_URL
export CBDC_JWT_ISSUER
export CBDC_JWT_AUDIENCE
export CBDC_JWT_KID
export CBDC_JWT_PRIVATE_KEY_PKCS8_B64="$PRIV_PKCS8_B64"

./gradlew --no-daemon --no-configuration-cache :amanahfi-platform:cbdc-journeys:cbdcJourneyAcceptance --rerun --console=plain

JUNIT_J1_XML="${REPO_ROOT}/amanahfi-platform/cbdc-journeys/build/test-results/cbdc-j1-cucumber-junit.xml"
JUNIT_J2_XML="${REPO_ROOT}/amanahfi-platform/cbdc-journeys/build/test-results/cbdc-j2-fund-cucumber-junit.xml"
JUNIT_J3_XML="${REPO_ROOT}/amanahfi-platform/cbdc-journeys/build/test-results/cbdc-j3-sweep-cucumber-junit.xml"
JUNIT_J4_XML="${REPO_ROOT}/amanahfi-platform/cbdc-journeys/build/test-results/cbdc-j4-p2p-cucumber-junit.xml"
TEST_SUMMARY="$(python3 -c '
import os, sys, xml.etree.ElementTree as ET
tot = fail = err = skip = 0
details = []
for label, p in [("CB-J1", sys.argv[1]), ("CB-J2-FUND", sys.argv[2]), ("CB-J3-SWEEP", sys.argv[3]), ("CB-J4-P2P", sys.argv[4])]:
    if os.path.exists(p):
        r = ET.parse(p).getroot()
        t = int(r.attrib.get("tests", 0))
        f = int(r.attrib.get("failures", 0))
        e = int(r.attrib.get("errors", 0))
        s = int(r.attrib.get("skipped", 0))
        tot += t; fail += f; err += e; skip += s
        details.append(f"{label}={t-f-e-s}/{t}")
print(f"{tot-fail-err-skip}/{tot} PASSED ({", ".join(details)}, failures={fail}, errors={err}, skipped={skip})")
' "$JUNIT_J1_XML" "$JUNIT_J2_XML" "$JUNIT_J3_XML" "$JUNIT_J4_XML")"

echo ""
echo "=== CBDC-MVP Live Smoke Summary ==="
echo "Health URL : ${HEALTH_URL} (UP)"
echo "Base URL   : ${CBDC_BASE_URL}"
echo "Compose    : ${COMPOSE_PROJECT} (${COMPOSE_FILE})"
docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" ps
docker stats --no-stream --format "table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}\t{{.MemPerc}}" \
  $(docker compose -p "$COMPOSE_PROJECT" --env-file "$ENV_FILE" -f "$COMPOSE_FILE" ps -q) 2>/dev/null || true
echo "Acceptance : PASS (${TEST_SUMMARY}; :amanahfi-platform:cbdc-journeys:cbdcJourneyAcceptance)"
