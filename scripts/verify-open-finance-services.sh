#!/usr/bin/env bash
set -euo pipefail

REPOSITORY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLEW="$REPOSITORY_ROOT/gradlew"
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

for command in helm jq; do
  command -v "$command" >/dev/null || {
    echo "Required command is unavailable: $command" >&2
    exit 1
  }
done

if [[ ! -x "$GRADLEW" ]]; then
  echo "Required Gradle Wrapper is unavailable or not executable: $GRADLEW" >&2
  exit 1
fi

echo "==> Testing Open Finance Kafka Connect contract and privacy SMTs"
"$GRADLEW" -p "$REPOSITORY_ROOT" \
  :integration-context:kafka-connect-open-finance-smt:test \
  :integration-context:kafka-connect-open-finance-smt:jacocoTestCoverageVerification \
  --no-daemon --no-configuration-cache

for service in "${SERVICES[@]}"; do
  echo "==> Testing $service"
  "$GRADLEW" -p "$REPOSITORY_ROOT/services/$service" \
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
consent_connector="$REPOSITORY_ROOT/services/openfinance-consent-authorization-service/deploy/debezium-connector.json"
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
