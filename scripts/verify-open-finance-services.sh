#!/usr/bin/env bash
set -euo pipefail

REPOSITORY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="$REPOSITORY_ROOT/services/helm/open-finance-service"
RENDER_DIR="$(mktemp -d)"
trap 'rm -rf "$RENDER_DIR"' EXIT

SERVICES=(
  openfinance-atm-directory-service
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-confirmation-of-payee-service
  openfinance-consent-authorization-service
  openfinance-open-products-service
  openfinance-personal-financial-data-service
)

DEPLOYABLE_SERVICES=(
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-consent-authorization-service
  openfinance-personal-financial-data-service
)

PACKAGEABLE_SERVICES=(
  openfinance-banking-metadata-service
  openfinance-business-financial-data-service
  openfinance-consent-authorization-service
  openfinance-personal-financial-data-service
)

for command in gradle helm jq git; do
  command -v "$command" >/dev/null || {
    echo "Required command is unavailable: $command" >&2
    exit 1
  }
done

# Testcontainers durability and atomicity suites are production evidence
# (DDD principles § 10, HLD § 23). They must run, never skip, in CI.
# ALLOW_MISSING_DURABILITY_EVIDENCE=true is accepted for local runs only.
if [[ "${CI:-false}" == "true" && "${ALLOW_MISSING_DURABILITY_EVIDENCE:-false}" == "true" ]]; then
  echo "ALLOW_MISSING_DURABILITY_EVIDENCE is for local runs only and is rejected when CI=true." >&2
  exit 1
fi
docker_available=true
if ! command -v docker >/dev/null 2>&1 || ! docker info >/dev/null 2>&1; then
  docker_available=false
  if [[ "${CI:-false}" == "true" ]]; then
    echo "Docker is required when CI=true: Testcontainers durability evidence must run, not skip." >&2
    exit 1
  fi
  if [[ "${ALLOW_MISSING_DURABILITY_EVIDENCE:-false}" != "true" ]]; then
    echo "Docker is unavailable. Start Docker, or set ALLOW_MISSING_DURABILITY_EVIDENCE=true for a local non-production run." >&2
    exit 1
  fi
  echo "WARNING (non-production run): Docker is unavailable, so Testcontainers durability suites may be skipped." \
    "This run is not production gate evidence." >&2
fi

consent_connector="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/deploy/debezium-connector.json"

echo "==> Checking consent connector control-topic predicate"
# The privacy SMT skips only this connector's Debezium heartbeat topic; every
# other record, routed or not, is still classified and fails closed.
jq -e '
  .config as $c
  | ($c["predicates.isDebeziumControl.pattern"] // "") as $pattern
  | $c["transforms.privacy.predicate"] == "isDebeziumControl"
    and $c["transforms.privacy.negate"] == "true"
    and $c["predicates.isDebeziumControl.type"] == "org.apache.kafka.connect.transforms.predicates.TopicNameMatches"
    and ($pattern | length) > 0
    and ("open-finance-connect-heartbeat.opf-consent" | test("^(?:" + $pattern + ")$"))
    and (("openfinance.provider.consent.v1" | test("^(?:" + $pattern + ")$")) | not)
    and (("opf-consent.consent_authorization.event_outbox" | test("^(?:" + $pattern + ")$")) | not)
' "$consent_connector" >/dev/null || {
  echo "The consent connector must gate transforms.privacy with the negated isDebeziumControl predicate that matches only its heartbeat topic." >&2
  exit 1
}

echo "==> Checking that migrations and test configuration are not hidden by .gitignore"
migration_dirs=(
  open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance
  services/openfinance-consent-authorization-service/src/main/resources/db/migration
)
ignore_candidates=(services/openfinance-consent-authorization-service/src/test/resources/application-test.yml)
for migration_dir in "${migration_dirs[@]}"; do
  while IFS= read -r tracked_migration; do
    ignore_candidates+=("$tracked_migration")
  done < <(git -C "$REPOSITORY_ROOT" ls-files -- "$migration_dir")
  # Probe names for the next single- and double-digit Flyway versions.
  ignore_candidates+=("$migration_dir/V9__gitignore_probe.sql" "$migration_dir/V99__gitignore_probe.sql")
done
for candidate in "${ignore_candidates[@]}"; do
  if git -C "$REPOSITORY_ROOT" check-ignore --no-index -q "$candidate"; then
    echo "Source path is hidden by .gitignore: $candidate" >&2
    exit 1
  fi
done

