#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

RESULTS_DIR="${DPOP_CONFORMANCE_RESULTS_DIR:-$ROOT_DIR/amanahfi-platform/api-gateway/build/test-results/test}"
OUT_DIR="${DPOP_CONFORMANCE_OUT_DIR:-$ROOT_DIR/build/reports/dpop-conformance}"
MIN_TESTS="${DPOP_CONFORMANCE_MIN_TESTS:-15}"

if [[ "${DPOP_CONFORMANCE_SKIP_GRADLE:-false}" != "true" ]]; then
  ./gradlew --no-daemon --max-workers=1 \
    -Dorg.gradle.jvmargs="-Xmx768m -Xms128m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8 -XX:+UseG1GC -XX:MaxGCPauseMillis=200" \
    -Djunit.jupiter.execution.parallel.enabled=false \
    :amanahfi-platform:api-gateway:test \
    --tests "com.amanahfi.gateway.security.DpopRfc9449ConformanceTest" \
    --rerun-tasks \
    --console=plain
fi

node "$ROOT_DIR/tools/validation-node/src/bin/dpop-conformance-report.mjs" \
  --results-dir "$RESULTS_DIR" \
  --out-dir "$OUT_DIR" \
  --min-tests "$MIN_TESTS"