echo "==> Testing Open Finance Kafka Connect contract and privacy SMTs"
smt_tasks=(
  :integration-context:kafka-connect-open-finance-smt:test
  :integration-context:kafka-connect-open-finance-smt:connectorChainTest
  :integration-context:kafka-connect-open-finance-smt:jacocoTestCoverageVerification
)
# connectRuntimeTest registers the committed connectors on the real Connect image
# and fails when a resolved secret reaches the worker logs (HLD § 18.3). It needs
# Docker, which CI always has.
if [[ "$docker_available" == "true" ]]; then
  smt_tasks+=(:integration-context:kafka-connect-open-finance-smt:connectRuntimeTest)
else
  echo "WARNING (non-production run): the Connect runtime secret-logging gate needs Docker and is not run." >&2
fi
gradle -p "$REPOSITORY_ROOT" "${smt_tasks[@]}" --no-daemon --no-configuration-cache

for service in "${SERVICES[@]}"; do
  echo "==> Testing $service"
  gradle -p "$REPOSITORY_ROOT/services/$service" \
    test jacocoTestCoverageVerification bootJar \
    --no-daemon --no-configuration-cache
done

for service in "${PACKAGEABLE_SERVICES[@]}"; do
  test -f "$REPOSITORY_ROOT/services/$service/Dockerfile"
  test -f "$REPOSITORY_ROOT/services/$service/build/libs/$service-0.1.0.jar"

  if [[ "${BUILD_IMAGES:-false}" == "true" ]]; then
    command -v docker >/dev/null || {
      echo "BUILD_IMAGES=true requires Docker" >&2
      exit 1
    }
    image_name="${service#openfinance-}"
    image_name="${image_name%-service}"
    docker build \
      -t "openfinance/$image_name:0.1.0" \
      "$REPOSITORY_ROOT/services/$service"
  fi
done

for service in "${DEPLOYABLE_SERVICES[@]}"; do
  values="$REPOSITORY_ROOT/services/$service/deploy/values.yaml"
  kubernetes_render="$RENDER_DIR/$service-kubernetes.yaml"
  openshift_render="$RENDER_DIR/$service-openshift.yaml"

  echo "==> Rendering $service for Kubernetes"
  helm lint "$CHART" -f "$values"
  helm template "$service" "$CHART" \
    --namespace open-finance \
    -f "$values" >"$kubernetes_render"

  echo "==> Rendering $service for OpenShift"
  helm template "$service" "$CHART" \
    --namespace open-finance \
    -f "$values" \
    -f "$CHART/values-openshift.yaml" \
    --api-versions route.openshift.io/v1 >"$openshift_render"

  for kind in Deployment Service HorizontalPodAutoscaler PodDisruptionBudget NetworkPolicy; do
    grep -q "^kind: $kind$" "$kubernetes_render" || {
      echo "$service is missing rendered $kind" >&2
      exit 1
    }
  done

  grep -q '^kind: Route$' "$openshift_render" || {
    echo "$service is missing an OpenShift Route" >&2
    exit 1
  }
  grep -q 'runAsNonRoot: true' "$kubernetes_render"
  grep -q 'readOnlyRootFilesystem: true' "$kubernetes_render"
  grep -q 'allowPrivilegeEscalation: false' "$kubernetes_render"
  grep -q 'drop: \["ALL"\]' "$kubernetes_render"

  if grep -Eq 'runAsUser:|fsGroup:|kind: Secret' "$kubernetes_render"; then
    echo "$service render violates arbitrary-UID or external-secret policy" >&2
    exit 1
  fi
done

consent_values="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/deploy/values.yaml"
consent_profile="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/src/main/resources/application-production.yml"
consent_migration="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/src/main/resources/db/migration/V1__create_consent_authorization_schema.sql"
test -f "$consent_profile"
test -f "$consent_migration"
grep -q '^  OPENFINANCE_CA_PERSISTENCE_MODE: database$' "$consent_values"
grep -q '^  OPENFINANCE_CA_OUTBOX_ENABLED: "true"$' "$consent_values"
grep -q '^  OPENFINANCE_INTERNAL_TOKENS_STORAGE: database$' "$consent_values"
jq empty "$consent_connector"
grep -q 'consent_authorization.event_outbox' "$consent_connector"
grep -q 'openfinance.consent-lifecycle:1' "$consent_connector"
grep -Fq 'RESTRICTED|HASH|**.customerReference' "$consent_connector"

for source_artifact in "$consent_profile" "$consent_migration"; do
  if git -C "$REPOSITORY_ROOT" check-ignore -q "$source_artifact"; then
    echo "Required Consent source artifact is hidden by .gitignore: $source_artifact" >&2
    exit 1
  fi
done

echo "Open Finance standalone service gates passed."
